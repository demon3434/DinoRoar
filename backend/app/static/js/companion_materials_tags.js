/**
 * 孩子端 Web「按标签找」5 维动态标签条与海量标签索引弹层控制器
 * - 主界面仅展示已选条、轻盈搜索触发条与紧凑横滑高频条；
 * - 弹层支持 5 维分类筛选、热门(已选置顶)/字母排序(含计数)与首字母快跳、中文与拼音首字母秒滤及实时交集联动；
 * - 弹层严格使用 mousedown+click 双事件防拖拽误触与 Escape LIFO 逐层关闭。
 */
(function () {
    const GROUP_META = [
        { key: 'emotion_arcs', label: '情绪弧线', short: '情绪' },
        { key: 'themes', label: '题材方向', short: '题材' },
        { key: 'scenes', label: '场景地点', short: '场景' },
        { key: 'characters', label: '人物角色', short: '人物' },
        { key: 'keywords', label: '主题关键词', short: '关键词' }
    ];

    function createTagController(opts) {
        const DC = window.DinoCompanion;
        const paneEl = opts.paneEl;
        const onSelectionChange = opts.onSelectionChange;
        if (!DC || !paneEl) return null;

        let isLoadingFacets = true;
        let facets = {
            total_materials: 0,
            filtered_count: 0,
            total_tag_count: 0,
            total_keywords_count: 0,
            emotion_arcs: [],
            themes: [],
            scenes: [],
            characters: [],
            keywords: []
        };
        const selected = {
            emotion_arcs: [],
            themes: [],
            scenes: [],
            characters: [],
            keywords: []
        };
        const abbrCache = Object.create(null);
        let modalCategory = 'all';
        let modalSort = 'hot';
        let modalQuery = '';
        let modalMouseDownOnBackdrop = false;

        const modal = document.getElementById('materialTagBrowserModal');
        const modalTitle = document.getElementById('tagModalTitle');
        const modalCloseBtn = document.getElementById('tagModalCloseBtn');
        const modalClearBtn = document.getElementById('tagModalClearBtn');
        const modalDoneBtn = document.getElementById('tagModalDoneBtn');
        const modalSearchInput = document.getElementById('tagModalSearchInput');
        const modalClearSearchBtn = document.getElementById('tagModalClearSearchBtn');
        const modalCatRow = document.getElementById('tagModalCatRow');
        const modalSortHotBtn = document.getElementById('tagModalSortHotBtn');
        const modalSortAlphaBtn = document.getElementById('tagModalSortAlphaBtn');
        const modalAlphaBar = document.getElementById('tagModalAlphaBar');
        const modalBody = document.getElementById('tagModalBody');

        function hasAnySelected() {
            return GROUP_META.some((g) => selected[g.key].length > 0);
        }

        function isTagSelected(groupKey, tag) {
            const list = selected[groupKey] || [];
            const low = String(tag || '').toLowerCase();
            return list.some((t) => t.toLowerCase() === low);
        }

        function getTagAbbr(tag) {
            const key = String(tag || '');
            if (Object.prototype.hasOwnProperty.call(abbrCache, key)) {
                return abbrCache[key];
            }
            const val = (window.DinoPinyin && typeof window.DinoPinyin.getAbbreviation === 'function')
                ? window.DinoPinyin.getAbbreviation(key)
                : '';
            abbrCache[key] = val;
            return val;
        }

        function getBucketChar(tag) {
            if (window.DinoPinyin && typeof window.DinoPinyin.getBucketLetter === 'function') {
                return window.DinoPinyin.getBucketLetter(tag);
            }
            const abbr = getTagAbbr(tag);
            const first = abbr ? abbr[0].toUpperCase() : '';
            return /^[A-Z]$/.test(first) ? first : '#';
        }

        function getSelectedPayload() {
            return {
                emotion_arcs: selected.emotion_arcs.slice(),
                themes: selected.themes.slice(),
                scenes: selected.scenes.slice(),
                characters: selected.characters.slice(),
                keywords: selected.keywords.slice()
            };
        }

        function getFacetsRequestPayload() {
            return {
                selected_emotion_arcs: selected.emotion_arcs.slice(),
                selected_themes: selected.themes.slice(),
                selected_scenes: selected.scenes.slice(),
                selected_characters: selected.characters.slice(),
                selected_keywords: selected.keywords.slice(),
                max_keywords: 500
            };
        }

        function toggleTag(groupKey, tag) {
            const list = selected[groupKey];
            if (!list) return;
            const idx = list.findIndex((t) => t.toLowerCase() === tag.toLowerCase());
            if (idx >= 0) {
                list.splice(idx, 1);
            } else {
                list.push(tag);
            }
            renderPane();
            renderModal();
            onSelectionChange && onSelectionChange(getSelectedPayload());
        }

        function clearAll() {
            GROUP_META.forEach((g) => { selected[g.key] = []; });
            renderPane();
            renderModal();
            onSelectionChange && onSelectionChange(getSelectedPayload());
        }

        function renderChipHtml(groupKey, item) {
            const isSel = !!item.selected || isTagSelected(groupKey, item.tag);
            const cnt = hasAnySelected() ? item.matched_count : item.count;
            const disabled = !isSel && cnt <= 0;
            const cls = 'mat-tag-chip' + (isSel ? ' active' : '') + (disabled ? ' disabled' : '');
            return (
                '<button type="button" class="' + cls + '" data-group="' + groupKey + '" data-tag="' +
                DC.escapeHtml(item.tag) + '"' + (disabled ? ' disabled' : '') + '>' +
                '<span>' + DC.escapeHtml(item.tag) + '</span>' +
                '<span class="mat-tag-count">' + cnt + '</span>' +
                '</button>'
            );
        }

        function renderPane() {
            const totalTags = Number(facets.total_tag_count || 0);
            if (!totalTags && !hasAnySelected()) {
                const msg = isLoadingFacets
                    ? '正在翻看你的素材标签…'
                    : '目前还没有已整理好的标签哦～可以先切到「🔎 搜关键词」直接找日记原文！';
                paneEl.innerHTML = '<div class="mat-tag-empty">' + DC.escapeHtml(msg) + '</div>';
                return;
            }

            const selectedParts = [];
            GROUP_META.forEach((g) => {
                selected[g.key].forEach((tag) => {
                    selectedParts.push(
                        '<button type="button" class="mat-selected-chip" data-group="' + g.key + '" data-tag="' + DC.escapeHtml(tag) + '">' +
                        '<span>' + DC.escapeHtml(tag) + '</span><span aria-hidden="true">×</span></button>'
                    );
                });
            });

            const selectedBarHtml = selectedParts.length
                ? '<div class="mat-selected-row"><span class="mat-row-label">已选：</span>' + selectedParts.join('') +
                  '<button type="button" id="tagClearAllBtn" class="mat-clear-link">清空</button></div>'
                : '';

            const triggerHtml =
                '<div class="mat-tag-trigger-row">' +
                '  <button type="button" id="tagOpenBrowserBtn" class="mat-tag-search-trigger">' +
                '    <span>🔍 在 ' + totalTags + ' 个标签中查找（支持拼音首字母）</span>' +
                '    <span class="mat-trigger-pill">全部标签</span>' +
                '  </button>' +
                '</div>';

            const stripsHtml = [
                { key: 'emotion_arcs', label: '情绪', items: (facets.emotion_arcs || []).slice(0, 8) },
                { key: 'themes', label: '题材', items: (facets.themes || []).slice(0, 8) },
                {
                    key: 'hot_mix',
                    label: '热门',
                    items: []
                        .concat((facets.scenes || []).slice(0, 4).map((x) => ({ grp: 'scenes', item: x })))
                        .concat((facets.characters || []).slice(0, 3).map((x) => ({ grp: 'characters', item: x })))
                        .concat((facets.keywords || []).slice(0, 6).map((x) => ({ grp: 'keywords', item: x })))
                }
            ].map((strip) => {
                if (!strip.items.length) return '';
                const chips = strip.key === 'hot_mix'
                    ? strip.items.map((pair) => renderChipHtml(pair.grp, pair.item)).join('')
                    : strip.items.map((item) => renderChipHtml(strip.key, item)).join('');
                return '<div class="mat-tag-strip"><span class="mat-strip-label">' + strip.label + '</span><div class="mat-strip-scroll">' + chips + '</div></div>';
            }).join('');

            paneEl.innerHTML = selectedBarHtml + triggerHtml + stripsHtml;

            const openBtn = document.getElementById('tagOpenBrowserBtn');
            if (openBtn) openBtn.addEventListener('click', openModal);
            const clearBtn = document.getElementById('tagClearAllBtn');
            if (clearBtn) clearBtn.addEventListener('click', clearAll);
            paneEl.querySelectorAll('.mat-selected-chip, .mat-tag-chip:not(.disabled)').forEach((btn) => {
                btn.addEventListener('click', () => {
                    toggleTag(btn.getAttribute('data-group'), btn.getAttribute('data-tag'));
                });
            });
        }

        function collectModalItems() {
            const rawQ = modalQuery.trim();
            const qLow = rawQ.toLowerCase();
            const qUpper = rawQ.toUpperCase();
            const entries = [];
            GROUP_META.forEach((g) => {
                if (modalCategory !== 'all' && modalCategory !== g.key) return;
                (facets[g.key] || []).forEach((item) => {
                    if (rawQ) {
                        const hitText = item.tag.toLowerCase().indexOf(qLow) >= 0;
                        const hitPinyin = getTagAbbr(item.tag).indexOf(qUpper) >= 0;
                        if (!hitText && !hitPinyin) return;
                    }
                    entries.push({ groupKey: g.key, groupLabel: g.short, item });
                });
            });
            return entries;
        }

        function renderModal() {
            if (!modal || !modalBody) return;
            const totalTags = Number(facets.total_tag_count || 0);
            if (modalTitle) {
                modalTitle.textContent = '🏷️ 全部标签（' + totalTags + '）';
            }
            if (modalClearBtn) {
                modalClearBtn.style.display = hasAnySelected() ? 'inline-flex' : 'none';
            }
            if (modalDoneBtn) {
                modalDoneBtn.textContent = '查看 ' + Number(facets.filtered_count || 0) + ' 篇';
            }
            if (modalSortHotBtn) modalSortHotBtn.classList.toggle('active', modalSort === 'hot');
            if (modalSortAlphaBtn) modalSortAlphaBtn.classList.toggle('active', modalSort === 'alpha');
            if (modalCatRow) {
                modalCatRow.querySelectorAll('button[data-cat]').forEach((btn) => {
                    btn.classList.toggle('active', btn.getAttribute('data-cat') === modalCategory);
                });
            }

            const entries = collectModalItems();
            if (!entries.length) {
                if (modalAlphaBar) {
                    modalAlphaBar.style.display = 'none';
                    modalAlphaBar.innerHTML = '';
                }
                modalBody.innerHTML = '<div class="companion-empty-state">没有找到匹配的标签，换个词或清空筛选试试吧！</div>';
                return;
            }

            if (modalSort === 'alpha') {
                const buckets = {};
                entries.forEach((entry) => {
                    const letter = getBucketChar(entry.item.tag);
                    if (!buckets[letter]) buckets[letter] = [];
                    buckets[letter].push(entry);
                });
                const letters = Object.keys(buckets).sort((a, b) => (a === '#' ? 1 : b === '#' ? -1 : a.localeCompare(b)));
                if (modalAlphaBar) {
                    modalAlphaBar.style.display = 'flex';
                    modalAlphaBar.innerHTML = letters.map((lt) =>
                        '<button type="button" class="mat-alpha-btn" data-letter="' + lt + '">' + lt + '</button>'
                    ).join('');
                    modalAlphaBar.querySelectorAll('.mat-alpha-btn').forEach((btn) => {
                        btn.addEventListener('click', () => {
                            const sec = modalBody.querySelector('[data-alpha-sec="' + btn.getAttribute('data-letter') + '"]');
                            if (sec) sec.scrollIntoView({ behavior: 'smooth', block: 'start' });
                        });
                    });
                }
                modalBody.innerHTML = letters.map((lt) => {
                    const sorted = buckets[lt].sort((a, b) => (getTagAbbr(a.item.tag) + a.item.tag).localeCompare(getTagAbbr(b.item.tag) + b.item.tag, 'zh-Hans-CN'));
                    const chips = sorted.map((entry) => renderChipHtml(entry.groupKey, entry.item)).join('');
                    return '<div class="mat-modal-section" data-alpha-sec="' + lt + '"><div class="mat-modal-sec-title">' + lt + '（' + sorted.length + '）</div><div class="mat-modal-chip-grid">' + chips + '</div></div>';
                }).join('');
            } else {
                if (modalAlphaBar) {
                    modalAlphaBar.style.display = 'none';
                    modalAlphaBar.innerHTML = '';
                }
                const grouped = GROUP_META.map((g) => ({
                    meta: g,
                    list: entries.filter((e) => e.groupKey === g.key)
                        .sort((a, b) => {
                            const aSel = (a.item.selected || isTagSelected(a.groupKey, a.item.tag)) ? 1 : 0;
                            const bSel = (b.item.selected || isTagSelected(b.groupKey, b.item.tag)) ? 1 : 0;
                            return (bSel - aSel) || (b.item.matched_count - a.item.matched_count) || (b.item.count - a.item.count);
                        })
                })).filter((grp) => grp.list.length > 0);
                modalBody.innerHTML = grouped.map((grp) => {
                    const chips = grp.list.map((e) => renderChipHtml(e.groupKey, e.item)).join('');
                    return '<div class="mat-modal-section"><div class="mat-modal-sec-title">' + grp.meta.label + '（' + grp.list.length + '）</div><div class="mat-modal-chip-grid">' + chips + '</div></div>';
                }).join('');
            }

            modalBody.querySelectorAll('.mat-tag-chip:not(.disabled)').forEach((btn) => {
                btn.addEventListener('click', () => {
                    toggleTag(btn.getAttribute('data-group'), btn.getAttribute('data-tag'));
                });
            });
        }

        function openModal() {
            if (!modal) return;
            modal.style.display = 'flex';
            renderModal();
            setTimeout(() => modalSearchInput && modalSearchInput.focus(), 60);
        }

        function closeModal() {
            if (!modal) return;
            modal.style.display = 'none';
        }

        function isHigherModalOpen() {
            const confirmModal = document.getElementById('confirmModal');
            const notifModal = document.getElementById('companionNotifModal');
            return !!((confirmModal && confirmModal.style.display && confirmModal.style.display !== 'none') ||
                (notifModal && notifModal.style.display === 'flex'));
        }

        function bindModalEvents() {
            if (!modal) return;
            // 双事件组合守卫：防止内部文本拖拽滑出到遮罩时误关闭
            modal.addEventListener('mousedown', (e) => { modalMouseDownOnBackdrop = (e.target === modal); });
            modal.addEventListener('click', (e) => {
                if (e.target === modal && modalMouseDownOnBackdrop) closeModal();
                modalMouseDownOnBackdrop = false;
            });
            document.addEventListener('keydown', (e) => {
                if (e.key === 'Escape' && modal.style.display === 'flex' && !isHigherModalOpen()) {
                    closeModal();
                }
            });
            if (modalCloseBtn) modalCloseBtn.addEventListener('click', closeModal);
            if (modalClearBtn) modalClearBtn.addEventListener('click', clearAll);
            if (modalDoneBtn) modalDoneBtn.addEventListener('click', closeModal);
            if (modalSearchInput) {
                modalSearchInput.addEventListener('input', () => {
                    modalQuery = modalSearchInput.value || '';
                    if (modalClearSearchBtn) modalClearSearchBtn.style.display = modalQuery ? 'inline-flex' : 'none';
                    renderModal();
                });
            }
            if (modalClearSearchBtn) {
                modalClearSearchBtn.addEventListener('click', () => {
                    modalQuery = '';
                    if (modalSearchInput) {
                        modalSearchInput.value = '';
                        modalSearchInput.focus();
                    }
                    modalClearSearchBtn.style.display = 'none';
                    renderModal();
                });
            }
            if (modalCatRow) {
                modalCatRow.querySelectorAll('button[data-cat]').forEach((btn) => {
                    btn.addEventListener('click', () => {
                        modalCategory = btn.getAttribute('data-cat') || 'all';
                        renderModal();
                    });
                });
            }
            if (modalSortHotBtn) modalSortHotBtn.addEventListener('click', () => { modalSort = 'hot'; renderModal(); });
            if (modalSortAlphaBtn) modalSortAlphaBtn.addEventListener('click', () => { modalSort = 'alpha'; renderModal(); });
        }

        function setLoading(flag) {
            isLoadingFacets = !!flag;
            renderPane();
        }

        function setFacets(nextFacets) {
            isLoadingFacets = false;
            if (nextFacets) {
                facets = Object.assign({}, facets, nextFacets);
            }
            renderPane();
            if (modal && modal.style.display === 'flex') {
                renderModal();
            }
        }

        bindModalEvents();
        renderPane();

        return {
            setLoading,
            setFacets,
            hasAnySelected,
            getSelectedPayload,
            getFacetsRequestPayload,
            openModal,
            closeModal,
            clearAll
        };
    }

    window.DinoMaterialTags = { createTagController };
})();
