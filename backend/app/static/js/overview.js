/**
 * 孩子端首页看板核心模块：蛋能量概览、时光机周期统计、日记中的 ta 展示
 */

let currentOverviewStats = {};
let globalPersons = [];
let globalPersonsMap = {};

let currentPeriodReviews = {};
let currentActivePeriod = 'week';
let currentCategorySummaries = [];
let currentActiveCategoryUuid = null;

async function initOverviewPage() {
    if (typeof initDashboardModalGuards === 'function') {
        initDashboardModalGuards();
    }
    try {
        await fetchSharedDinoConfig();
        await fetchPersons();
        await updateOverview();
        loadDashboardBoostBanner();
        loadDashboardPromoBanner();
    } catch (e) {
        console.error('Failed to initialize overview page', e);
    }
}

function formatBoostMultiplier(val) {
    const n = Number(val);
    if (!Number.isFinite(n)) return String(val || '1');
    return String(Number(n.toFixed(2)));
}

async function loadDashboardBoostBanner() {
    try {
        const authToken = typeof token !== 'undefined' ? token : (localStorage.getItem('token') || '');
        if (!authToken) return;
        const res = await fetch('/api/energy-boosts/active-summary', {
            headers: { 'Authorization': 'Bearer ' + authToken }
        });
        if (!res.ok) return;
        const data = await res.json();
        const bannerEl = document.getElementById('dashboardBoostBanner');
        const titleEl = document.getElementById('dashboardBoostTitle');
        const descEl = document.getElementById('dashboardBoostDesc');
        const previewEl = document.getElementById('dashboardBoostPreview');
        if (!bannerEl) return;

        const c = data && data.has_active ? data.primary_campaign : null;
        if (!c) {
            bannerEl.style.display = 'none';
            return;
        }
        const mulText = formatBoostMultiplier(c.multiplier);
        if (titleEl) {
            titleEl.textContent = `⚡ 蛋能量翻倍中 · ${mulText}× ${c.name || ''}`;
        }

        const parts = [];
        parts.push(c.reward_scope === 'DIARY_MEDIA_ONLY' ? '仅图文/音视频日记翻倍' : '写新日记全部翻倍');
        if (c.min_content_length > 0) parts.push(`正文至少 ${c.min_content_length} 字`);
        if (c.daily_limit_per_user > 0) {
            const rem = c.remaining_count_today !== null && c.remaining_count_today !== undefined
                ? c.remaining_count_today
                : Math.max(0, c.daily_limit_per_user - (c.used_count_today || 0));
            parts.push(`今日剩余 ${rem}/${c.daily_limit_per_user} 次`);
        } else {
            parts.push('今日不限次数');
        }
        if (c.description) parts.push(c.description);
        if (descEl) descEl.textContent = parts.join(' · ');

        if (previewEl) {
            const txtE = c.text_preview_energy !== undefined ? c.text_preview_energy : 10;
            const mediaE = c.media_preview_energy !== undefined ? c.media_preview_energy : 30;
            previewEl.textContent = `✍️ +${txtE} / 🖼️ +${mediaE} 🥚`;
        }
        bannerEl.style.display = 'flex';
    } catch (e) {
        console.error('加载蛋能量加倍横幅失败', e);
    }
}

async function loadDashboardPromoBanner() {
    try {
        const res = await fetch('/api/promotions/active-summary');
        if (!res.ok) return;
        const promos = await res.json();
        const bannerEl = document.getElementById('dashboardPromoBanner');
        const titleEl = document.getElementById('dashboardPromoTitle');
        const descEl = document.getElementById('dashboardPromoDesc');
        if (bannerEl && promos && promos.length > 0) {
            const p = promos[0];
            if (titleEl) titleEl.textContent = `🎉 节日特惠：${p.name}`;
            const ruleText = (p.rules_summary && p.rules_summary.length > 0)
                ? p.rules_summary.join(' · ')
                : (p.description ? p.description : '手账商城贴纸、画布特惠打折中，快去选购吧！');
            if (descEl) descEl.textContent = `✨ ${ruleText}`;
            bannerEl.style.display = 'flex';
        }
    } catch (e) {
        console.error('加载看板活动横幅失败', e);
    }
}

