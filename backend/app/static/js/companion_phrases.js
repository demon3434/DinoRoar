/**
 * 孩子端 Web「好词好句本」控制器：
 * 支持四维深度联动筛选、儿童近义词检索与安全高亮、收藏标星、自定义确认弹窗软移除、
 * 卡片/按原日记归组双视图、点分类胶囊快捷反选及顶栏 🎁 灵感盲盒联动。
 */
(function () {
    const DC = window.DinoCompanion;
    const PR = window.DinoPhrasesRender;
    const listMount = document.getElementById('phrasesListMount');
    const pageMount = document.getElementById('phrasesPaginationMount');
    const searchInput = document.getElementById('phraseSearchInput');
    const searchClearBtn = document.getElementById('phraseSearchClearBtn');
    const searchBtn = document.getElementById('phraseSearchBtn');
    const subtitleEl = document.getElementById('phrasesSubtitle');
    const statsRow = document.getElementById('phrasesStatsRow');
    const sourceChipsEl = document.getElementById('phraseSourceChips');
    const categoryChipsEl = document.getElementById('phraseCategoryChips');
    const advToggleBtn = document.getElementById('phraseAdvToggleBtn');
    const advDot = document.getElementById('phraseAdvDot');
    const advPanel = document.getElementById('phraseAdvPanel');
    const kindChipsEl = document.getElementById('phraseKindChips');
    const themeGroupEl = document.getElementById('phraseThemeGroup');
    const themeChipsEl = document.getElementById('phraseThemeChips');
    const emotionGroupEl = document.getElementById('phraseEmotionGroup');
    const emotionChipsEl = document.getElementById('phraseEmotionChips');
    const sortSelect = document.getElementById('phraseSortSelect');
    const activeTagsRow = document.getElementById('phraseActiveTagsRow');
    const resultSummary = document.getElementById('phrasesResultSummary');
    const luckyBtn = document.getElementById('phraseLuckyBtn');
    if (!DC || !PR || !listMount) return;

    const CAT_ICONS = PR.CAT_ICONS;

    const PAGE_SIZE = 24;
    const state = {
        page: 1,
        query: '',
        sourceType: '',
        canonicalCategory: '',
        phraseKind: '',
        theme: '',
        emotionArc: '',
        sort: 'diary_date_desc',
        viewMode: 'card',
        advOpen: false
    };

    let companionName = '小恐龙';
    let companionEnabled = false;
    let latestFacets = null;
    let cachedSyncItems = null;
    let debounceTimer = null;

    function updateCompanionLabel(name) {
        companionName = name || '小恐龙';
        if (subtitleEl) {
            subtitleEl.textContent = '收藏你自己写出的亮眼句子，也收下' + companionName + '送你的表达小灵感。';
        }
    }

    function hasActiveAdvFilter() {
        return !!(state.phraseKind || state.theme || state.emotionArc || state.sort !== 'diary_date_desc');
    }

    function renderStats(facets) {
        if (!statsRow || !facets) return;
        statsRow.innerHTML = [
            '<span class="phrase-stat-pill">共 ' + facets.total_all + ' 条</span>',
            '<span class="phrase-stat-pill">⭐ 收藏 ' + facets.favorite_count + '</span>',
            '<span class="phrase-stat-pill">✍️ 我的原句 ' + facets.original_count + '</span>',
            '<span class="phrase-stat-pill">💡 ' + DC.escapeHtml(companionName) + '示范 ' + facets.suggested_count + '</span>'
        ].join('');
    }

    function renderChipList(container, items, activeKey, opts) {
        if (!container) return;
        const options = opts || {};
        const parts = [];
        if (options.allLabel) {
            parts.push(
                '<button type="button" class="companion-chip' + (!activeKey ? ' active-green' : '') +
                '" data-val="">' + DC.escapeHtml(options.allLabel) + '</button>'
            );
        }
        items.forEach((it) => {
            const isSel = it.key === activeKey;
            const disabled = !isSel && it.matched_count === 0;
            const cls = ['companion-chip'];
            if (isSel) cls.push(options.activeClass || 'active-green');
            if (disabled) cls.push('is-disabled');
            const label = options.formatLabel ? options.formatLabel(it.key) : it.key;
            const countNum = options.showMatched ? it.matched_count : it.count;
            parts.push(
                '<button type="button" class="' + cls.join(' ') + '" data-val="' + DC.escapeHtml(it.key) +
                '"' + (disabled ? ' disabled' : '') + '>' + DC.escapeHtml(label) +
                '<span class="phrase-chip-count">' + countNum + '</span></button>'
            );
        });
        container.innerHTML = parts.join('');
        container.querySelectorAll('button[data-val]').forEach((btn) => {
            btn.addEventListener('click', () => {
                if (btn.disabled) return;
                options.onSelect(btn.getAttribute('data-val') || '');
            });
        });
    }

    function renderFacets(facets) {
        latestFacets = facets;
        if (!facets) return;
        renderStats(facets);

        const sourceDefs = [
            { key: '', label: '全部', count: facets.total_all, cls: 'active-green' },
            { key: 'favorite', label: '⭐ 我的收藏', count: facets.favorite_count, cls: 'active-amber' },
            { key: 'child_original', label: '✍️ 我的原句', count: facets.original_count, cls: 'active-green' },
            { key: 'companion_suggested', label: '💡 ' + companionName + '示范', count: facets.suggested_count, cls: 'active' }
        ];
        if (sourceChipsEl) {
            sourceChipsEl.innerHTML = sourceDefs.map((d) => (
                '<button type="button" class="companion-chip' + (state.sourceType === d.key ? ' ' + d.cls : '') +
                '" data-source="' + d.key + '">' + DC.escapeHtml(d.label) +
                '<span class="phrase-chip-count">' + d.count + '</span></button>'
            )).join('');
            sourceChipsEl.querySelectorAll('[data-source]').forEach((btn) => {
                btn.addEventListener('click', () => {
                    state.sourceType = btn.getAttribute('data-source') || '';
                    state.page = 1;
                    loadPhrases();
                });
            });
        }

        const hasAnyFilter = !!(state.query || state.sourceType || state.phraseKind || state.theme || state.emotionArc);
        renderChipList(categoryChipsEl, facets.categories || [], state.canonicalCategory, {
            allLabel: '全部写法',
            showMatched: hasAnyFilter,
            formatLabel: (k) => (CAT_ICONS[k] || '📝') + ' ' + k,
            onSelect: (val) => { state.canonicalCategory = val; state.page = 1; loadPhrases(); }
        });

        renderChipList(kindChipsEl, facets.phrase_kinds || [], state.phraseKind, {
            allLabel: '全部',
            showMatched: true,
            formatLabel: (k) => (k === 'word' ? '💎 短词好词' : '📜 精彩整句'),
            onSelect: (val) => { state.phraseKind = val; state.page = 1; loadPhrases(); }
        });

        const themes = facets.themes || [];
        if (themeGroupEl) themeGroupEl.style.display = themes.length ? 'flex' : 'none';
        renderChipList(themeChipsEl, themes, state.theme, {
            allLabel: '全部',
            showMatched: true,
            onSelect: (val) => { state.theme = val; state.page = 1; loadPhrases(); }
        });

        const emotions = facets.emotion_arcs || [];
        if (emotionGroupEl) emotionGroupEl.style.display = emotions.length ? 'flex' : 'none';
        renderChipList(emotionChipsEl, emotions, state.emotionArc, {
            allLabel: '全部',
            showMatched: true,
            onSelect: (val) => { state.emotionArc = val; state.page = 1; loadPhrases(); }
        });

        if (advDot) advDot.style.display = hasActiveAdvFilter() ? 'inline-block' : 'none';
        renderActiveTags();
    }

    function renderActiveTags() {
        if (!activeTagsRow) return;
        const tags = [];
        if (state.phraseKind) tags.push({ key: 'phraseKind', label: state.phraseKind === 'word' ? '短词好词' : '精彩整句' });
        if (state.theme) tags.push({ key: 'theme', label: '题材：' + state.theme });
        if (state.emotionArc) tags.push({ key: 'emotionArc', label: '情绪：' + state.emotionArc });
        if (state.canonicalCategory) tags.push({ key: 'canonicalCategory', label: state.canonicalCategory });
        if (state.query) tags.push({ key: 'query', label: '词：' + state.query });
        if (!tags.length && !state.sourceType && state.sort === 'diary_date_desc') {
            activeTagsRow.style.display = 'none';
            return;
        }
        activeTagsRow.style.display = 'flex';
        activeTagsRow.innerHTML = '<span class="phrase-filter-label">已选</span>' + tags.map((t) => (
            '<button type="button" class="phrase-active-chip" data-clear="' + t.key + '">' +
            DC.escapeHtml(t.label) + ' ✕</button>'
        )).join('') + '<button type="button" class="phrase-clear-all-link" id="phraseResetAllBtn">清空全部</button>';

        activeTagsRow.querySelectorAll('[data-clear]').forEach((btn) => {
            btn.addEventListener('click', () => {
                const k = btn.getAttribute('data-clear');
                state[k] = '';
                if (k === 'query' && searchInput) {
                    searchInput.value = '';
                    if (searchClearBtn) searchClearBtn.style.display = 'none';
                }
                state.page = 1;
                loadPhrases();
            });
        });
        const resetBtn = document.getElementById('phraseResetAllBtn');
        if (resetBtn) {
            resetBtn.addEventListener('click', () => {
                state.query = '';
                state.sourceType = '';
                state.canonicalCategory = '';
                state.phraseKind = '';
                state.theme = '';
                state.emotionArc = '';
                state.sort = 'diary_date_desc';
                state.page = 1;
                if (searchInput) searchInput.value = '';
                if (searchClearBtn) searchClearBtn.style.display = 'none';
                if (sortSelect) sortSelect.value = state.sort;
                loadPhrases();
            });
        }
    }

    async function toggleFavorite(item, targetFav) {
        try {
            const res = await DC.apiFetch('/api/ai/golden-phrases/' + item.id + '/favorite', {
                method: 'PATCH',
                headers: { 'Content-Type': 'application/json' },
                body: JSON.stringify({ is_favorite: targetFav })
            });
            if (!res.ok) {
                window.showToast && window.showToast('操作失败，请稍后再试', 'error');
                return null;
            }
            const updated = await res.json();
            window.showToast && window.showToast(targetFav ? '⭐ 已加入我的收藏' : '已取消收藏', 'success');
            if (cachedSyncItems) {
                const idx = cachedSyncItems.findIndex((it) => it.id === updated.id);
                if (idx >= 0) cachedSyncItems[idx] = updated;
                window.DinoPhrasesLucky && window.DinoPhrasesLucky.syncItems(cachedSyncItems);
            }
            await loadPhrases();
            return updated;
        } catch (err) {
            window.showToast && window.showToast('网络有点忙，请稍后重试', 'error');
            return null;
        }
    }

    async function removePhrase(id) {
        const confirmed = window.showCustomConfirm
            ? await window.showCustomConfirm('🗑️ 移出好词好句本', '确定将这条好词好句从本子里移出吗？\n移出后不会影响原日记正文哦。', '确认移出')
            : false;
        if (!confirmed) return;
        try {
            const res = await DC.apiFetch('/api/ai/golden-phrases/' + id, { method: 'DELETE' });
            if (!res.ok) {
                window.showToast && window.showToast('移出失败，请稍后重试', 'error');
                return;
            }
            window.showToast && window.showToast('已从好词好句本移出', 'success');
            if (cachedSyncItems) {
                cachedSyncItems = cachedSyncItems.filter((it) => it.id !== id);
                window.DinoPhrasesLucky && window.DinoPhrasesLucky.syncItems(cachedSyncItems);
            }
            await loadPhrases();
        } catch (err) {
            window.showToast && window.showToast('网络有点忙，请稍后重试', 'error');
        }
    }

    function bindItemEvents(items) {
        const byId = new Map(items.map((it) => [it.id, it]));
        listMount.querySelectorAll('.companion-phrase-card.is-clickable').forEach((card) => {
            card.addEventListener('click', () => {
                const uuid = card.getAttribute('data-uuid');
                if (uuid) window.location.href = '/diary/detail?uuid=' + encodeURIComponent(uuid);
            });
        });
        listMount.querySelectorAll('.js-stop-prop').forEach((el) => {
            el.addEventListener('click', (e) => e.stopPropagation());
        });
        listMount.querySelectorAll('.js-copy-phrase').forEach((btn) => {
            btn.addEventListener('click', (e) => {
                e.stopPropagation();
                DC.copyText(btn.getAttribute('data-phrase') || '', '已复制好词好句');
            });
        });
        listMount.querySelectorAll('.js-cat-filter').forEach((btn) => {
            btn.addEventListener('click', (e) => {
                e.stopPropagation();
                const cat = btn.getAttribute('data-cat') || '';
                state.canonicalCategory = (state.canonicalCategory === cat) ? '' : cat;
                state.page = 1;
                loadPhrases();
            });
        });
        listMount.querySelectorAll('.js-fav-phrase').forEach((btn) => {
            btn.addEventListener('click', (e) => {
                e.stopPropagation();
                const id = Number(btn.getAttribute('data-id'));
                const target = btn.getAttribute('data-fav') !== '1';
                const item = byId.get(id);
                if (item) toggleFavorite(item, target);
            });
        });
        listMount.querySelectorAll('.js-del-phrase').forEach((btn) => {
            btn.addEventListener('click', (e) => {
                e.stopPropagation();
                removePhrase(Number(btn.getAttribute('data-id')));
            });
        });
    }

    function renderItems(items, total) {
        if (resultSummary) {
            const sortText = state.sort === 'favorite_first' ? '收藏优先' : state.sort === 'diary_date_asc' ? '最早记录' : '日记时间最新';
            resultSummary.textContent = '共找到 ' + total + ' 条 · ' + sortText;
        }
        if (!items.length) {
            const hasCond = !!(state.query || state.sourceType || state.canonicalCategory || state.phraseKind || state.theme || state.emotionArc);
            const msg = (!hasCond && !companionEnabled)
                ? '目前还没有已收录的好词好句哦～'
                : '还没有找到匹配的好词好句，试试放宽筛选或换个近义词吧！';
            listMount.innerHTML = '<div class="companion-card"><div class="companion-empty-state">' + DC.escapeHtml(msg) + '</div></div>';
            if (pageMount) pageMount.innerHTML = '';
            return;
        }
        listMount.innerHTML = state.viewMode === 'grouped'
            ? PR.buildGroupedHtml(items, companionName, state.canonicalCategory)
            : '<div class="companion-phrase-grid">' + items.map((it) => PR.buildCardHtml(it, companionName, state.canonicalCategory)).join('') + '</div>';
        bindItemEvents(items);
        renderPagination(total);
    }

    function renderPagination(total) {
        if (!pageMount) return;
        const totalPages = Math.max(1, Math.ceil(total / PAGE_SIZE));
        if (totalPages <= 1) {
            pageMount.innerHTML = '<span class="companion-meta-text">共 ' + total + ' 条好词好句</span>';
            return;
        }
        pageMount.innerHTML = [
            '<button type="button" class="companion-btn" id="phrasePrevBtn" ' + (state.page <= 1 ? 'disabled' : '') + '>上一页</button>',
            '<span class="companion-meta-text">第 ' + state.page + ' / ' + totalPages + ' 页（共 ' + total + ' 条）</span>',
            '<button type="button" class="companion-btn" id="phraseNextBtn" ' + (state.page >= totalPages ? 'disabled' : '') + '>下一页</button>'
        ].join('');
        const prevBtn = document.getElementById('phrasePrevBtn');
        const nextBtn = document.getElementById('phraseNextBtn');
        if (prevBtn) prevBtn.addEventListener('click', () => { state.page -= 1; loadPhrases(); });
        if (nextBtn) nextBtn.addEventListener('click', () => { state.page += 1; loadPhrases(); });
    }

    async function loadPhrases() {
        const params = new URLSearchParams({
            page: String(state.page),
            limit: String(PAGE_SIZE),
            sort: state.sort
        });
        if (state.query) params.set('query', state.query);
        if (state.sourceType) params.set('source_type', state.sourceType);
        if (state.canonicalCategory) params.set('canonical_category', state.canonicalCategory);
        if (state.phraseKind) params.set('phrase_kind', state.phraseKind);
        if (state.theme) params.set('theme', state.theme);
        if (state.emotionArc) params.set('emotion_arc', state.emotionArc);

        try {
            const res = await DC.apiFetch('/api/ai/golden-phrases?' + params.toString());
            if (!res.ok) {
                listMount.innerHTML = '<div class="companion-card"><div class="companion-empty-state">暂时无法打开好词好句本，请稍后再试。</div></div>';
                return;
            }
            const data = await res.json();
            updateCompanionLabel(data.companion_name);
            renderFacets(data.facets || null);
            renderItems(data.items || [], Number(data.total || 0));
        } catch (err) {
            listMount.innerHTML = '<div class="companion-card"><div class="companion-empty-state">网络有点忙，请稍后再试。</div></div>';
        }
    }

    async function openLuckyModal() {
        if (!window.DinoPhrasesLucky) return;
        try {
            const res = await DC.apiFetch('/api/ai/golden-phrases/sync');
            if (res.ok) {
                const syncData = await res.json();
                cachedSyncItems = syncData.items || [];
                updateCompanionLabel(syncData.companion_name);
            }
        } catch (err) {
            // 降级使用既有缓存
        }
        const defaultPool = (state.sourceType === 'favorite' || state.sourceType === 'child_original')
            ? state.sourceType
            : 'all';
        window.DinoPhrasesLucky.open(defaultPool, cachedSyncItems || [], companionName, {
            onToggleFavorite: toggleFavorite
        });
    }

    function bindEvents() {
        if (searchBtn) {
            searchBtn.addEventListener('click', () => {
                state.query = (searchInput && searchInput.value || '').trim();
                state.page = 1;
                loadPhrases();
            });
        }
        if (searchInput) {
            searchInput.addEventListener('keydown', (e) => {
                if (e.key === 'Enter') {
                    state.query = searchInput.value.trim();
                    state.page = 1;
                    loadPhrases();
                }
            });
            searchInput.addEventListener('input', () => {
                if (searchClearBtn) searchClearBtn.style.display = searchInput.value ? 'inline-flex' : 'none';
                clearTimeout(debounceTimer);
                debounceTimer = setTimeout(() => {
                    state.query = searchInput.value.trim();
                    state.page = 1;
                    loadPhrases();
                }, 280);
            });
        }
        if (searchClearBtn) {
            searchClearBtn.addEventListener('click', () => {
                if (searchInput) searchInput.value = '';
                searchClearBtn.style.display = 'none';
                state.query = '';
                state.page = 1;
                loadPhrases();
            });
        }
        if (advToggleBtn && advPanel) {
            advToggleBtn.addEventListener('click', () => {
                state.advOpen = !state.advOpen;
                advPanel.style.display = state.advOpen ? 'flex' : 'none';
                advToggleBtn.setAttribute('aria-expanded', state.advOpen ? 'true' : 'false');
            });
        }
        if (sortSelect) {
            sortSelect.addEventListener('change', () => {
                state.sort = sortSelect.value || 'diary_date_desc';
                state.page = 1;
                loadPhrases();
            });
        }
        document.querySelectorAll('.phrase-view-btn').forEach((btn) => {
            btn.addEventListener('click', () => {
                state.viewMode = btn.getAttribute('data-view') || 'card';
                document.querySelectorAll('.phrase-view-btn').forEach((b) => {
                    const active = b === btn;
                    b.classList.toggle('active', active);
                    b.setAttribute('aria-selected', active ? 'true' : 'false');
                });
                loadPhrases();
            });
        });
        if (luckyBtn) luckyBtn.addEventListener('click', openLuckyModal);
    }

    async function init() {
        bindEvents();
        const status = await DC.fetchStatus(false);
        companionEnabled = !!(status && status.enabled);
        if (status && status.companion_name) updateCompanionLabel(status.companion_name);
        await loadPhrases();
    }

    init();
})();
