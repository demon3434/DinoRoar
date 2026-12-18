/**
 * 孩子端蛋能量银行流水账本分页查询、统计卡片及统一弹窗交互守卫模块
 */

let currentLedgerFilter = 'all';
let currentLedgerTimeRange = 'all';
let ledgerCurrentPage = 1;
let ledgerPageSize = 20;
let ledgerTotalCount = 0;
let ledgerTotalPages = 1;
let ledgerIsLoading = false;
let currentLedgerItems = [];

function bindBackdropGuard(modalId, closeFn) {
    const modal = document.getElementById(modalId);
    if (!modal || modal.dataset.guardBound === '1') return;
    modal.dataset.guardBound = '1';
    let mouseDownOnBackdrop = false;
    modal.addEventListener('mousedown', (e) => {
        mouseDownOnBackdrop = (e.target === modal);
    });
    modal.addEventListener('click', (e) => {
        if (e.target === modal && mouseDownOnBackdrop) {
            closeFn();
        }
        mouseDownOnBackdrop = false;
    });
}

function initDashboardModalGuards() {
    bindBackdropGuard('energyLedgerModal', closeEnergyLedgerModal);
    bindBackdropGuard('energyReceiptModal', () => {
        if (typeof closeEnergyReceipt === 'function') closeEnergyReceipt();
    });
    bindBackdropGuard('eggEnergyHelpModal', () => {
        const helpModal = document.getElementById('eggEnergyHelpModal');
        if (helpModal) helpModal.style.display = 'none';
    });

    if (!window.__dashboardEscBound) {
        window.__dashboardEscBound = true;
        document.addEventListener('keydown', (e) => {
            if (e.key !== 'Escape') return;
            // 分层关闭：仅关闭最顶层可见弹窗，防止多层嵌套全部关闭
            const receiptModal = document.getElementById('energyReceiptModal');
            if (receiptModal && receiptModal.style.display === 'flex') {
                if (typeof closeEnergyReceipt === 'function') closeEnergyReceipt();
                return;
            }
            const ledgerModal = document.getElementById('energyLedgerModal');
            if (ledgerModal && ledgerModal.style.display === 'flex') {
                closeEnergyLedgerModal();
                return;
            }
            const helpModal = document.getElementById('eggEnergyHelpModal');
            if (helpModal && helpModal.style.display === 'flex') {
                helpModal.style.display = 'none';
            }
        });
    }
}

function openEnergyLedgerModal() {
    const modal = document.getElementById('energyLedgerModal');
    if (modal) {
        modal.style.display = 'flex';
        currentLedgerTimeRange = 'all';
        switchLedgerFilter('all');
    }
}

function closeEnergyLedgerModal() {
    const modal = document.getElementById('energyLedgerModal');
    if (modal) modal.style.display = 'none';
}

function switchLedgerFilter(type) {
    currentLedgerFilter = type;
    document.querySelectorAll('.ledger-filter-btn').forEach(btn => {
        btn.classList.remove('active');
        btn.style.background = 'var(--card-bg)';
        btn.style.color = 'var(--text-muted)';
        btn.style.borderColor = 'var(--card-border)';
    });

    const activeMap = { all: 'btnFilterAll', income: 'btnFilterIncome', expense: 'btnFilterExpense' };
    const activeBtn = document.getElementById(activeMap[type]);
    if (activeBtn) {
        if (type === 'expense') {
            activeBtn.style.background = 'var(--dino-orange, #ea580c)';
            activeBtn.style.color = '#ffffff';
            activeBtn.style.borderColor = 'var(--dino-orange, #ea580c)';
        } else if (type === 'income') {
            activeBtn.style.background = 'var(--dino-green, #16a34a)';
            activeBtn.style.color = '#ffffff';
            activeBtn.style.borderColor = 'var(--dino-green, #16a34a)';
        } else {
            activeBtn.style.background = 'var(--accent-sunny, #f59e0b)';
            activeBtn.style.color = 'var(--bg-main, #111)';
            activeBtn.style.borderColor = 'var(--accent-sunny, #f59e0b)';
        }
    }
    loadEnergyLedgerPage(1);
}