async function fetchPersons() {
    try {
        const authToken = typeof token !== 'undefined' ? token : (localStorage.getItem('token') || '');
        const res = await fetch('/api/persons/sync', {
            method: 'POST',
            headers: {
                'Content-Type': 'application/json',
                'Authorization': 'Bearer ' + authToken
            },
            body: JSON.stringify({ persons: [], deleted_uuids: [] })
        });
        if (res.ok) {
            globalPersons = await res.json();
            globalPersonsMap = {};
            globalPersons.forEach(p => {
                globalPersonsMap[p.uuid] = p;
            });
        }
    } catch (e) {
        console.error('Failed to load persons', e);
    }
}

function showLogDetail(logUuid) {
    window.location.href = `/diary/detail?uuid=${logUuid}`;
}

async function updateOverview() {
    try {
        const authToken = typeof token !== 'undefined' ? token : (localStorage.getItem('token') || '');
        const res = await fetch('/api/logs/stats/overview', {
            headers: { 'Authorization': 'Bearer ' + authToken }
        });
        if (!res.ok) {
            console.error('API overview failed with status:', res.status);
            return;
        }
        const stats = await res.json();
        currentOverviewStats = stats;

        if (stats.egg_energy) renderEggEnergy(stats.egg_energy);
        if (stats.period_reviews) {
            currentPeriodReviews = stats.period_reviews;
            renderPeriodReview();
        }
        if (stats.category_summaries) {
            currentCategorySummaries = stats.category_summaries;
            if (currentCategorySummaries.length > 0) {
                currentActiveCategoryUuid = currentCategorySummaries[0].uuid;
            }
            renderCategoryPersons();
        }
    } catch (e) {
        console.error('Failed to load dashboard overview data', e);
    }
}

window.showEggEnergyHelp = function() {
    const modal = document.getElementById('eggEnergyHelpModal');
    if (modal) modal.style.display = 'flex';
};

function renderEggEnergy(data) {
    const balanceEl = document.getElementById('eggEnergyBalance');
    let bal = data.balance;
    if (!bal) {
        const navEl = document.getElementById('navEggEnergy');
        if (navEl && navEl.textContent && parseInt(navEl.textContent, 10) > 0) {
            bal = parseInt(navEl.textContent, 10);
        }
    }
    if (balanceEl) balanceEl.textContent = bal || 0;

    const deltas = [
        ['deltaToday', data.today],
        ['deltaThisWeek', data.this_week],
        ['deltaLastWeek', data.last_week],
        ['deltaThisMonth', data.this_month]
    ];
    deltas.forEach(([id, val]) => {
        const el = document.getElementById(id);
        if (el) el.textContent = `+${val || 0} ⚡`;
    });
}

window.switchPeriodTab = function(periodKey) {
    currentActivePeriod = periodKey;
    const btnIds = { week: 'pTab-week', month: 'pTab-month', last_month: 'pTab-last_month', year: 'pTab-year' };
    Object.keys(btnIds).forEach(k => {
        const btn = document.getElementById(btnIds[k]);
        if (!btn) return;
        btn.style.background = k === periodKey ? 'var(--accent-sunny, #f59e0b)' : 'transparent';
        btn.style.color = k === periodKey ? 'var(--bg-main, #111)' : 'var(--text-muted)';
    });
    renderPeriodReview();
};

