/**
 * 孩子端手账商城（贴纸 / 画布）共享 B1 主题合集封面墙与自适应专场控制器。
 * 严格禁用原生 window.alert / confirm / prompt，统一复用 base.html 自定义弹层。
 */
(function (global) {
    function webShowToast(message, type) {
        if (typeof global.showToast === 'function') {
            global.showToast(message, type || 'success');
        }
    }

    function showMallConfirm(title, message, confirmText) {
        if (typeof global.showCustomConfirm === 'function') {
            return global.showCustomConfirm(
                title || '🎉 确认兑换',
                message,
                confirmText || '✨ 立即兑换'
            );
        }
        webShowToast('确认弹窗组件未就绪，请刷新页面后重试', 'error');
        return Promise.resolve(false);
    }

    async function loadPromoBanner() {
        try {
            const res = await fetch('/api/promotions/active-summary');
            if (!res.ok) return;
            const promos = await res.json();
            const bannerContainer = document.getElementById('promoBannerContainer');
            const bannerText = document.getElementById('promoBannerText');
            const wallBannerContainer = document.getElementById('wallPromoBannerContainer');
            const wallBannerText = document.getElementById('wallPromoBannerText');

            if (promos && promos.length > 0) {
                const descList = promos.map((p) => {
                    const rText =
                        p.rules_summary && p.rules_summary.length > 0
                            ? p.rules_summary.join('，')
                            : p.description;
                    return rText ? `${p.name}（${rText}）` : p.name;
                }).join('； ');
                const fullText = `节日特惠活动进行中：${descList}`;
                if (bannerContainer && bannerText) {
                    bannerText.textContent = fullText;
                    bannerContainer.style.display = 'flex';
                }
                if (wallBannerContainer && wallBannerText) {
                    wallBannerText.textContent = fullText;
                    wallBannerContainer.style.display = 'flex';
                }
            }
        } catch (e) {
            console.error('加载促销横幅失败:', e);
        }
    }

    function createController(options) {
        let collections = [];
        let allSeries = [];
        let activeCollectionId = null;
        let activeSeriesId = null;
        let onlyUnowned = false;
        let searchKeyword = '';

        const wallView = document.getElementById('collectionWallView');
        const detailView = document.getElementById('collectionDetailView');
        const detailLayout = document.getElementById('mallDetailLayout');
        const wallGrid = document.getElementById('collectionWallGrid');
        const wallStatsEl = document.getElementById('wallPanelStats');
        const switcherSelect = document.getElementById('collectionSwitcherSelect');
        const backBtn = document.getElementById('backToWallBtn');
        const searchInput = document.getElementById('collectionSearchInput');
        const wallCheckbox = document.getElementById('wallOnlyUnownedCheckbox');
        const detailCheckbox = document.getElementById('onlyUnownedCheckbox');
        const wallSwitchLabel = document.getElementById('wallOnlyUnownedLabel');
        const detailSwitchLabel = document.getElementById('onlyUnownedToggleLabel');
        const seriesNavList = document.getElementById('seriesNavList');
        const panelTitle = document.getElementById('panelTitle');
        const panelStats = document.getElementById('panelStats');

        function syncSwitches() {
            if (wallCheckbox) wallCheckbox.checked = onlyUnowned;
            if (detailCheckbox) detailCheckbox.checked = onlyUnowned;
            if (wallSwitchLabel) wallSwitchLabel.classList.toggle('active', onlyUnowned);
            if (detailSwitchLabel) detailSwitchLabel.classList.toggle('active', onlyUnowned);
        }

        function setOnlyUnowned(nextVal) {
            onlyUnowned = Boolean(nextVal);
            syncSwitches();
            render();
        }

        if (wallCheckbox) wallCheckbox.addEventListener('change', (e) => setOnlyUnowned(e.target.checked));
        if (detailCheckbox) detailCheckbox.addEventListener('change', (e) => setOnlyUnowned(e.target.checked));
        if (searchInput) {
            searchInput.addEventListener('input', (e) => {
                searchKeyword = (e.target.value || '').trim().toLowerCase();
                renderWall();
            });
        }
        if (backBtn) {
            backBtn.addEventListener('click', () => {
                activeCollectionId = null;
                activeSeriesId = null;
                render();
            });
        }
        if (switcherSelect) {
            switcherSelect.addEventListener('change', (e) => {
                const nextId = parseInt(e.target.value, 10);
                if (!Number.isNaN(nextId)) {
                    enterCollection(nextId);
                }
            });
        }

        function getCollectionSeries(colId) {
            return allSeries.filter((s) => s.collection_id === colId);
        }

        function buildCollectionCardsData() {
            const totalOwnedGlobal = { owned: 0, total: 0 };
            const cards = [];

            collections.forEach((col) => {
                const colSeries = getCollectionSeries(col.id);
                if (colSeries.length === 0) return;

                let owned = 0;
                let total = 0;
                let hasPromo = Boolean(col.has_active_promo);

                colSeries.forEach((s) => {
                    const items = options.getSeriesItems(s) || [];
                    items.forEach((item) => {
                        total += 1;
                        totalOwnedGlobal.total += 1;
                        if (options.isItemOwned(item)) {
                            owned += 1;
                            totalOwnedGlobal.owned += 1;
                        }
                        if (item.is_on_sale) hasPromo = true;
                    });
                });

                if (total === 0) return;
                const remaining = total - owned;
                if (onlyUnowned && remaining === 0) return;

                cards.push({
                    collection: col,
                    seriesCount: colSeries.length,
                    owned: owned,
                    total: total,
                    remaining: remaining,
                    hasPromo: hasPromo,
                });
            });

            return { cards, totalOwnedGlobal };
        }

        function enterCollection(collectionId) {
            activeCollectionId = collectionId;
            const colSeries = getCollectionSeries(collectionId);
            activeSeriesId = colSeries.length > 0 ? colSeries[0].id : null;
            render();
        }

        function renderWall() {
            if (!wallGrid) return;
            const { cards, totalOwnedGlobal } = buildCollectionCardsData();
            if (wallStatsEl) {
                wallStatsEl.textContent = `已收集 ${totalOwnedGlobal.owned} 款 / 全馆共 ${totalOwnedGlobal.total} 款`;
            }

            const visibleCards = !searchKeyword
                ? cards
                : cards.filter((c) => {
                    const colName = (c.collection.name || '').toLowerCase();
                    const colDesc = (c.collection.description || '').toLowerCase();
                    return colName.includes(searchKeyword) || colDesc.includes(searchKeyword);
                });

            wallGrid.innerHTML = '';
            if (visibleCards.length === 0) {
                wallGrid.innerHTML = `
                    <div style="grid-column: 1/-1; text-align: center; padding: 50px 20px; color: var(--text-muted); font-weight: 700;">
                        ${onlyUnowned ? '太棒啦！当前馆内主题已全部集齐咯 🎉' : '未找到匹配的主题合集'}
                    </div>
                `;
                return;
            }

            visibleCards.forEach((c) => {
                const pct = c.total > 0 ? Math.round((c.owned / c.total) * 100) : 0;
                const el = document.createElement('div');
                el.className = 'mall-collection-card';
                el.innerHTML = `
                    <div class="mall-collection-cover-box">
                        <img class="mall-collection-cover-img" src="${c.collection.cover_image_url || '/static/images/default_collections/col_8001_dino_park.webp'}" alt="${c.collection.name}" loading="lazy" onerror="this.src='/static/images/default_canvases/canvas_fallback_4_3.jpg'" />
                        ${c.hasPromo ? '<span class="mall-collection-promo-badge">🔥 特惠</span>' : ''}
                        <span class="mall-collection-series-badge">${c.seriesCount} 个系列</span>
                    </div>
                    <div class="mall-collection-body">
                        <h3 class="mall-collection-title">${c.collection.name}</h3>
                        <p class="mall-collection-desc">${c.collection.description || '点击探索该主题合集'}</p>
                        <div class="mall-collection-progress-row">
                            <span>收集进度</span>
                            <span>${c.owned} / ${c.total} (${pct}%)</span>
                        </div>
                        <div class="mall-collection-progress-bar">
                            <div class="mall-collection-progress-fill" style="width: ${pct}%;"></div>
                        </div>
                    </div>
                `;
                el.addEventListener('click', () => enterCollection(c.collection.id));
                wallGrid.appendChild(el);
            });
        }

        function renderDetail() {
            const { cards, totalOwnedGlobal } = buildCollectionCardsData();
            if (switcherSelect) {
                switcherSelect.innerHTML = '';
                const switcherList = cards.length > 0 ? cards.map((x) => x.collection) : collections;
                switcherList.forEach((col) => {
                    const opt = document.createElement('option');
                    opt.value = String(col.id);
                    opt.textContent = `${col.name}${col.has_active_promo ? ' 🔥' : ''}`;
                    if (col.id === activeCollectionId) opt.selected = true;
                    switcherSelect.appendChild(opt);
                });
            }

            const colSeries = getCollectionSeries(activeCollectionId);
            if (detailLayout) {
                detailLayout.classList.toggle('single-series-mode', colSeries.length <= 1);
            }

            if (colSeries.length > 0 && !colSeries.some((s) => s.id === activeSeriesId)) {
                activeSeriesId = colSeries[0].id;
            } else if (colSeries.length === 0) {
                activeSeriesId = null;
            }

            if (seriesNavList) {
                seriesNavList.innerHTML = '';
                colSeries.forEach((series) => {
                    const items = options.getSeriesItems(series) || [];
                    const ownedCount = items.filter((it) => options.isItemOwned(it)).length;
                    const navItem = document.createElement('div');
                    navItem.className = `series-nav-item ${activeSeriesId === series.id ? 'active' : ''}`;
                    navItem.innerHTML = `
                        <span>${options.seriesIcon || '📦'} ${series.name}</span>
                        <span class="series-badge">(${ownedCount}/${items.length})</span>
                    `;
                    navItem.addEventListener('click', () => {
                        activeSeriesId = series.id;
                        renderDetail();
                    });
                    seriesNavList.appendChild(navItem);
                });
            }

            const currentSeries = colSeries.find((s) => s.id === activeSeriesId) || colSeries[0] || null;
            const currentCol = collections.find((c) => c.id === activeCollectionId);
            if (panelTitle) {
                const titleName = currentSeries ? currentSeries.name : (currentCol ? currentCol.name : options.defaultTitle);
                panelTitle.innerHTML = `<span>${options.seriesIcon || '🎨'}</span> ${titleName}`;
            }
            if (panelStats) {
                panelStats.textContent = `已收集 ${totalOwnedGlobal.owned} 款 / 全馆共 ${totalOwnedGlobal.total} 款`;
            }

            options.renderItemsPanel(currentSeries, onlyUnowned);
        }

        function render() {
            const isDetail = activeCollectionId !== null;
            if (wallView) wallView.style.display = isDetail ? 'none' : 'block';
            if (detailView) detailView.style.display = isDetail ? 'block' : 'none';
            if (isDetail) {
                renderDetail();
            } else {
                renderWall();
            }
        }

        function setData(nextCollections, nextSeries) {
            collections = nextCollections || [];
            allSeries = nextSeries || [];
            if (activeCollectionId !== null && !collections.some((c) => c.id === activeCollectionId)) {
                activeCollectionId = null;
            }
            render();
        }

        return { setData, render, enterCollection };
    }

    global.DinoCollectionMall = {
        createController,
        showToast: webShowToast,
        showConfirm: showMallConfirm,
        loadPromoBanner,
    };
})(window);