function switchTimeRange(range) {
    currentLedgerTimeRange = (currentLedgerTimeRange === range) ? 'all' : range;
    loadEnergyLedgerPage(1);
}

function resetTimeAndFilter() {
    currentLedgerTimeRange = 'all';
    switchLedgerFilter('all');
}

function changeLedgerPage(delta) {
    const targetPage = ledgerCurrentPage + delta;
    if (targetPage >= 1 && targetPage <= ledgerTotalPages) {
        loadEnergyLedgerPage(targetPage);
    }
}

function changeLedgerPageSize(size) {
    ledgerPageSize = parseInt(size, 10) || 20;
    loadEnergyLedgerPage(1);
}

function loadEnergyLedger() {
    loadEnergyLedgerPage(ledgerCurrentPage);
}

function updateLedgerSummaryAndCards(summary) {
    if (summary) {
        const pairs = [
            ['ledgerBalance', summary.current_balance || 0],
            ['ledgerToday', `+${summary.today_income || 0}`],
            ['ledgerTodayExp', `-${summary.today_expense || 0}`],
            ['ledgerWeekInc', `+${summary.week_income || 0}`],
            ['ledgerWeekExp', `-${summary.week_expense || 0}`],
            ['ledgerMonthIncome', `+${summary.month_total_income || 0}`],
            ['ledgerMonthExpense', `-${summary.month_total_expense || 0}`],
            ['ledgerLastMonthIncome', `+${summary.last_month_income || 0}`],
            ['ledgerLastMonthExpense', `-${summary.last_month_expense || 0}`],
            ['ledgerYearIncome', `+${summary.year_income || 0}`],
            ['ledgerYearExpense', `-${summary.year_expense || 0}`]
        ];
        pairs.forEach(([id, txt]) => {
            const el = document.getElementById(id);
            if (el) el.textContent = txt;
        });
    }

    const timeCardIds = {
        today: 'cardTimeToday',
        week: 'cardTimeWeek',
        month: 'cardTimeMonth',
        last_month: 'cardTimeLastMonth',
        year: 'cardTimeYear'
    };
    Object.entries(timeCardIds).forEach(([rKey, id]) => {
        const cardEl = document.getElementById(id);
        if (!cardEl) return;
        const active = rKey === currentLedgerTimeRange;
        cardEl.style.background = active ? 'rgba(245, 158, 11, 0.14)' : 'var(--card-bg)';
        cardEl.style.borderColor = active ? 'var(--accent-sunny, #f59e0b)' : 'var(--card-border)';
        cardEl.style.boxShadow = active ? '0 2px 8px rgba(245, 158, 11, 0.2)' : 'none';
    });

    const resetBtn = document.getElementById('btnResetTimeRange');
    if (resetBtn) {
        resetBtn.style.display = currentLedgerTimeRange !== 'all' ? 'inline-block' : 'none';
    }
}

function updateLedgerPaginationControls() {
    const prevBtn = document.getElementById('btnLedgerPrevPage');
    const nextBtn = document.getElementById('btnLedgerNextPage');
    const pageInfoEl = document.getElementById('ledgerPageInfo');
    const selectEl = document.getElementById('ledgerPageSizeSelect');

    if (selectEl && String(selectEl.value) !== String(ledgerPageSize)) {
        selectEl.value = String(ledgerPageSize);
    }

    const isPrevDisabled = (ledgerCurrentPage <= 1);
    const isNextDisabled = (ledgerCurrentPage >= ledgerTotalPages || ledgerTotalCount === 0);

    if (prevBtn) {
        prevBtn.disabled = isPrevDisabled;
        prevBtn.style.opacity = isPrevDisabled ? '0.35' : '1';
        prevBtn.style.cursor = isPrevDisabled ? 'not-allowed' : 'pointer';
    }
    if (nextBtn) {
        nextBtn.disabled = isNextDisabled;
        nextBtn.style.opacity = isNextDisabled ? '0.35' : '1';
        nextBtn.style.cursor = isNextDisabled ? 'not-allowed' : 'pointer';
    }
    if (pageInfoEl) {
        pageInfoEl.textContent = `第 ${ledgerCurrentPage} / ${ledgerTotalPages} 页 (共 ${ledgerTotalCount} 笔)`;
    }
}

