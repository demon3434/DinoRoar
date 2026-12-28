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
        // 字段名映射：贴纸商城与画布商城使用不同的聚合计数字段
        const keys = options.countKeys || {
            series: 'sticker_series_count',
            total: 'sticker_count',
            owned: 'owned_sticker_count',
        };
        let collections = [];
        // 按合集缓存已下钻加载的系列数据（页内缓存）
        const seriesByCol = new Map();
        let requestSeq = 0;
        let detailLoading = false;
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
                requestSeq += 1;
                detailLoading = false;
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
            return seriesByCol.get(colId) || [];
        }

        function buildCollectionCardsData() {
            const totalOwnedGlobal = { owned: 0, total: 0 };
            const cards = [];

            collections.forEach((col) => {
                // 封面墙直接使用后端聚合计数，无需加载全量系列数据
                const total = col[keys.total] || 0;
                const owned = Math.min(col[keys.owned] || 0, total);
                const hasPromo = Boolean(col.has_active_promo);
                totalOwnedGlobal.total += total;
                totalOwnedGlobal.owned += owned;

                if (total === 0) return;
                const remaining = total - owned;
                if (onlyUnowned && remaining === 0) return;

                cards.push({
                    collection: col,
                    seriesCount: col[keys.series] || 0,
                    owned: owned,
                    total: total,
                    remaining: remaining,
                    hasPromo: hasPromo,
                });
            });

            return { cards, totalOwnedGlobal };
        }

        // 下钻：按合集懒加载系列，requestSeq 守卫避免快速切换时旧响应覆盖当前
        async function enterCollection(collectionId, force) {
            activeCollectionId = collectionId;
            activeSeriesId = null;
            const seq = ++requestSeq;
            if (!force && seriesByCol.has(collectionId)) {
                detailLoading = false;
                const cached = seriesByCol.get(collectionId);
                activeSeriesId = cached.length > 0 ? cached[0].id : null;
                render();
                return;
            }
            detailLoading = true;
            render();
            try {
                const series = (await options.loadCollectionSeries(collectionId)) || [];
                if (seq !== requestSeq) return;
                seriesByCol.set(collectionId, series);
                activeSeriesId = series.length > 0 ? series[0].id : null;
            } catch (e) {
                if (seq !== requestSeq) return;
                console.error('加载合集系列失败:', e);
                webShowToast('加载合集内容失败，请稍后重试', 'error');
                // 失败时不写入空缓存，允许用户再次点击重试
            }
            detailLoading = false;
            render();
        }

        // 重新拉取当前合集系列（兑换后刷新价格/状态），保留当前选中的系列
        async function reloadActiveCollection() {
            const colId = activeCollectionId;
            if (colId === null) return;
            const keepSeries = activeSeriesId;
            const seq = ++requestSeq;
            try {
                const series = (await options.loadCollectionSeries(colId, true)) || [];
                if (seq !== requestSeq || colId !== activeCollectionId) return;
                seriesByCol.set(colId, series);
                activeSeriesId = series.some((s) => s.id === keepSeries) ? keepSeries : (series[0] ? series[0].id : null);
                render();
            } catch (e) {
                console.error('刷新合集系列失败:', e);
            }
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
                        <img class="mall-collection-cover-img" src="${c.collection.cover_image_url || '/static/images/default_collections/col_8001_dino_park.webp'}" alt="${c.collection.name}" loading="lazy" decoding="async" onerror="this.src='/static/images/default_canvases/canvas_fallback_4_3.jpg'" />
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
            if (panelStats) {
                panelStats.textContent = `已收集 ${totalOwnedGlobal.owned} 款 / 全馆共 ${totalOwnedGlobal.total} 款`;
            }
            if (detailLoading) {
                // 下钻加载中的局部加载态（不使用原生弹窗）
                if (seriesNavList) seriesNavList.innerHTML = '<div class="series-nav-item">⏳ 加载中…</div>';
                if (panelTitle) panelTitle.textContent = currentCol ? currentCol.name : options.defaultTitle;
                if (options.showItemsLoading) options.showItemsLoading();
                return;
            }
            if (panelTitle) {
                const titleName = currentSeries ? currentSeries.name : (currentCol ? currentCol.name : options.defaultTitle);
                panelTitle.innerHTML = `<span>${options.seriesIcon || '🎨'}</span> ${titleName}`;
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

        // 设置封面墙数据（仅合集聚合信息）
        function setCollections(nextCollections) {
            collections = nextCollections || [];
            if (activeCollectionId !== null && !collections.some((c) => c.id === activeCollectionId)) {
                activeCollectionId = null;
                requestSeq += 1;
            }
            render();
        }

        // 直接写入某合集的系列数据（供外部预置缓存）
        function setSeriesForCollection(colId, series) {
            seriesByCol.set(colId, series || []);
            if (colId === activeCollectionId) {
                detailLoading = false;
                render();
            }
        }

        // 兑换成功后本地更新合集已拥有计数并刷新当前视图
        function bumpOwned(colId, delta) {
            const col = collections.find((c) => c.id === colId);
            if (col) {
                col[keys.owned] = Math.max(0, Math.min((col[keys.owned] || 0) + (delta || 1), col[keys.total] || 0));
            }
            render();
        }

        function getActiveCollectionId() {
            return activeCollectionId;
        }

        return {
            setCollections,
            setSeriesForCollection,
            bumpOwned,
            reloadActiveCollection,
            getActiveCollectionId,
            render,
            enterCollection,
        };
    }

    global.DinoCollectionMall = {
        createController,
        showToast: webShowToast,
        showConfirm: showMallConfirm,
        loadPromoBanner,
    };
})(window);

