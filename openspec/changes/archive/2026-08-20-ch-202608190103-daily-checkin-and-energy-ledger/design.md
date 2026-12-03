# Design: 每日签到激励系统与通用蛋能量明细账本引擎

本文档详细阐述服务端权威能量引擎、元数据驱动维度表、签到随机算法、Admin Web 控制台以及 Android 客户端 UI/UX 的完整技术实现方案。

---

## 1. 系统全景架构设计

系统分为**业务触发层**、**服务端权威业务路由层**、**核心领域能量引擎**、**双维度元数据解析层**以及**持久化存储层**：

```
 ┌────────────────────────────────────────────────────────────────────────┐
 │                      Android 客户端 / 前端业务层                        │
 │  • 每日敲蛋签到 (CheckInDialog)         • 手账商城 (ShopExchange)       │
 │  • 写日记同步 (DiaryLogSyncer)          • 未来活动: 宝箱/抽奖 (Prizes)   │
 └───────────────────────────────────┬────────────────────────────────────┘
                                     │ (仅传递语义化业务意图，不传金额)
                                     ▼
 ┌────────────────────────────────────────────────────────────────────────┐
 │                      服务端业务路由与鉴权 (FastAPI)                     │
 │  • POST /api/checkin               • POST /api/shop/exchange          │
 │  • POST /api/logs/sync             • GET  /api/energy/transactions    │
 └───────────────────────────────────┬────────────────────────────────────┘
                                     │ (内部调用领域服务，计算权威数值)
                                     ▼
 ┌────────────────────────────────────────────────────────────────────────┐
 │                 核心领域服务: EnergyEngineService                      │
 │  1. 幂等拦截: SELECT 1 FROM egg_energy_transactions WHERE request_uuid │
 │  2. 余额校验: IF change_amount < 0 AND user.egg_energy < abs(amount)   │
 │               RAISE InsufficientEnergyException                        │
 │  3. 事实入库: INSERT INTO egg_energy_transactions (...)                │
 │  4. 余额更新: UPDATE users SET egg_energy = egg_energy + amount       │
 └───────────────────────────────────┬────────────────────────────────────┘
                                     │ (严格强类型外键关联 target_id: Int)
                                     ▼
 ┌────────────────────────────────────────────────────────────────────────┐
 │                          SQLite 物理存储层                             │
 │  • 维度字典表: egg_energy_target_types, egg_energy_event_types         │
 │  • 资产流水表: egg_energy_transactions                                │
 │  • 业务实体表: shop_items, check_in_records, logs (含双键), prizes     │
 │  • 资产快照表: users (egg_energy 余额)                                │
 └────────────────────────────────────────────────────────────────────────┘
```

---

## 2. 数据库物理模型与 DDL (严格强类型架构)

为彻底避免 SQLite 动态类型（Type Affinity）的不确定性，所有实体物理主键统一为 `id INTEGER PRIMARY KEY`，流水事实表中的 `target_id` 严格为 `INTEGER NOT NULL`。