function renderPeriodReview() {
    const data = currentPeriodReviews[currentActivePeriod];
    if (!data) return;

    const dateRangeEl = document.getElementById('periodDateRange');
    if (dateRangeEl) dateRangeEl.textContent = `📅 周期范围: ${data.date_range_str || ''}`;

    const countEl = document.getElementById('periodLogCount');
    if (countEl) countEl.textContent = `${data.count || 0} 篇`;

    const diffEl = document.getElementById('periodLogDiff');
    if (diffEl) {
        const diffVal = data.diff || 0;
        if (diffVal > 0) {
            diffEl.textContent = `(比上期 +${diffVal} 📈)`;
            diffEl.style.color = '#22c55e';
        } else if (diffVal < 0) {
            diffEl.textContent = `(比上期 ${diffVal} 📉)`;
            diffEl.style.color = '#ef4444';
        } else {
            diffEl.textContent = '(与上期持平)';
            diffEl.style.color = 'var(--text-muted)';
        }
    }

    const pcts = data.mood_percentages || [0, 0, 0];
    const [high, mid, low] = [pcts[0] || 0, pcts[1] || 0, pcts[2] || 0];

    const barHigh = document.getElementById('moodBarHigh');
    const barMid = document.getElementById('moodBarMid');
    const barLow = document.getElementById('moodBarLow');
    if (barHigh) barHigh.style.width = `${high}%`;
    if (barMid) barMid.style.width = `${mid}%`;
    if (barLow) barLow.style.width = `${low}%`;

    const pctHighEl = document.getElementById('pctHigh');
    const pctMidEl = document.getElementById('pctMid');
    const pctLowEl = document.getElementById('pctLow');
    if (pctHighEl) pctHighEl.textContent = `${high}%`;
    if (pctMidEl) pctMidEl.textContent = `${mid}%`;
    if (pctLowEl) pctLowEl.textContent = `${low}%`;

    const container = document.getElementById('periodTopPersonsContainer');
    if (!container) return;
    container.innerHTML = '';

    const topList = data.top_persons || [];
    if (topList.length === 0) {
        container.innerHTML = `
            <div style="grid-column: span 3; font-size: 0.75rem; color: var(--text-muted); font-family: monospace; text-align: center; padding: 16px;">
                本周期还没有写过小伙伴呢 🦖
            </div>
        `;
        return;
    }

    const rankColors = ['#f59e0b', '#3b82f6', '#22c55e'];
    topList.forEach((item, idx) => {
        const color = rankColors[idx] || '#22c55e';
        const card = document.createElement('div');
        card.style = 'background: var(--card-bg); border: 1px solid var(--card-border); border-radius: 12px; padding: 8px; display: flex; flex-direction: column; align-items: center; justify-content: center; gap: 4px; font-family: monospace;';
        card.innerHTML = `
            <div style="width: 18px; height: 18px; border-radius: 50%; background: ${color}20; color: ${color}; font-size: 0.65rem; font-weight: bold; display: flex; align-items: center; justify-content: center;">${idx + 1}</div>
            <div style="font-size: 0.75rem; font-weight: bold; color: var(--text-main); white-space: nowrap; overflow: hidden; text-overflow: ellipsis; max-width: 100%;">${item.name}</div>
            <div style="font-size: 0.65rem; color: var(--text-muted);">提及 ${item.count} 次</div>
        `;
        container.appendChild(card);
    });
}

window.switchCategoryTab = function(catUuid) {
    currentActiveCategoryUuid = catUuid;
    renderCategoryPersons();
};

