# 技术设计方案：旧前端代码备份清理、SPA 路由精简与 186 全新部署验证

## 1. 架构概览与目标

本方案旨在将 DinoRoar 后端服务从“Jinja2 / Vue3 混合模式”彻底转变为纯正的“前后端解耦 RESTful API + 单页应用静态托管”架构，并在 186 测试服务器上完成挂载清理、干净环境重置及全链路 E2E 测试数据录入与接口检测。

```
┌────────────────────────────────────────────────────────┐
│                   Web 浏览器客户端                     │
└──────────────────────────┬─────────────────────────────┘
                           │ 页面请求 / 静态资源 / REST API
                           ▼
┌────────────────────────────────────────────────────────┐
│                   FastAPI 后端服务                     │
│                                                        │
│  ┌──────────────────────┐    ┌──────────────────────┐  │
│  │  SPA 静态托管入口    │    │  RESTful JSON APIs   │  │
│  │  (pages.py)          │    │  (/api/*)            │  │
│  │  返回 dist/index.html│    │  用户/贴纸/画布/签到 │  │
│  └──────────┬───────────┘    └──────────┬───────────┘  │
└─────────────┼───────────────────────────┼──────────────┘
              │                           │
              ▼                           ▼
┌─────────────────────────┐    ┌─────────────────────────┐
│ Vue 3 静态编译产物      │    │ SQLite 数据库与存储     │
│ (static/dist/assets/*)  │    │ (/opt/docker/dinoroar)  │
└─────────────────────────┘    └─────────────────────────┘
```

---

## 2. 详细技术实现方案

### 2.1 第一阶段：历史旧代码打包备份

在执行任何物理删除之前，编写专用备份脚本，将历史原生代码完整归档：
* **源文件路径**：
  * `backend/app/templates/`（20 个 Jinja2 HTML 模板，包含所有旧后台与旧前台）
  * `backend/app/static/js/`（21 个 Vanilla JS 脚本文件）
  * `backend/app/static/css/admin_base.css`、`admin_stickers.css`、`dashboard.css`
