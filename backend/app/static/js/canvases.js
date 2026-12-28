let userInventory = { canvas_inventory: '', egg_energy: 0 };
let mallController = null;
const canvasSeriesCache = new Map();

document.addEventListener('DOMContentLoaded', () => {
    initPage();
    initLightboxEvents();
});

function getOwnedSetIds() {
    return (userInventory.canvas_inventory || '')
        .split(',')
        .map((id) => id.trim())
        .filter((id) => id.length > 0);
}

function updateEggEnergyDisplay(energy) {
    const navEnergyEl = document.getElementById('navEggEnergy');
    if (navEnergyEl) navEnergyEl.textContent = energy;
}

async function loadCanvasCollectionSeries(token, collectionId, force) {
    if (!force && canvasSeriesCache.has(collectionId)) {
        return canvasSeriesCache.get(collectionId);
    }
    const res = await fetch('/api/canvases/config?collection_id=' + encodeURIComponent(collectionId), {
        headers: { Authorization: 'Bearer ' + token },
    });
    if (!res.ok) throw new Error('获取画布配置失败');
    const rawConfig = await res.json();
    const validSeries = (rawConfig || [])
        .filter((s) => s && s.is_active !== false && !s.is_deleted && s.collection_is_active !== false)
        .map((s) => ({
            ...s,
            sets: (s.sets || []).filter(
                (cset) =>
                    cset &&
                    cset.is_active !== false &&
                    !cset.is_deleted &&
                    Array.isArray(cset.instances) &&
                    cset.instances.some((inst) => inst && inst.is_active !== false && !inst.is_deleted)
            ),
        }))
        .filter((s) => s.sets.length > 0);
    canvasSeriesCache.set(collectionId, validSeries);
    return validSeries;
}

async function initPage() {
    const token = localStorage.getItem('token') || localStorage.getItem('dinoroar_token');
    if (!token) {
        window.location.replace('/login');
        return;
    }

    const Mall = window.DinoCollectionMall;
    const grid = document.getElementById('canvasesGrid');
    mallController = Mall.createController({
        defaultTitle: '画布商城',
        seriesIcon: '🦕',
        getSeriesItems: (series) => series.sets || [],
        isItemOwned: (cset) => getOwnedSetIds().includes(String(cset.id)),
        renderItemsPanel: (activeSeries, onlyUnowned) => renderCanvasesGrid(activeSeries, onlyUnowned),
        loadCollectionSeries: (collectionId, force) => loadCanvasCollectionSeries(token, collectionId, force),
        showItemsLoading: () => {
            if (grid) {
                grid.innerHTML = '<div style="grid-column: 1/-1; text-align: center; color: var(--text-muted); padding: 50px 20px;">⏳ 加载中…</div>';
            }
        },
        countKeys: {
            series: 'canvas_series_count',
            total: 'canvas_set_count',
            owned: 'owned_canvas_set_count',
        },
    });

    try {
        Mall.loadPromoBanner();
        // 首屏仅请求合集聚合统计与库存，不再阻塞于全量 /api/canvases/config
        const [colRes, inventoryRes] = await Promise.all([
            fetch('/api/collections?asset_type=CANVAS_SET', {
                headers: { Authorization: 'Bearer ' + token },
            }),
            fetch('/api/canvases/inventory', {
                headers: { Authorization: 'Bearer ' + token },
            }),
        ]);

        const collections = colRes.ok ? await colRes.json() : [];
        if (inventoryRes.ok) userInventory = await inventoryRes.json();

        updateEggEnergyDisplay(userInventory.egg_energy);
        mallController.setCollections(collections);
    } catch (e) {
        console.error('初始化画布商城数据失败', e);
    }
}