async function loadEnergyLedgerPage(page = 1) {
    if (ledgerIsLoading) return;
    ledgerIsLoading = true;
    ledgerCurrentPage = page;

    const container = document.getElementById('ledgerListContainer');
    if (!container) {
        ledgerIsLoading = false;
        return;
    }

    container.innerHTML = `<div style="text-align:center; padding:45px; color:var(--text-muted); font-size:0.82rem;">⏳ 正在查询银行流水 (第 ${page} 页)...</div>`;

    try {
        const authToken = typeof token !== 'undefined' ? token : (localStorage.getItem('token') || '');
        const url = `/api/energy/transactions?filter_type=${currentLedgerFilter}&time_range=${currentLedgerTimeRange}&page=${page}&page_size=${ledgerPageSize}`;
        const res = await fetch(url, { headers: { 'Authorization': 'Bearer ' + authToken } });
        if (!res.ok) throw new Error('获取流水失败');
        const data = await res.json();

        updateLedgerSummaryAndCards(data.summary);
        ledgerTotalCount = data.total || 0;
        ledgerTotalPages = Math.max(1, Math.ceil(ledgerTotalCount / ledgerPageSize));
        currentLedgerItems = data.items || [];
        updateLedgerPaginationControls();
        renderLedgerList(container);
    } catch (e) {
        console.error('加载蛋能量账本异常', e);
    } finally {
        ledgerIsLoading = false;
    }
}