```sql
-- 1. 目标实体类型维度字典表 (Entity Target Dimension)
CREATE TABLE egg_energy_target_types (
    target_type_id INTEGER PRIMARY KEY,        -- 1=商品, 2=签到, 3=日记, 4=奖品
    target_code VARCHAR(32) NOT NULL UNIQUE,   -- "SHOP_ITEM", "CHECK_IN", "LOG", "PRIZE"
    table_name VARCHAR(64) NOT NULL,           -- 物理表名
    pk_column VARCHAR(32) DEFAULT 'id',        -- 统一关联字段 "id"
    title_column VARCHAR(32) NOT NULL,         -- 标题展示字段
    image_column VARCHAR(32) DEFAULT NULL,     -- 图片展示字段
    badge_label VARCHAR(32) NOT NULL           -- UI 角标文案
);

INSERT INTO egg_energy_target_types 
(target_type_id, target_code, table_name, pk_column, title_column, image_column, badge_label) VALUES
(1, 'SHOP_ITEM', 'shop_items',       'id', 'name',          'image_url', '手账商品'),
(2, 'CHECK_IN',  'check_in_records', 'id', 'check_in_date', NULL,        '每日签到'),
(3, 'LOG',       'logs',             'id', 'incident_date', NULL,        '手账日记'),
(4, 'PRIZE',     'prizes',           'id', 'name',          'image_url', '宝箱奖品');

-- 2. 行为事件类型维度字典表 (Event Type Dimension)
CREATE TABLE egg_energy_event_types (
    event_type_id INTEGER PRIMARY KEY,         -- 101, 201, 301, 401, 501...
    event_code VARCHAR(32) NOT NULL UNIQUE,    -- "DAILY_CHECKIN", "LOG_REWARD", "SHOP_EXCHANGE"
    target_type_id INTEGER NOT NULL,           -- 关联 egg_energy_target_types.target_type_id
    direction VARCHAR(8) NOT NULL,             -- "EARN" (获取) 或 "SPEND" (扣减)
    display_name VARCHAR(64) NOT NULL,         -- 默认显示名称
    icon_key VARCHAR(32) DEFAULT 'default',    -- 预置图标标识
    FOREIGN KEY(target_type_id) REFERENCES egg_energy_target_types(target_type_id)
);

INSERT INTO egg_energy_event_types 
(event_type_id, event_code, target_type_id, direction, display_name, icon_key) VALUES
(101, 'DAILY_CHECKIN', 2, 'EARN',  '每日敲蛋签到',   'ic_checkin'),
(201, 'LOG_REWARD',    3, 'EARN',  '手账日记奖励',   'ic_diary'),
(301, 'SHOP_EXCHANGE', 1, 'SPEND', '手账商城兑换',   'ic_shop'),
(401, 'PRIZE_CHEST',   4, 'EARN',  '宝箱奖品开启',   'ic_chest'),
(501, 'ADMIN_GRANT',   0, 'EARN',  '管理员补发',     'ic_admin'),
(502, 'ADMIN_REVOKE',  0, 'SPEND', '管理员核减',     'ic_admin');

-- 3. 每日签到记录表 (Daily Check-in Records)
CREATE TABLE check_in_records (
    id INTEGER PRIMARY KEY AUTOINCREMENT,
    user_id INTEGER NOT NULL,
    check_in_date VARCHAR(10) NOT NULL,        -- "YYYY-MM-DD"
    energy_reward INTEGER NOT NULL,            -- 基础随机奖励
    streak_bonus INTEGER DEFAULT 0,            -- 连签加成奖励
    is_crit BOOLEAN DEFAULT FALSE,             -- 是否触发欧皇暴击
    streak_days INTEGER DEFAULT 1,              -- 截止当日的连续签到天数
    created_at DATETIME DEFAULT CURRENT_TIMESTAMP,
    FOREIGN KEY(user_id) REFERENCES users(id),
    CONSTRAINT uq_user_checkin_date UNIQUE (user_id, check_in_date)
);
CREATE INDEX idx_checkin_user ON check_in_records(user_id, check_in_date);

-- 4. 签到参数配置表 (Check-in Configurations)
CREATE TABLE check_in_configs (
    id INTEGER PRIMARY KEY AUTOINCREMENT,
    base_min INTEGER DEFAULT 5,                -- 基础最小能量
    base_max INTEGER DEFAULT 15,               -- 基础最大能量
    crit_rate REAL DEFAULT 0.15,               -- 暴击概率 (15%)
    crit_min INTEGER DEFAULT 30,               -- 暴击最小能量
    crit_max INTEGER DEFAULT 66,               -- 暴击最大能量
    streak_enabled BOOLEAN DEFAULT TRUE,       -- 是否启用连签加成
    streak_rules_json TEXT DEFAULT '{"3": 5, "7": 20}', -- 连签天数: 加成值
    updated_at DATETIME DEFAULT CURRENT_TIMESTAMP
);

-- 5. 蛋能量事实流水账本 (Egg Energy Transactions Ledger)
CREATE TABLE egg_energy_transactions (
    id INTEGER PRIMARY KEY AUTOINCREMENT,
    user_id INTEGER NOT NULL,
    event_type_id INTEGER NOT NULL,            -- 关联 egg_energy_event_types.event_type_id
    change_amount INTEGER NOT NULL,            -- 变动数量 (正负整数)
    balance_after INTEGER NOT NULL,            -- 变动后的余额
    target_type_id INTEGER NOT NULL,           -- 关联 egg_energy_target_types.target_type_id
    target_id INTEGER NOT NULL,                -- 纯整型强外键，关联目标表的自增 id
    request_uuid VARCHAR(36) NOT NULL,         -- 客户端生成的幂等 UUID
    created_at DATETIME DEFAULT CURRENT_TIMESTAMP,
    FOREIGN KEY(user_id) REFERENCES users(id),
    FOREIGN KEY(event_type_id) REFERENCES egg_energy_event_types(event_type_id),
    FOREIGN KEY(target_type_id) REFERENCES egg_energy_target_types(target_type_id),
    CONSTRAINT uq_energy_request UNIQUE (request_uuid)
);
CREATE INDEX idx_energy_tx_user ON egg_energy_transactions(user_id, created_at);
CREATE INDEX idx_energy_tx_target ON egg_energy_transactions(target_type_id, target_id);

-- 6. 日记表物理主键保障 (logs 表双键设计)
-- 现有结构已具备 id INTEGER PRIMARY KEY AUTOINCREMENT 与 uuid VARCHAR(36) UNIQUE
```