* **目标路径**：[docs/legacy_frontend_vanilla_backup.zip](file:///e:/code/DinoRoar/docs/legacy_frontend_vanilla_backup.zip)
* **校验逻辑**：检查 zip 包内文件数（$\ge 44$ 个文件）和文件大小有效性后方可触发删除。

### 2.2 第二阶段：旧代码清理与后端精简

#### 2.2.1 物理删除废弃资产
1. 删除目录：`backend/app/templates/`
2. 删除目录：`backend/app/static/js/`
3. 删除废弃样式表：`backend/app/static/css/admin_base.css`、`admin_stickers.css`、`dashboard.css`
4. **受保护保留资产**：
   * `backend/app/static/images/`（恐龙头像、launcher 图标、默认画布图等）
   * `backend/app/static/fonts/` 与 `fonts.css`
   * `backend/app/static/dist/`（Vue 3 编译产物）

#### 2.2.2 路由层精简 ([backend/app/routers/pages.py](file:///e:/code/DinoRoar/backend/app/routers/pages.py))
彻底移除 `Jinja2Templates`、`templates_dir` 和 fallback 字典，重构为极简高效的 SPA 页面服务：
```python
from pathlib import Path
from fastapi import APIRouter, Request
from fastapi.responses import FileResponse

router = APIRouter(tags=["Web Pages"])

app_dir = Path(__file__).resolve().parent.parent
spa_index_file = app_dir / "static" / "dist" / "index.html"

NO_CACHE_HEADERS = {
    "Cache-Control": "no-cache, no-store, must-revalidate",
    "Pragma": "no-cache",
    "Expires": "0"
}

@router.get("/login")
@router.get("/admin")
@router.get("/admin/{subpath:path}")
@router.get("/")
@router.get("/{full_path:path}")
async def serve_spa_page(request: Request):
    """
    统一将所有 Web 页面请求导流至 Vue 3 SPA 单页应用 index.html
    由前端 Vue Router 接管客户端路由与鉴权拦截
    """
    if spa_index_file.exists():
        return FileResponse(str(spa_index_file), headers=NO_CACHE_HEADERS)
    return FileResponse(str(spa_index_file), headers=NO_CACHE_HEADERS)
```

#### 2.2.3 依赖清理 ([backend/requirements.txt](file:///e:/code/DinoRoar/backend/requirements.txt))
从依赖清单中剔除 `jinja2>=3.1.3`，减少镜像构建层与运行时依赖。

---

### 2.3 第三阶段：186 服务器挂载清理与全新部署

部署脚本升级与执行流程（`deploy_186_vue3_port8081.py`）：
1. **本地构建**：在 `frontend/` 下运行 `npm run build`，并将输出无损同步至 `backend/app/static/dist/`；
2. **本地打包**：将清洗后的 `backend` 与 `docker-compose.186.yml` 打包为部署包；
3. **远程环境深度清理**：
   - 停止并强杀旧容器：`docker compose -f docker-compose.186.yml down -v`
   - **清理宿主机数据挂载目录**：
     ```bash
     rm -rf /opt/docker/dinoroar/data/* /opt/docker/dinoroar/uploads/*
     mkdir -p /opt/docker/dinoroar/data /opt/docker/dinoroar/uploads
     ```
4. **镜像构建与启动**：
   - 使用 `--no-cache` 重新构建 `dinoroar-app:vue3-8081`；
   - 启动全新容器，验证系统默认数据初始化种子（`system_init.py` 自动生成系统预置用户与分类）。

---

### 2.4 第四阶段：全链路 E2E 接口测试与数据录入套件

编写专用的自动化测试脚本 `test_clean_186_e2e.py`，模拟真实使用场景执行全接口与测试数据录入：

| 模块序号 | 测试范围与接口 | 验证重点与测试数据录入 |
|---|---|---|
| **1** | 健康检查 `/api/health` | 验证服务存活状态与 mDNS 广播状态 |
| **2** | 认证体系 `/api/auth/login`、`/api/auth/me` | 验证默认管理员账号登录、获取个人信息与 Token |
| **3** | 用户管理 `/api/admin/users` | 创建测试儿童用户（`child_tester`）、重置密码、更新信息 |
| **4** | 贴纸管理 `/api/admin/stickers/series`、`/api/stickers` | 创建测试贴纸系列「侏罗纪探险」、录入测试贴纸条目与多状态流转 |
| **5** | 画布套件 `/api/admin/canvases/series`、`/api/canvases` | 创建测试画布系列「史前森林」、录入不同比例规格的画布实例 |
| **6** | 促销与兑换码 `/api/shop/promotions`、`/api/shop/promocodes` | 创建限时折扣促销活动、批量生成 10 个兑换码、执行核销操作 |
| **7** | 每日签到与调控 `/api/admin/checkin/config`、`/api/checkin` | 更新阶梯连签配置、执行 1000 次蒙特卡洛期望测算、模拟敲蛋签到与暴击结算 |
| **8** | 蛋能量对账台 `/api/energy/balance`、`/api/admin/energy/stats` | 验证充值/签到流水入账、核对平台收支统计与明细列表 |
| **9** | 日记与人物 `/api/persons`、`/api/logs` | 创建人物「小恐龙妈妈」、发表包含心情与贴纸绑定的测试手账 |
| **10** | SPA 路由直达与静态资源返回 | 测试 `/login`、`/admin/stickers`、`/admin/checkin`、`/admin/energy/ledger` 与 `/assets/*.js` |

---

## 3. 风险与防御对策

1. **误删静态资源导致图片/字体缺失**：
   - 严密设置保留清单，仅删除确认为 Jinja2 专用的 `templates/`、`static/js/` 和旧 css，严禁删除 `static/images/` 与 `static/fonts/`。
2. **挂载目录清理导致容器启动权限问题**：
   - 挂载目录清理后自动 `mkdir -p` 并在启动后由容器内部校验权限。
3. **SPA 刷新 404**：
   - `pages.py` 对所有非 API 路径兜底返回 `dist/index.html`，彻底杜绝路由刷新 404。
