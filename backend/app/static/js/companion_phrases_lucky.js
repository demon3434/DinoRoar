/**
 * 孩子端「好词好句本」灵感盲盒（🎁 随手抽一句）大字金句卡控制器。
 * 支持切换抽卡池（全本 / 我的收藏 / 我的原句）、防连续重复洗牌、收藏同步、复制与跳原日记；
 * 严格遵循 mousedown+click 双事件遮罩防误触与全局 Escape LIFO 逐层关闭。
 */
(function () {
    const DC = window.DinoCompanion;
    const modal = document.getElementById('phraseLuckyModal');
    const closeBtn = document.getElementById('phraseLuckyCloseBtn');
    const poolsRow = document.getElementById('phraseLuckyPools');
    const stageEl = document.getElementById('phraseLuckyStage');
    const favBtn = document.getElementById('phraseLuckyFavBtn');
    const copyBtn = document.getElementById('phraseLuckyCopyBtn');
    const diaryLink = document.getElementById('phraseLuckyDiaryLink');
    const nextBtn = document.getElementById('phraseLuckyNextBtn');
    if (!DC || !modal || !stageEl) return;

    const CAT_ICONS = {
        '精炼好词': '💎',
        '画面景物': '🎨',
        '动作神态': '🏃',
        '心理感受': '💭',
        '修辞比喻': '✨',
        '对话金句': '💬',
        '表达润色': '📝'
    };

    let allItems = [];
    let companionName = '小恐龙';
    let currentPool = 'all';
    let deckIds = [];
    let lastDrawnId = null;
    let currentItem = null;
    let onToggleFavCallback = null;
    let mouseDownOnBackdrop = false;

    function getPoolItems(pool) {
        if (pool === 'favorite') return allItems.filter((it) => it.is_favorite);
        if (pool === 'child_original') return allItems.filter((it) => it.source_type === 'child_original');
        return allItems.slice();
    }

    function shuffleArray(arr) {
        const copy = arr.slice();
        for (let i = copy.length - 1; i > 0; i -= 1) {
            const j = Math.floor(Math.random() * (i + 1));
            const tmp = copy[i];
            copy[i] = copy[j];
            copy[j] = tmp;
        }
        return copy;
    }

    function refillDeck() {
        const items = getPoolItems(currentPool);
        if (!items.length) {
            deckIds = [];
            return;
        }
        let ids = shuffleArray(items.map((it) => it.id));
        if (ids.length > 1 && ids[0] === lastDrawnId) {
            const tmp = ids[0];
            ids[0] = ids[1];
            ids[1] = tmp;
        }
        deckIds = ids;
    }

    function renderPoolChips() {
        if (!poolsRow) return;
        const favCnt = allItems.filter((it) => it.is_favorite).length;
        const origCnt = allItems.filter((it) => it.source_type === 'child_original').length;
        const defs = [
            { key: 'all', label: '全本', count: allItems.length },
            { key: 'favorite', label: '⭐ 我的收藏', count: favCnt },
            { key: 'child_original', label: '✍️ 我的原句', count: origCnt }
        ];
        poolsRow.innerHTML = defs.map((d) => (
            '<button type="button" class="companion-chip' + (currentPool === d.key ? ' active-green' : '') +
            '" data-pool="' + d.key + '">' + DC.escapeHtml(d.label) +
            '<span class="phrase-chip-count">' + d.count + '</span></button>'
        )).join('');
        poolsRow.querySelectorAll('[data-pool]').forEach((btn) => {
            btn.addEventListener('click', () => {
                currentPool = btn.getAttribute('data-pool') || 'all';
                deckIds = [];
                renderPoolChips();
                drawNext();
            });
        });
    }

    function renderCurrentCard() {
        if (!currentItem) {
            const msg = currentPool === 'favorite'
                ? '收藏夹里还没有句子哦，点卡片上的星星就能收进来～'
                : currentPool === 'child_original'
                    ? '还没有攒到你的原创亮句，先切到全本翻翻看吧～'
                    : '好词好句本还是空的，写完日记后再来抽盲盒吧！';
            stageEl.innerHTML = '<div class="companion-empty-state">' + DC.escapeHtml(msg) + '</div>';
            if (favBtn) favBtn.disabled = true;
            if (copyBtn) copyBtn.disabled = true;
            if (diaryLink) diaryLink.style.display = 'none';
            if (nextBtn) nextBtn.disabled = true;
            return;
        }
        const isChild = currentItem.source_type === 'child_original';
        const srcBadge = isChild
            ? '<span class="companion-pill companion-pill-green">✍️ 我的原句</span>'
            : '<span class="companion-pill companion-pill-blue">💡 ' + DC.escapeHtml(companionName) + '示范</span>';
        const cat = currentItem.canonical_category || currentItem.category || '表达润色';
        const catIcon = CAT_ICONS[cat] || '📝';
        const title = currentItem.diary_title || '我的日记';
        const dateStr = currentItem.incident_date || (currentItem.created_at || '').slice(0, 10);

        stageEl.innerHTML = [
            '<div class="phrase-card-badges" style="justify-content:center;">',
            srcBadge,
            '  <span class="companion-pill">' + catIcon + ' ' + DC.escapeHtml(cat) + '</span>',
            '</div>',
            '<div class="phrase-lucky-quote">“' + DC.escapeHtml(currentItem.phrase) + '”</div>',
            currentItem.explanation
                ? '<div class="phrase-lucky-explain">💡 ' + DC.escapeHtml(currentItem.explanation) + '</div>'
                : '',
            '<div class="companion-meta-text">📖 出自《' + DC.escapeHtml(title) + '》 · ' + DC.escapeHtml(dateStr) + '</div>'
        ].join('');

        if (favBtn) {
            favBtn.disabled = false;
            favBtn.textContent = currentItem.is_favorite ? '⭐ 已收藏' : '☆ 收藏';
        }
        if (copyBtn) copyBtn.disabled = false;
        if (diaryLink) {
            diaryLink.style.display = 'inline-flex';
            diaryLink.href = '/diary/detail?uuid=' + encodeURIComponent(currentItem.log_uuid);
        }
        if (nextBtn) {
            nextBtn.disabled = getPoolItems(currentPool).length <= 1;
        }
    }

    function drawNext() {
        const poolItems = getPoolItems(currentPool);
        if (!poolItems.length) {
            currentItem = null;
            renderCurrentCard();
            return;
        }
        if (!deckIds.length) refillDeck();
        const poolById = new Map(poolItems.map((it) => [it.id, it]));
        let picked = null;
        while (deckIds.length && !picked) {
            const nextId = deckIds.shift();
            picked = poolById.get(nextId) || null;
        }
        if (!picked) {
            refillDeck();
            picked = poolItems[0];
        }
        currentItem = picked;
        lastDrawnId = picked.id;
        renderCurrentCard();
    }

    function isTopModalBlocking() {
        const confirmModal = document.getElementById('confirmModal');
        if (confirmModal && confirmModal.style.display && confirmModal.style.display !== 'none') return true;
        const notifModal = document.getElementById('companionNotifModal');
        if (notifModal && notifModal.style.display === 'flex') return true;
        return false;
    }

    function close() {
        modal.style.display = 'none';
    }

    function open(defaultPool, items, name, callbacks) {
        allItems = Array.isArray(items) ? items.slice() : [];
        companionName = name || '小恐龙';
        onToggleFavCallback = callbacks && callbacks.onToggleFavorite;
        const wanted = (defaultPool === 'favorite' || defaultPool === 'child_original') ? defaultPool : 'all';
        currentPool = getPoolItems(wanted).length ? wanted : 'all';
        deckIds = [];
        renderPoolChips();
        modal.style.display = 'flex';
        drawNext();
    }

    function syncItems(items) {
        allItems = Array.isArray(items) ? items.slice() : [];
        if (currentItem) {
            currentItem = allItems.find((it) => it.id === currentItem.id) || null;
        }
        if (modal.style.display === 'flex') {
            renderPoolChips();
            if (!currentItem) drawNext();
            else renderCurrentCard();
        }
    }

    function isOpen() {
        return modal.style.display === 'flex';
    }

    // 双事件遮罩守卫：防拖拽选中文本滑出时误关弹窗
    modal.addEventListener('mousedown', (e) => {
        mouseDownOnBackdrop = (e.target === modal);
    });
    modal.addEventListener('click', (e) => {
        if (e.target === modal && mouseDownOnBackdrop) close();
        mouseDownOnBackdrop = false;
    });
    document.addEventListener('keydown', (e) => {
        if (e.key === 'Escape' && isOpen() && !isTopModalBlocking()) {
            close();
        }
    });

    if (closeBtn) closeBtn.addEventListener('click', close);
    if (nextBtn) nextBtn.addEventListener('click', drawNext);
    if (copyBtn) {
        copyBtn.addEventListener('click', () => {
            if (currentItem) DC.copyText(currentItem.phrase, '已复制好词好句');
        });
    }
    if (favBtn) {
        favBtn.addEventListener('click', async () => {
            if (!currentItem || !onToggleFavCallback) return;
            favBtn.disabled = true;
            const updated = await onToggleFavCallback(currentItem, !currentItem.is_favorite);
            if (updated) {
                currentItem = updated;
                const idx = allItems.findIndex((it) => it.id === updated.id);
                if (idx >= 0) allItems[idx] = updated;
                renderPoolChips();
                renderCurrentCard();
            } else {
                favBtn.disabled = false;
            }
        });
    }

    window.DinoPhrasesLucky = { open, close, syncItems, isOpen };
})();

