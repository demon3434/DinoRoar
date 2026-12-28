document.addEventListener('DOMContentLoaded', () => {
    const token = localStorage.getItem('token') || localStorage.getItem('dinoroar_token');
    if (!token) {
        window.location.replace('/login');
        return;
    }

    const stickersGrid = document.getElementById('stickersGrid');
    const Mall = window.DinoCollectionMall;
    let currentEnergy = 0;
    const inventoryMap = new Map();

    const controller = Mall.createController({
        defaultTitle: '贴纸商城',
        seriesIcon: '📦',
        getSeriesItems: (series) => series.stickers || [],
        isItemOwned: (st) => (inventoryMap.get(st.id) || 0) > 0,
        renderItemsPanel: (currentSeries, onlyUnowned) => renderSelectedPanel(currentSeries, onlyUnowned),
        loadCollectionSeries: (id, force) => loadCollectionSeries(id, force),
        showItemsLoading: () => {
            if (stickersGrid) stickersGrid.innerHTML = '<div style="grid-column: 1/-1; text-align: center; color: var(--text-muted); padding: 50px 20px;">⏳ 加载中…</div>';
        },
        countKeys: { series: 'sticker_series_count', total: 'sticker_count', owned: 'owned_sticker_count' },
    });

    const authHeaders = { Authorization: 'Bearer ' + token };
    const seriesCache = new Map();

    // 解析库存接口并同步蛋能量与持有映射
    function applyInventory(assetData) {
        currentEnergy = assetData.egg_energy || 0;
        const navEnergyEl = document.getElementById('navEggEnergy');
        if (navEnergyEl) navEnergyEl.textContent = currentEnergy;

        inventoryMap.clear();
        const rawInventory = assetData.sticker_inventory || '';
        if (rawInventory.trim().length > 0) {
            rawInventory.split(',').forEach((p) => {
                const kv = p.split(':');
                if (kv.length === 2) {
                    inventoryMap.set(parseInt(kv[0].trim(), 10), parseInt(kv[1].trim(), 10) || 0);
                }
            });
        }
    }

    // 首屏仅请求库存与合集聚合信息，不再等待全量 /config
    async function loadPageData() {
        try {
            const [invRes, colRes] = await Promise.all([
                fetch('/api/stickers/inventory', { headers: authHeaders }),
                fetch('/api/collections?asset_type=STICKER', { headers: authHeaders }),
            ]);
            if (!invRes.ok) throw new Error('获取资产数据失败');
            applyInventory(await invRes.json());
            const rawCollections = colRes.ok ? await colRes.json() : [];
            controller.setCollections(rawCollections);
            Mall.loadPromoBanner();
        } catch (e) {
            console.error('加载贴纸数据失败:', e);
            if (stickersGrid) {
                stickersGrid.innerHTML = `
                    <div style="grid-column: 1/-1; padding: 40px; text-align: center; color: #f87171; font-weight: bold; background: rgba(239, 68, 68, 0.05); border: 1px dashed rgba(239, 68, 68, 0.2); border-radius: 12px;">
                        ⚠️ 获取贴纸数据失败：${e.message}。请稍后刷新重试。
                    </div>
                `;
            }
        }
    }

    // 下钻时按合集懒加载系列（force=true 时跳过页内缓存）
    async function loadCollectionSeries(collectionId, force) {
        if (!force && seriesCache.has(collectionId)) return seriesCache.get(collectionId);
        const res = await fetch('/api/stickers/config?collection_id=' + encodeURIComponent(collectionId), {
            headers: authHeaders,
        });
        if (!res.ok) throw new Error('获取配置清单失败');
        const rawSeries = await res.json();
        const validSeries = (rawSeries || [])
            .filter((s) => s && s.is_active !== false && !s.is_deleted && s.collection_is_active !== false)
            .map((s) => ({
                ...s,
                stickers: (s.stickers || []).filter((st) => st && st.is_active !== false && !st.is_deleted),
            }))
            .filter((s) => s.stickers.length > 0);
        seriesCache.set(collectionId, validSeries);
        return validSeries;
    }

    // 兑换成功后直接复用接口返回的最新库存更新状态，零多余网络请求
    function afterExchange(exchangeData, prevCount, collectionId) {
        if (exchangeData) applyInventory(exchangeData);
        if (prevCount === 0 && collectionId != null) {
            controller.bumpOwned(collectionId, 1);
        } else {
            controller.render();
        }
    }
    function renderSelectedPanel(currentSeries, onlyUnowned) {
        if (!stickersGrid) return;
        stickersGrid.innerHTML = '';
        if (!currentSeries) return;

        let stickersToRender = (currentSeries.stickers || []).filter((s) => s.is_active && !s.is_deleted);
        if (onlyUnowned) {
            stickersToRender = stickersToRender.filter((s) => (inventoryMap.get(s.id) || 0) === 0);
        }

        if (stickersToRender.length === 0) {
            stickersGrid.innerHTML = `
                <div style="grid-column: 1/-1; text-align: center; color: var(--text-muted); padding: 50px 20px;">
                    ${onlyUnowned ? '太棒啦！该系列下的贴纸已全部拥有咯 🎨' : '该系列暂时还没有贴纸哦'}
                </div>
            `;
            return;
        }

        stickersToRender.forEach((sticker) => {
            renderSingleStickerCard(sticker, inventoryMap.get(sticker.id) || 0, stickersGrid, currentSeries.collection_id);
        });
    }

    function renderSingleStickerCard(sticker, count, container, collectionId) {
        const itemCard = document.createElement('div');
        itemCard.className = 'sticker-item';
        const badgeHtml = count > 0 ? `<div class="count-badge">${count}</div>` : '';

        const isOnSale =
            sticker.is_on_sale && sticker.original_price && sticker.original_price > sticker.exchange_price;
        let priceHtml = `🥚 ${sticker.exchange_price}`;
        if (isOnSale) {
            priceHtml = `🥚 <strong style="color: #8b5cf6; font-size: 0.95rem;">${sticker.exchange_price}</strong> <del style="text-decoration: line-through; opacity: 0.5; margin-left: 3px; font-size: 0.75rem;">${sticker.original_price}</del> <span style="background: rgba(239, 68, 68, 0.15); color: #ef4444; font-size: 0.68rem; padding: 1px 4px; border-radius: 4px; font-weight: 800; margin-left: 3px;">特惠</span>`;
        }

        const canAfford = currentEnergy >= sticker.exchange_price;
        let imgPath = sticker.image_url;
        if (imgPath && !imgPath.startsWith('/static/')) {
            imgPath = '/static/images/dinosaurs/' + imgPath;
        }

        itemCard.innerHTML = `
            ${badgeHtml}
            <img class="sticker-img" src="${imgPath}" alt="${sticker.name}" loading="lazy" onerror="this.src='/static/images/ic_launcher.png'" />
            <div class="sticker-name">${sticker.name}</div>
            <div class="sticker-desc">${sticker.description || '精美手账装饰贴纸'}</div>
            <div class="sticker-action-area">
                <div class="sticker-price">${priceHtml}</div>
                <button class="sticker-exchange-btn" ${canAfford ? '' : 'disabled'}>
                    ${canAfford ? '兑换' : '能量不足'}
                </button>
            </div>
        `;

        const exchangeBtn = itemCard.querySelector('.sticker-exchange-btn');
        if (exchangeBtn && canAfford) {
            exchangeBtn.addEventListener('click', async (e) => {
                e.stopPropagation();
                let promptMsg = `确认使用 🥚${sticker.exchange_price} 蛋能量兑换贴纸《${sticker.name}》吗？\n兑换后将放入您的贴纸箱！`;
                if (isOnSale && sticker.original_price > sticker.exchange_price) {
                    const saved = sticker.original_price - sticker.exchange_price;
                    promptMsg = `✨ 节日特惠兑换贴纸《${sticker.name}》\n原价：${sticker.original_price} 蛋能量\n特惠实付：${sticker.exchange_price} 蛋能量\n🎉 本次兑换为您立省 ${saved} 蛋能量！\n\n确认立即兑换吗？`;
                }

                const confirmed = await Mall.showConfirm('🎯 确认兑换贴纸', promptMsg, '✨ 立即兑换');
                if (!confirmed) return;

                try {
                    const res = await fetch('/api/stickers/exchange', {
                        method: 'POST',
                        headers: {
                            'Content-Type': 'application/json',
                            Authorization: 'Bearer ' + token,
                        },
                        body: JSON.stringify({ sticker_id: sticker.id }),
                    });
                    if (!res.ok) {
                        const err = await res.json();
                        throw new Error(err.detail || '兑换交易失败');
                    }
                    const exchangeData = await res.json();
                    Mall.showToast(`🎉 兑换成功！《${sticker.name}》已放入手账贴纸箱！`, 'success');
                    afterExchange(exchangeData, count, collectionId);
                } catch (err) {
                    Mall.showToast('兑换失败：' + err.message, 'error');
                }
            });
        }

        container.appendChild(itemCard);
    }

    loadPageData();
});