---

## 3. 随机签到算法与连续签到判定逻辑

#### (1) 连续签到天数（`streak_days`）判定算法
```python
def calculate_streak_days(db: Session, user_id: int, today_str: str) -> int:
    today = datetime.strptime(today_str, "%Y-%m-%d").date()
    yesterday_str = (today - timedelta(days=1)).strftime("%Y-%m-%d")
    
    last_record = db.query(CheckInRecord).filter(
        CheckInRecord.user_id == user_id,
        CheckInRecord.check_in_date == yesterday_str
    ).first()
    
    if last_record:
        return last_record.streak_days + 1
    return 1
```

#### (2) 随机能量生成算法
```python
def roll_checkin_energy(config: CheckInConfig, streak_days: int) -> Tuple[int, int, bool, int]:
    # 1. 判定是否触发欧皇暴击
    is_crit = random.random() < config.crit_rate
    if is_crit:
        base_reward = random.randint(config.crit_min, config.crit_max)
    else:
        base_reward = random.randint(config.base_min, config.base_max)
        
    # 2. 判定连签加成
    streak_bonus = 0
    if config.streak_enabled and config.streak_rules_json:
        rules = json.loads(config.streak_rules_json)
        streak_bonus = rules.get(str(streak_days), 0)
        
    total_reward = base_reward + streak_bonus
    return total_reward, base_reward, is_crit, streak_bonus
```

---

## 4. 服务端元数据解析器 (Metadata Resolver)

当客户端请求 `/api/energy/transactions` 获取账本时，服务端执行轻量级动态关联查询，生成富有视觉形象的展示结构：

```python
def resolve_transaction_asset(db: Session, tx: EggEnergyTransaction) -> dict:
    target_type = db.query(EggEnergyTargetType).get(tx.target_type_id)
    if not target_type:
        return {"title": "系统变动", "badge_label": "通用", "image_url": None}
        
    if target_type.target_code == "SHOP_ITEM":
        item = db.query(ShopItem).get(tx.target_id)
        return {
            "title": item.name if item else "已下架商品",
            "badge_label": "手账商品",
            "image_url": item.image_url if item else None,
            "theme_color": "#8B5CF6"
        }
    elif target_type.target_code == "CHECK_IN":
        return {
            "title": f"每日签到 (连续第 {tx.checkin_record.streak_days} 天)",
            "badge_label": "每日签到",
            "image_url": "/static/icons/ic_egg_cracked.png",
            "theme_color": "#10B981"
        }
    elif target_type.target_code == "LOG":
        log = db.query(Log).get(tx.target_id)
        return {
            "title": f"手账日记 ({log.incident_date})" if log else "手账日记",
            "badge_label": "手账日记",
            "image_url": "/static/icons/ic_diary_reward.png",
            "theme_color": "#3B82F6"
        }
    elif target_type.target_code == "PRIZE":
        prize = db.query(Prize).get(tx.target_id)
        return {
            "title": prize.name if prize else "神秘宝箱",
            "badge_label": "宝箱奖品",
            "image_url": prize.image_url if prize else "/static/icons/ic_chest.png",
            "theme_color": "#EF4444"
        }
    return {"title": "系统奖励", "badge_label": "其他", "image_url": None}
```

---

## 5. Admin Web 控制台交互与蒙特卡洛模拟器

在 `backend/app/templates/admin.html` 中新增【🥚 每日签到与蛋能量调控面板】：