function renderCategoryPersons() {
    const tabsContainer = document.getElementById('categoryTabsContainer');
    const personsContainer = document.getElementById('categoryPersonsContainer');
    if (!tabsContainer || !personsContainer) return;

    tabsContainer.innerHTML = '';
    personsContainer.innerHTML = '';

    if (!currentCategorySummaries || currentCategorySummaries.length === 0) {
        personsContainer.innerHTML = `
            <div style="font-size: 0.8rem; color: var(--text-muted); font-family: monospace; text-align: center; padding: 30px;">
                🌴 还没有创建任何关系人分类哦
            </div>
        `;
        return;
    }

    currentCategorySummaries.forEach(cat => {
        const isSelected = cat.uuid === currentActiveCategoryUuid;
        const btn = document.createElement('button');
        btn.style = `background: ${isSelected ? 'var(--accent-sunny, #f59e0b)' : 'var(--card-bg)'}; color: ${isSelected ? 'var(--bg-main, #111)' : 'var(--text-muted)'}; border: 1px solid var(--card-border); padding: 4px 12px; border-radius: 10px; font-size: 0.75rem; font-weight: bold; cursor: pointer; white-space: nowrap; font-family: monospace; transition: all 0.2s;`;
        btn.textContent = `${cat.name} (${cat.persons ? cat.persons.length : 0})`;
        btn.onclick = () => switchCategoryTab(cat.uuid);
        tabsContainer.appendChild(btn);
    });

    const activeCat = currentCategorySummaries.find(c => c.uuid === currentActiveCategoryUuid) || currentCategorySummaries[0];
    if (!activeCat || !activeCat.persons || activeCat.persons.length === 0) {
        personsContainer.innerHTML = `
            <div style="font-size: 0.75rem; color: var(--text-muted); font-family: monospace; text-align: center; padding: 24px; background: var(--card-bg); border-radius: 12px; border: 1px dashed var(--card-border);">
                该分类下暂无小伙伴，可在关系人管理中添加哦
            </div>
        `;
        return;
    }

    activeCat.persons.forEach(p => {
        const item = document.createElement('div');
        item.style = 'background: var(--card-bg); border: 1px solid var(--card-border); border-radius: 12px; padding: 8px 12px; display: flex; align-items: center; justify-content: space-between; font-family: monospace;';
        const initial = p.name ? p.name.charAt(0) : '👤';
        item.innerHTML = `
            <div style="display: flex; align-items: center; gap: 10px;">
                <div style="width: 32px; height: 32px; border-radius: 50%; background: rgba(59, 130, 246, 0.15); border: 1px solid rgba(59, 130, 246, 0.3); color: var(--text-main); font-weight: bold; font-size: 0.8rem; display: flex; align-items: center; justify-content: center;">${initial}</div>
                <div>
                    <div style="font-size: 0.8rem; font-weight: bold; color: var(--text-main);">${p.name}</div>
                    <div style="font-size: 0.65rem; color: var(--text-muted);">📝 记录了 ${p.diary_count || 0} 篇日记</div>
                </div>
            </div>
            <div style="display: flex; gap: 6px; align-items: center;">
                ${p.happy_count > 0 ? `<span style="font-size: 0.7rem; background: rgba(34,197,94,0.12); color: #22c55e; border: 1px solid rgba(34,197,94,0.25); padding: 2px 6px; border-radius: 6px; font-weight: bold;">😊 ${p.happy_count}</span>` : ''}
                ${p.calm_count > 0 ? `<span style="font-size: 0.7rem; background: rgba(59,130,246,0.12); color: #3b82f6; border: 1px solid rgba(59,130,246,0.25); padding: 2px 6px; border-radius: 6px; font-weight: bold;">😐 ${p.calm_count}</span>` : ''}
                ${p.sad_count > 0 ? `<span style="font-size: 0.7rem; background: rgba(239,68,68,0.12); color: #ef4444; border: 1px solid rgba(239,68,68,0.25); padding: 2px 6px; border-radius: 6px; font-weight: bold;">😢 ${p.sad_count}</span>` : ''}
                ${(p.happy_count === 0 && p.calm_count === 0 && p.sad_count === 0) ? '<span style="font-size: 0.65rem; color: var(--text-muted);">暂无心情</span>' : ''}
            </div>
        `;
        personsContainer.appendChild(item);
    });
}

if (new URLSearchParams(window.location.search).get('open_ledger') === '1') {
    setTimeout(() => {
        if (typeof openEnergyLedgerModal === 'function') openEnergyLedgerModal();
    }, 200);
}

initOverviewPage();