function renderCanvasesGrid(activeSeries, onlyUnowned) {
    const grid = document.getElementById('canvasesGrid');
    if (!grid) return;

    grid.innerHTML = '';
    if (!activeSeries || activeSeries.sets.length === 0) {
        grid.innerHTML = `<div style="grid-column: 1/-1; padding: 50px; text-align: center; color: var(--text-muted); font-size: 0.9rem; font-weight: 700;">
            🍃 该系列暂无背景画布上架，敬请期待！
        </div>`;
        return;
    }

    const ownedIds = getOwnedSetIds();
    let setsToRender = activeSeries.sets || [];
    if (onlyUnowned) {
        setsToRender = setsToRender.filter((cset) => !ownedIds.includes(String(cset.id)));
    }

    if (setsToRender.length === 0) {
        grid.innerHTML = `
            <div style="grid-column: 1/-1; text-align: center; color: var(--text-muted); padding: 50px 20px;">
                ${onlyUnowned ? '太棒啦！该系列下的画布已全部拥有咯 🎨' : '该系列暂时还没有画布哦'}
            </div>
        `;
        return;
    }

    setsToRender.forEach((cset) => {
        const card = document.createElement('div');
        card.className = 'canvas-card';
        const instances = cset.instances || [];
        const isOwned = ownedIds.includes(String(cset.id));

        const defaultInstance = instances.find((inst) => inst.aspect_ratio === '16:9') || instances[0];
        const CACHE_VERSION = '20261221';
        const fallbackImgUrl = '/static/images/canvases/canvas_fallback_16_9.jpg';

        const applyCanvasCardPreview = (imgEl, inst) => {
            if (!inst) {
                imgEl.dataset.fullUrl = fallbackImgUrl;
                imgEl.onerror = null;
                imgEl.src = fallbackImgUrl;
                return;
            }
            const fullUrl = `${inst.image_url}?v=${CACHE_VERSION}`;
            imgEl.dataset.fullUrl = fullUrl;
            // 优先加载 540px Retina 缩略图，若旧服务端 404 或失败则一次性回退原图
            imgEl.onerror = () => {
                imgEl.onerror = null;
                imgEl.src = fullUrl;
            };
            imgEl.src = `/api/canvases/instances/${inst.id}/thumb?w=540`;
        };

        const previewBox = document.createElement('div');
        previewBox.className = 'canvas-preview-box';

        const img = document.createElement('img');
        img.className = 'canvas-preview-img';
        img.alt = cset.name;
        img.id = `canvas-img-${cset.id}`;
        img.loading = 'lazy';
        img.style.cursor = 'zoom-in';
        applyCanvasCardPreview(img, defaultInstance);

        const switcher = document.createElement('div');
        switcher.className = 'ratio-switcher';

        img.onclick = () => {
            let activeRatio = '16:9';
            const activeTab = switcher.querySelector('.ratio-btn.active');
            if (activeTab) activeRatio = activeTab.textContent;
            else if (defaultInstance) activeRatio = defaultInstance.aspect_ratio;
            openLightbox(img.dataset.fullUrl || img.src, `${cset.name} - ${activeRatio}`);
        };
        previewBox.appendChild(img);
        card.appendChild(previewBox);

        if (instances.length > 0) {
            instances.forEach((inst, index) => {
                const tab = document.createElement('span');
                const isDef =
                    inst.aspect_ratio === '16:9' ||
                    (index === 0 && !instances.some((i) => i.aspect_ratio === '16:9'));
                tab.className = `ratio-btn ${isDef ? 'active' : ''}`;
                tab.textContent = inst.aspect_ratio;
                tab.onclick = () => {
                    switcher.querySelectorAll('.ratio-btn').forEach((t) => t.classList.remove('active'));
                    tab.classList.add('active');
                    applyCanvasCardPreview(img, inst);
                };
                switcher.appendChild(tab);
            });
        } else {
            const tab = document.createElement('span');
            tab.className = 'ratio-btn active';
            tab.textContent = '16:9';
            switcher.appendChild(tab);
        }
        card.appendChild(switcher);

        const infoDiv = document.createElement('div');
        infoDiv.className = 'canvas-info';

        const name = document.createElement('h4');
        name.className = 'canvas-name';
        name.textContent = cset.name;
        infoDiv.appendChild(name);

        const descText = cset.description || '极其精美的手账背景，给日记排版增添童趣。';
        const desc = document.createElement('p');
        desc.className = 'canvas-desc';
        desc.textContent = descText;
        desc.title = descText;
        infoDiv.appendChild(desc);

        const actionArea = document.createElement('div');
        actionArea.className = 'canvas-action-area';

        const priceSpan = document.createElement('span');
        priceSpan.className = 'canvas-price';
        if (cset.is_on_sale && cset.original_price && cset.original_price > cset.exchange_price) {
            priceSpan.innerHTML = `🥚 <strong style="color: #60a5fa; font-size: 1.05rem;">${cset.exchange_price}</strong> <span style="font-size: 0.75rem; text-decoration: line-through; opacity: 0.5; margin-left: 3px;">${cset.original_price}</span> <span style="background: rgba(239, 68, 68, 0.15); color: #ef4444; font-size: 0.7rem; padding: 1px 5px; border-radius: 4px; font-weight: 800; margin-left: 4px;">特惠</span>`;
        } else {
            priceSpan.innerHTML = `🥚 ${cset.exchange_price}`;
        }
        actionArea.appendChild(priceSpan);

        const btn = document.createElement('button');
        if (isOwned) {
            btn.className = 'canvas-btn owned';
            btn.textContent = '已拥有';
            btn.disabled = true;
        } else if (userInventory.egg_energy >= cset.exchange_price) {
            btn.className = 'canvas-btn exchange';
            btn.textContent = '兑换';
            btn.onclick = () => performExchange(cset.id, cset.name, cset.exchange_price);
        } else {
            btn.className = 'canvas-btn locked';
            btn.textContent = '能量不足';
            btn.disabled = true;
        }
        actionArea.appendChild(btn);
        infoDiv.appendChild(actionArea);

        card.appendChild(infoDiv);
        grid.appendChild(card);
    });
}