```html
<div class="glass-card">
  <h3>🥚 每日签到与蛋能量调控中心</h3>
  <form id="checkin-config-form">
    <div class="form-row">
      <label>日常保底能量 (base_min):</label>
      <input type="number" id="base_min" value="5" min="1" max="100">
      <label>日常最高能量 (base_max):</label>
      <input type="number" id="base_max" value="15" min="1" max="100">
    </div>
    <div class="form-row">
      <label>暴击概率 (0~1):</label>
      <input type="number" id="crit_rate" value="0.15" step="0.01" min="0" max="1">
      <label>暴击能量区间:</label>
      <input type="number" id="crit_min" value="30"> ~ <input type="number" id="crit_max" value="66">
    </div>
    <div class="form-row">
      <label><input type="checkbox" id="streak_enabled" checked> 启用连签加成</label>
      <input type="text" id="streak_rules" value='{"3": 5, "7": 20}' placeholder='{"3": 5, "7": 20}'>
    </div>
    <button type="button" class="btn btn-secondary" onclick="runMonteCarloSimulation()">🎲 模拟 1000 次签到期望</button>
    <button type="submit" class="btn btn-primary">💾 保存配置</button>
  </form>
  <div id="simulation-result" class="metric-box" style="display:none; margin-top:12px;"></div>
</div>

<script>
function runMonteCarloSimulation() {
  const bMin = parseInt(document.getElementById('base_min').value);
  const bMax = parseInt(document.getElementById('base_max').value);
  const cRate = parseFloat(document.getElementById('crit_rate').value);
  const cMin = parseInt(document.getElementById('crit_min').value);
  const cMax = parseInt(document.getElementById('crit_max').value);
  
  let total = 0, crits = 0;
  for(let i=0; i<1000; i++) {
    if(Math.random() < cRate) {
      crits++;
      total += Math.floor(Math.random() * (cMax - cMin + 1)) + cMin;
    } else {
      total += Math.floor(Math.random() * (bMax - bMin + 1)) + bMin;
    }
  }
  const avg = (total / 1000).toFixed(1);
  const simDiv = document.getElementById('simulation-result');
  simDiv.style.display = 'block';
  simDiv.innerHTML = `📊 模拟 1000 次结果：平均单次收益 <b>${avg}</b> 蛋能量 | 触发暴击 <b>${crits}</b> 次 (${(crits/10).toFixed(1)}%) | 全勤每周约获 <b>${(avg*7).toFixed(0)}</b> 蛋能量`;
}
</script>
```

---

## 6. Android 客户端 UI/UX 改造方案

#### (1) 组件拆分与文件目录规划 (严格遵守单文件 < 500 行规范)
```
app/src/main/java/com/example/dinoroar/
  ├── ui/main/
  │   ├── MainScreenViewModel.kt          (扩展签到状态流与明细加载)
  │   └── components/
  │       ├── StickerEnergyPouchPanel.kt  (改造：右侧加入恐龙蛋签到按钮)
  │       ├── CheckInDialog.kt            [NEW] (敲蛋破壳动画、暴击金色粒子、7天打卡条)
  │       └── EnergyHistorySheet.kt       [NEW] (生动图鉴式流水抽屉，图文展示变动来源)
  ├── data/local/
  │   └── Entities.kt                     (LogEntity 增加 serverId: Int)
  └── network/
      └── DinoApiService.kt               (新增签到与账本接口 DTO)
```

#### (2) 核心交互动效：`CheckInDialog.kt`
- **初始态**：展示一颗微微摇晃发光的 3D 恐龙蛋，附带提示“轻触敲碎恐龙蛋”；
- **点击敲蛋**：伴随轻快振动（Haptic Feedback），蛋壳分两半爆裂，飞出绿色/金色小恐龙粒子；
- **领奖呈现**：
  - 常规奖励：绿光环绕，提示 `+12 蛋能量`；
  - 欧皇暴击：满屏金色烟花与恐龙吼叫动画，醒目标注 `🔥 欧皇大暴击！+52 蛋能量`；
- **打卡足迹**：弹窗底部水平排布 7 天连续脚印胶囊，今日高亮打勾。

#### (3) 状态同步与离线安全
```kotlin
// MainScreenViewModel.kt
fun performCheckIn(onSuccess: (CheckInResultDto) -> Unit, onError: (String) -> Unit) {
    if (!networkManager.isOnline()) {
        onError("⚠️ 请连接恐龙风暴基站进行敲蛋签到")
        return
    }
    viewModelScope.launch {
        try {
            val result = apiService.checkIn(requestUuid = UUID.randomUUID().toString())
            securePrefs.eggEnergy = result.total_egg_energy
            _checkInStatus.value = CheckInStatusUiState.CheckedIn(result)
            onSuccess(result)
        } catch (e: Exception) {
            onError(e.message ?: "签到失败，请稍后重试")
        }
    }
}
```
