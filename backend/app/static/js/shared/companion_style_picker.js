/**
 * 孩子端 Web 文学风格小印章、「作家小名片」轻弹窗与「挑选写作风格」分类抽屉底座
 * 遵守规范：严禁原生弹窗、防拖拽误触（mousedown+click）、LIFO Escape 逐层关闭、零生硬技术字样。
 */
(function () {
    const DC = window.DinoCompanion;
    if (!DC) return;

    const DEFAULT_NAME = '经典伙伴文风';
    const DEFAULT_BADGE = '📖 经典文风';
    const DEFAULT_INTRO = '温和自然、贴合日常的写作伙伴经典文风。';
    const DEFAULT_CAT_ICON = '🏷️';

    let styleState = {
        allowSwitch: false,
        activeMode: 'random',
        activeTemplateId: null,
        activeBadge: '',
        preferenceSource: 'global_default',
        defaultBadge: '',
        templates: []
    };

    let escListenerBound = false;
    let modalStack = [];

    function registerEsc(id, closeFn) {
        modalStack = modalStack.filter((it) => it.id !== id);
        modalStack.push({ id, closeFn });
        if (!escListenerBound) {
            escListenerBound = true;
            document.addEventListener('keydown', (e) => {
                if (e.key !== 'Escape' || modalStack.length === 0) return;
                const top = modalStack[modalStack.length - 1];
                if (!top) return;
                const el = document.getElementById(top.id);
                if (el && el.style.display === 'flex') {
                    e.stopPropagation();
                    e.preventDefault();
                    top.closeFn();
                }
            }, true);
        }
    }

    function unregisterEsc(id) {
        modalStack = modalStack.filter((it) => it.id !== id);
    }

    function bindBackdropGuard(modal, onClose) {
        let downOnBg = false;
        modal.addEventListener('mousedown', (e) => {
            downOnBg = (e.target === modal);
        });
        modal.addEventListener('click', (e) => {
            if (e.target === modal && downOnBg) onClose();
            downOnBg = false;
        });
    }

    function applyStatusMeta(status) {
        if (!status) return;
        styleState.allowSwitch = !!status.allow_child_template_switch;
        styleState.activeMode = status.active_template_mode || 'fixed';
        styleState.activeTemplateId = status.active_template_id || null;
        styleState.activeBadge = status.active_template_badge || '';
        styleState.preferenceSource = status.style_preference_source || 'global_default';
        styleState.defaultBadge = status.default_template_badge || '';
        if (Array.isArray(status.available_templates)) {
            styleState.templates = status.available_templates;
        }
    }

    function applyPrefResponse(resp) {
        if (!resp) return;
        if (resp.active_template_mode) styleState.activeMode = resp.active_template_mode;
        if (resp.active_template_id !== undefined) styleState.activeTemplateId = resp.active_template_id;
        if (resp.active_template_badge !== undefined && resp.active_template_badge !== null) {
            styleState.activeBadge = resp.active_template_badge;
        }
        if (resp.style_preference_source) styleState.preferenceSource = resp.style_preference_source;
        if (resp.default_template_badge) styleState.defaultBadge = resp.default_template_badge;
    }

    function canShowSwitch() {
        return !!styleState.allowSwitch && (styleState.templates || []).length >= 2;
    }

    function resolveInitialChoice() {
        if (styleState.preferenceSource === 'child_memory') {
            if (styleState.activeMode === 'random') return { mode: 'random', templateId: null };
            if (styleState.activeMode === 'fixed' && styleState.activeTemplateId) {
                return { mode: 'fixed', templateId: Number(styleState.activeTemplateId) };
            }
        }
        return { mode: 'follow_default', templateId: null };
    }

    function findTemplateMeta(templateId, templateName) {
        const list = styleState.templates || [];
        if (templateId) {
            const found = list.find((t) => Number(t.id) === Number(templateId));
            if (found) return found;
        }
        if (templateName) return list.find((t) => t.name === templateName) || null;
        return null;
    }

    function formatChoiceSummary(choice) {
        if (choice && choice.mode === 'random') return '🎲 随机盲盒（每次换一位）';
        if (choice && choice.mode === 'fixed' && choice.templateId) {
            const found = findTemplateMeta(choice.templateId, null);
            if (found) return found.badge_display || (found.badge_emoji + ' ' + found.badge_label);
        }
        const def = styleState.defaultBadge || DEFAULT_BADGE;
        return '跟随默认（' + def + '）';
    }

    function buildBadgeHtml(data, extraClass) {
        const raw = (data && data.template_badge) ? String(data.template_badge).trim() : '';
        const badge = raw || DEFAULT_BADGE;
        const name = (data && data.template_name) ? String(data.template_name) : '';
        const intro = (data && data.template_intro) ? String(data.template_intro) : '';
        const tid = (data && data.template_id) ? String(data.template_id) : '';
        const cls = 'writer-style-badge' + (extraClass ? ' ' + extraClass : '');
        return (
            '<button type="button" class="' + cls + '" data-writer-badge="1" ' +
            'data-writer-id="' + DC.escapeHtml(tid) + '" ' +
            'data-writer-name="' + DC.escapeHtml(name) + '" ' +
            'data-writer-intro="' + DC.escapeHtml(intro) + '" ' +
            'title="点击查看作家小名片">' +
            DC.escapeHtml(badge) + ' <span class="writer-badge-caret">▾</span>' +
            '</button>'
        );
    }

    function openWriterMiniModal(data, opts) {
        const options = opts || {};
        const id = 'companionWriterMiniModal';
        let modal = document.getElementById(id);
        if (!modal) {
            modal = document.createElement('div');
            modal.id = id;
            modal.className = 'companion-modal-backdrop';
            modal.style.zIndex = '2860';
            document.body.appendChild(modal);
            bindBackdropGuard(modal, () => close());
        }
        function close() {
            modal.style.display = 'none';
            unregisterEsc(id);
        }
        const meta = findTemplateMeta(data && data.template_id, data && data.template_name);
        const badge = ((data && data.template_badge) || '').trim() || DEFAULT_BADGE;
        const fullName = ((data && data.template_name) || (meta && meta.name) || DEFAULT_NAME).trim();
        const rawCat = ((meta && meta.category) || '').trim();
        const catIcon = ((meta && meta.category_icon) || '').trim() || DEFAULT_CAT_ICON;
        const showCat = rawCat && !fullName.includes(rawCat);
        const intro = ((data && data.template_intro) || (meta && meta.author_intro) || DEFAULT_INTRO).trim();
        const canSwitch = !!(options.canSwitch && canShowSwitch() && typeof options.onSwitchClick === 'function');

        modal.innerHTML = [
            '<div class="companion-modal-dialog writer-mini-dialog" role="dialog" aria-modal="true">',
            '  <div class="writer-mini-head">',
            '    <span class="writer-mini-title">📖 作家小名片 · ' + DC.escapeHtml(badge) + '</span>',
            showCat ? '<span class="writer-intro-cat">' + DC.escapeHtml(catIcon + ' ' + rawCat) + '</span>' : '',
            '  </div>',
            '  <div class="writer-mini-name">' + DC.escapeHtml(fullName) + '</div>',
            '  <div class="writer-mini-desc">' + DC.escapeHtml(intro) + '</div>',
            '  <div class="writer-mini-guide">💡 读读上面这段话，感受一下这份文字味道吧～</div>',
            '  <div class="writer-mini-actions">',
            '    <button type="button" id="wMiniOkBtn" class="companion-btn companion-btn-ghost">知道了</button>',
            canSwitch ? '<button type="button" id="wMiniSwitchBtn" class="companion-btn companion-btn-primary">🎨 换别的作家</button>' : '',
            '  </div>',
            '</div>'
        ].join('');

        document.getElementById('wMiniOkBtn').addEventListener('click', close);
        const swBtn = document.getElementById('wMiniSwitchBtn');
        if (swBtn) {
            swBtn.addEventListener('click', () => {
                close();
                options.onSwitchClick();
            });
        }
        modal.style.display = 'flex';
        registerEsc(id, close);
    }

    function openStylePickerModal(opts) {
        const options = opts || {};
        const id = 'companionStylePickerSheet';
        let modal = document.getElementById(id);
        if (!modal) {
            modal = document.createElement('div');
            modal.id = id;
            modal.className = 'companion-modal-backdrop style-sheet-backdrop';
            modal.style.zIndex = '2840';
            document.body.appendChild(modal);
            bindBackdropGuard(modal, () => close());
        }
        const templates = styleState.templates || [];
        const showSearch = templates.length > 15;
        let currentChoice = options.currentChoice || resolveInitialChoice();
        let activeCat = '全部';
        let searchKw = '';

        function close() {
            modal.style.display = 'none';
            unregisterEsc(id);
        }

        function pick(choice) {
            close();
            if (typeof options.onPick === 'function') options.onPick(choice);
        }

        function matchQuery(tpl) {
            const kw = searchKw.trim().toLowerCase();
            if (!kw) return true;
            const hay = ((tpl.name || '') + ' ' + (tpl.badge_label || '') + ' ' + (tpl.category || '') + ' ' + (tpl.author_intro || '')).toLowerCase();
            if (hay.includes(kw)) return true;
            if (window.DinoPinyinInitials && typeof window.DinoPinyinInitials.match === 'function') {
                return window.DinoPinyinInitials.match(tpl.name || '', kw) || window.DinoPinyinInitials.match(tpl.badge_label || '', kw);
            }
            return false;
        }

        function renderSampleModal(tpl) {
            const sid = 'companionStyleSampleModal';
            let sm = document.getElementById(sid);
            if (!sm) {
                sm = document.createElement('div');
                sm.id = sid;
                sm.className = 'companion-modal-backdrop';
                sm.style.zIndex = '2880';
                document.body.appendChild(sm);
                bindBackdropGuard(sm, () => closeSample());
            }
            function closeSample() {
                sm.style.display = 'none';
                unregisterEsc(sid);
            }
            sm.innerHTML = [
                '<div class="companion-modal-dialog writer-mini-dialog" role="dialog" aria-modal="true">',
                '  <div class="writer-mini-title">📖 ' + DC.escapeHtml(tpl.name || '') + '</div>',
                '  <div class="writer-mini-desc">' + DC.escapeHtml(tpl.author_intro || DEFAULT_INTRO) + '</div>',
                tpl.sample_preview ? '<div class="writer-mini-sample">代表句感：“' + DC.escapeHtml(tpl.sample_preview) + '”</div>' : '',
                '  <div class="writer-mini-actions">',
                '    <button type="button" id="spSampleBack" class="companion-btn companion-btn-ghost">返回</button>',
                '    <button type="button" id="spSamplePick" class="companion-btn companion-btn-primary">就选这位</button>',
                '  </div>',
                '</div>'
            ].join('');
            document.getElementById('spSampleBack').addEventListener('click', closeSample);
            document.getElementById('spSamplePick').addEventListener('click', () => {
                closeSample();
                pick({ mode: 'fixed', templateId: Number(tpl.id) });
            });
            sm.style.display = 'flex';
            registerEsc(sid, closeSample);
        }

        function render() {
            const catMap = new Map();
            templates.forEach((t) => {
                const c = (t.category || '').trim() || '未分类';
                const icon = (t.category_icon || '').trim() || DEFAULT_CAT_ICON;
                const entry = catMap.get(c);
                if (entry) {
                    entry.count += 1;
                    if (entry.icon === DEFAULT_CAT_ICON && icon !== DEFAULT_CAT_ICON) entry.icon = icon;
                } else {
                    catMap.set(c, { name: c, icon: icon, count: 1 });
                }
            });
            const orderedCats = Array.from(catMap.values());
            const hasOverride = !options.hideReset && (currentChoice.mode !== 'follow_default' || styleState.preferenceSource === 'child_memory');
            const isRandom = currentChoice.mode === 'random' || (currentChoice.mode === 'follow_default' && styleState.activeMode === 'random');

            const filtered = templates.filter((t) => {
                const c = (t.category || '').trim() || '未分类';
                return (activeCat === '全部' || c === activeCat) && matchQuery(t);
            });

            const tabsHtml = ['<button type="button" class="style-cat-tab' + (activeCat === '全部' ? ' active' : '') + '" data-cat="全部">全部 (' + templates.length + ')</button>']
                .concat(orderedCats.map((entry) => (
                    '<button type="button" class="style-cat-tab' + (activeCat === entry.name ? ' active' : '') + '" data-cat="' + DC.escapeHtml(entry.name) + '">' +
                    DC.escapeHtml(entry.icon + ' ' + entry.name + ' (' + entry.count + ')') + '</button>'
                ))).join('');

            const cardsHtml = filtered.length
                ? filtered.map((t) => {
                    const isAct = currentChoice.mode === 'fixed' && Number(currentChoice.templateId) === Number(t.id);
                    const lbl = t.badge_display || ((t.badge_emoji || '') + ' ' + (t.badge_label || '')).trim();
                    return (
                        '<div class="style-bookmark-card' + (isAct ? ' active' : '') + '" data-pick-id="' + DC.escapeHtml(t.id) + '">' +
                        '  <div class="style-bm-head">' +
                        '    <span class="style-bm-title">' + DC.escapeHtml(lbl + (isAct ? ' ✓' : '')) + '</span>' +
                        (t.sample_preview ? '<button type="button" class="style-bm-info" data-sample-id="' + DC.escapeHtml(t.id) + '" title="查看代表例句">ⓘ</button>' : '') +
                        '  </div>' +
                        '  <div class="style-bm-intro">' + DC.escapeHtml(t.author_intro || DEFAULT_INTRO) + '</div>' +
                        '</div>'
                    );
                }).join('')
                : '<div class="style-sheet-empty">没找到匹配的作家，换个关键词或分类试试吧</div>';

            modal.innerHTML = [
                '<div class="style-sheet-dialog" role="dialog" aria-modal="true">',
                '  <div class="style-sheet-head">',
                '    <strong>🎨 挑选写作风格</strong>',
                '    <div class="style-sheet-head-right">',
                hasOverride ? '<button type="button" id="spResetDefaultBtn" class="style-reset-link">恢复默认</button>' : '',
                '      <button type="button" id="spSheetCloseBtn" class="companion-btn" style="height:30px;width:30px;padding:0;">✕</button>',
                '    </div>',
                '  </div>',
                '  <button type="button" id="spRandomBannerBtn" class="style-random-banner' + (isRandom ? ' active' : '') + '">',
                '    <div><div class="srb-title">🎲 随机盲盒</div><div class="srb-sub">每次换一位新作家，猜猜这次是谁？</div></div>',
                isRandom ? '<span class="srb-badge">✓ 使用中</span>' : '',
                '  </button>',
                showSearch ? '<input type="search" id="spSearchInput" class="style-sheet-search" placeholder="搜作家名或风格特色…" value="' + DC.escapeHtml(searchKw) + '" />' : '',
                '  <div class="style-cat-row">' + tabsHtml + '</div>',
                '  <div class="style-bm-grid">' + cardsHtml + '</div>',
                '</div>'
            ].join('');

            document.getElementById('spSheetCloseBtn').addEventListener('click', close);
            const resetBtn = document.getElementById('spResetDefaultBtn');
            if (resetBtn) resetBtn.addEventListener('click', () => pick({ mode: 'follow_default', templateId: null }));
            document.getElementById('spRandomBannerBtn').addEventListener('click', () => pick({ mode: 'random', templateId: null }));
            const sInput = document.getElementById('spSearchInput');
            if (sInput) {
                sInput.addEventListener('input', (e) => {
                    searchKw = e.target.value || '';
                    render();
                    const nf = document.getElementById('spSearchInput');
                    if (nf) { nf.focus(); nf.setSelectionRange(searchKw.length, searchKw.length); }
                });
            }
            modal.querySelectorAll('.style-cat-tab').forEach((btn) => {
                btn.addEventListener('click', () => {
                    activeCat = btn.getAttribute('data-cat') || '全部';
                    render();
                });
            });
            modal.querySelectorAll('.style-bm-info').forEach((btn) => {
                btn.addEventListener('click', (e) => {
                    e.stopPropagation();
                    const tid = Number(btn.getAttribute('data-sample-id'));
                    const found = findTemplateMeta(tid, null);
                    if (found) renderSampleModal(found);
                });
            });
            modal.querySelectorAll('.style-bookmark-card').forEach((card) => {
                card.addEventListener('click', () => {
                    const tid = Number(card.getAttribute('data-pick-id'));
                    pick({ mode: 'fixed', templateId: tid });
                });
            });
        }

        render();
        modal.style.display = 'flex';
        registerEsc(id, close);
    }

    function openRerunStyleModal(companionName) {
        const id = 'companionStyleRerunModal';
        let modal = document.getElementById(id);
        let activeResolve = null;
        if (!modal) {
            modal = document.createElement('div');
            modal.id = id;
            modal.className = 'companion-modal-backdrop';
            modal.style.zIndex = '2750';
            document.body.appendChild(modal);
        }
        let chosen = resolveInitialChoice();
        const showPicker = canShowSwitch();

        function finish(res) {
            modal.style.display = 'none';
            unregisterEsc(id);
            const fn = activeResolve;
            activeResolve = null;
            if (fn) fn(res);
        }
        modal.onmousedown = (e) => { modal._downBg = (e.target === modal); };
        modal.onclick = (e) => { if (e.target === modal && modal._downBg) finish(null); modal._downBg = false; };

        function render() {
            modal.innerHTML = [
                '<div class="companion-modal-dialog" role="dialog" aria-modal="true" style="max-width:460px;">',
                '  <div class="companion-modal-head">',
                '    <h3 style="margin:0; font-size:1.05rem; font-weight:800;">✨ 请' + DC.escapeHtml(companionName || '小恐龙') + '看看</h3>',
                '    <button type="button" id="spModalCloseBtn" class="companion-btn" style="height:32px; width:32px; padding:0;">✕</button>',
                '  </div>',
                '  <div class="companion-modal-body" style="gap:12px;">',
                '    <p style="margin:0; font-size:0.9rem; line-height:1.6;">要邀请' + DC.escapeHtml(companionName || '小恐龙') + '重新读一遍这篇日记并给出新的写作建议吗？（完全不会改动你的原始日记哦）</p>',
                showPicker
                    ? '<button type="button" id="spTriggerPickerBtn" class="style-trigger-row"><span>当前风格：' + DC.escapeHtml(formatChoiceSummary(chosen)) + '</span><span class="str-action">切换 ▸</span></button>'
                    : '',
                '    <div style="display:flex; justify-content:flex-end; gap:10px; margin-top:4px;">',
                '      <button type="button" id="spModalCancelBtn" class="companion-btn companion-btn-ghost">先不用</button>',
                '      <button type="button" id="spModalConfirmBtn" class="companion-btn companion-btn-primary">✨ 马上邀请</button>',
                '    </div>',
                '  </div>',
                '</div>'
            ].join('');
            document.getElementById('spModalCloseBtn').addEventListener('click', () => finish(null));
            document.getElementById('spModalCancelBtn').addEventListener('click', () => finish(null));
            document.getElementById('spModalConfirmBtn').addEventListener('click', () => {
                finish(showPicker ? { template_mode: chosen.mode, template_id: chosen.templateId } : { template_mode: 'default', template_id: null });
            });
            const trig = document.getElementById('spTriggerPickerBtn');
            if (trig) {
                trig.addEventListener('click', () => {
                    openStylePickerModal({
                        currentChoice: chosen,
                        onPick: (picked) => {
                            chosen = picked;
                            render();
                        }
                    });
                });
            }
        }

        render();
        modal.style.display = 'flex';
        registerEsc(id, () => finish(null));
        return new Promise((resolve) => { activeResolve = resolve; });
    }

    window.DinoStylePicker = {
        applyStatusMeta,
        applyPrefResponse,
        getState: () => styleState,
        canShowSwitch,
        resolveInitialChoice,
        findTemplateMeta,
        buildBadgeHtml,
        openWriterMiniModal,
        openStylePickerModal,
        openRerunStyleModal
    };
})();