async function performExchange(setId, setName, price) {
    let targetSet = null;
    const activeColId = mallController ? mallController.getActiveCollectionId() : null;
    const activeSeriesList = activeColId !== null ? (canvasSeriesCache.get(activeColId) || []) : [];
    activeSeriesList.forEach((s) => {
        if (s.sets) {
            const found = s.sets.find((st) => st.id === setId);
            if (found) targetSet = found;
        }
    });

    let promptMsg = `确认使用 🥚${price} 蛋能量兑换解锁画布套《${setName}》吗？\n解锁后双端将即刻生效！`;
    if (targetSet && targetSet.is_on_sale && targetSet.original_price && targetSet.original_price > price) {
        const saved = targetSet.original_price - price;
        promptMsg = `✨ 节日特惠兑换《${setName}》\n原价：${targetSet.original_price} 蛋能量\n特惠实付：${price} 蛋能量\n🎉 本次兑换为您立省 ${saved} 蛋能量！\n\n确认立即兑换吗？`;
    }

    const Mall = window.DinoCollectionMall;
    const confirmed = await Mall.showConfirm('🎉 确认兑换', promptMsg, '✨ 立即兑换');
    if (!confirmed) return;

    const token = localStorage.getItem('token') || localStorage.getItem('dinoroar_token');
    if (!token) return;

    try {
        const response = await fetch('/api/canvases/exchange', {
            method: 'POST',
            headers: {
                'Content-Type': 'application/json',
                Authorization: 'Bearer ' + token,
            },
            body: JSON.stringify({ canvas_set_id: setId }),
        });

        if (response.ok) {
            userInventory = await response.json();
            updateEggEnergyDisplay(userInventory.egg_energy);
            if (activeColId !== null) {
                mallController.bumpOwned(activeColId, 1);
            } else {
                mallController.render();
            }
            Mall.showToast(`🎉 恭喜！兑换画布《${setName}》成功！`, 'success');
        } else {
            const errData = await response.json();
            Mall.showToast(`兑换失败: ${errData.detail || '服务器错误'}`, 'error');
        }
    } catch (e) {
        console.error('兑换画布请求失败', e);
        Mall.showToast('兑换请求发送失败，请检查网络！', 'error');
    }
}