function renderLedgerList(container) {
    if (currentLedgerItems.length === 0) {
        container.innerHTML = `
            <div style="text-align:center; padding:35px 20px; color:var(--text-muted);">
                <div style="font-size:1.8rem; margin-bottom:6px;">📜</div>
                <div style="font-size:0.85rem; font-weight:bold; color:var(--text-main);">当前筛选条件下暂无蛋能量流水</div>
                <div style="font-size:0.75rem; margin-top:4px;">可切换上方时间段或收支分类查看</div>
            </div>
        `;
        return;
    }

    let html = '';
    currentLedgerItems.forEach((tx, idx) => {
        const isIncome = tx.change_amount > 0;
        const amtStr = isIncome ? `+${tx.change_amount}` : `${tx.change_amount}`;
        const amtColor = isIncome ? 'var(--dino-green, #16a34a)' : 'var(--dino-orange, #ea580c)';

        let typeEmoji = isIncome ? '🥚' : '🛍️';
        if (tx.target_type_id === 3 || tx.event_type_id === 201) typeEmoji = '📝';
        else if (tx.target_type_id === 2 || tx.event_type_id === 101) typeEmoji = '🥚';
        else if (tx.target_type_id === 1 || tx.event_type_id === 301) typeEmoji = '🛍️';
        else if (tx.target_type_id === 4 || tx.event_type_id === 401) typeEmoji = '🎁';

        const bgLightColor = isIncome ? 'rgba(34, 197, 94, 0.12)' : 'rgba(234, 88, 12, 0.12)';
        const borderLightColor = isIncome ? 'rgba(34, 197, 94, 0.3)' : 'rgba(234, 88, 12, 0.3)';
        const dirTagText = isIncome ? '📈 获得' : '📉 消耗';
        const displayTitle = tx.title || tx.event_name || (isIncome ? '获得蛋能量' : '消耗蛋能量');
        const displaySubtitle = tx.subtitle || (tx.asset_display && tx.asset_display.subtitle) || '';
        const rawImgUrl = tx.image_url || (tx.asset_display && tx.asset_display.image_url) || null;
        const timeStr = tx.created_at ? tx.created_at.replace('T', ' ').substring(0, 16) : '';
        const rawMul = Number(tx.boost_multiplier || (tx.asset_display && tx.asset_display.detail_info && tx.asset_display.detail_info.boost_multiplier) || 0);
        const boostBadgeHtml = rawMul > 1
            ? `<span style="font-size:0.62rem; font-weight:800; color:#b45309; background:rgba(245, 158, 11, 0.16); border:1px solid rgba(245, 158, 11, 0.45); padding:1px 5px; border-radius:4px; flex-shrink:0;">🔥 ${Number(rawMul.toFixed(2))}×</span>`
            : '';

        html += `
            <div onclick="openEnergyReceiptByIndex(${idx})" style="background:var(--card-bg); border:1px solid var(--card-border); border-radius:12px; padding:10px 12px; display:flex; align-items:center; justify-content:space-between; cursor:pointer; transition:all 0.2s;" onmouseover="this.style.borderColor='var(--accent-sunny, #f59e0b)'" onmouseout="this.style.borderColor='var(--card-border)'">
                <div style="display:flex; align-items:center; gap:10px; overflow:hidden; flex:1; min-width:0;">
                    <div style="width:38px; height:38px; border-radius:10px; background:${bgLightColor}; border:1px solid ${borderLightColor}; display:flex; align-items:center; justify-content:center; font-size:1.25rem; flex-shrink:0;">
                        ${typeEmoji}
                    </div>
                    <div style="overflow:hidden; flex:1; min-width:0;">
                        <div style="display:flex; align-items:center; gap:6px; flex-wrap:nowrap;">
                            <span style="font-weight:800; font-size:0.84rem; color:var(--text-main); white-space:nowrap; overflow:hidden; text-overflow:ellipsis;">${displayTitle}</span>
                            <span style="font-size:0.62rem; font-weight:700; color:${amtColor}; background:${bgLightColor}; border:1px solid ${borderLightColor}; padding:1px 5px; border-radius:4px; flex-shrink:0;">${dirTagText}</span>
                            ${boostBadgeHtml}
                        </div>
                        ${displaySubtitle ? `<div style="font-size:0.73rem; color:var(--text-muted); margin-top:2px; white-space:nowrap; overflow:hidden; text-overflow:ellipsis;" title="${displaySubtitle}">${displaySubtitle}</div>` : ''}
                        <div style="font-size:0.68rem; color:var(--text-muted); opacity:0.85; margin-top:2px;">🕒 ${timeStr}</div>
                    </div>
                </div>
                ${rawImgUrl ? `<div style="width:36px; height:36px; border-radius:8px; background:rgba(0,0,0,0.04); border:1px solid var(--card-border); display:flex; align-items:center; justify-content:center; flex-shrink:0; margin:0 10px; overflow:hidden;"><img src="${rawImgUrl}" onerror="this.parentElement.style.display='none'" style="width:100%; height:100%; object-fit:contain;" /></div>` : ''}
                <div style="text-align:right; flex-shrink:0; min-width:56px;">
                    <div style="font-size:0.96rem; font-weight:900; color:${amtColor}; font-family:monospace;">${amtStr}</div>
                    <div style="font-size:0.68rem; color:var(--text-muted); margin-top:2px; white-space:nowrap;">结余 ${tx.balance_after}</div>
                </div>
            </div>
        `;
    });

    container.innerHTML = html;
}

window.openEnergyLedgerModal = openEnergyLedgerModal;
window.closeEnergyLedgerModal = closeEnergyLedgerModal;
window.switchLedgerFilter = switchLedgerFilter;
window.switchTimeRange = switchTimeRange;
window.resetTimeAndFilter = resetTimeAndFilter;
window.changeLedgerPage = changeLedgerPage;
window.changeLedgerPageSize = changeLedgerPageSize;
window.loadEnergyLedger = loadEnergyLedger;
window.loadEnergyLedgerPage = loadEnergyLedgerPage;
window.initDashboardModalGuards = initDashboardModalGuards;

