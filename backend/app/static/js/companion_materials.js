/**
 * 孩子端 Web「素材淘金」三模式控制器（按标签找 / 搜关键词 / 描述需求）
 * 与 Android 端除语音灵动岛外全量体验对齐，保留主机状态图标、耗时悬浮气泡、零原生弹窗与零生硬字样。
 */
(function () {
    const DC = window.DinoCompanion;
    const pageTitleEl = document.getElementById('materialsPageTitle');
    const hostStatusBtn = document.getElementById('materialHostStatusBtn');
    const hostStatusIcon = document.getElementById('materialHostStatusIcon');
    const hostStatusText = document.getElementById('materialHostStatusText');
    const offlineGuideCard = document.getElementById('materialOfflineGuideCard');
    const hostHintEl = document.getElementById('materialHostHint');
    const kwInput = document.getElementById('materialKeywordInput');
    const kwClearBtn = document.getElementById('materialKeywordClearBtn');
    const kwBtn = document.getElementById('materialKeywordSearchBtn');
    const promptInput = document.getElementById('materialPromptInput');
    const promptCountEl = document.getElementById('materialPromptCount');
    const promptClearBtn = document.getElementById('materialPromptClearBtn');
    const promptBtn = document.getElementById('materialPromptSubmitBtn');
    const resultMount = document.getElementById('materialsResultMount');
    const bubbleEl = document.getElementById('materialSearchBubble');
    const tagsPaneEl = document.getElementById('matTabPaneTags');
    const kwPaneEl = document.getElementById('matTabPaneKeyword');
    const promptPaneEl = document.getElementById('matTabPanePrompt');
    if (!DC || !resultMount) return;

    const TAG_SVG = '<svg width="15" height="15" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true"><path d="M20.59 13.41l-7.17 7.17a2 2 0 0 1-2.83 0L2 12V2h10l8.59 8.59a2 2 0 0 1 0 2.82z"></path><circle cx="7" cy="7" r="1.5" fill="currentColor"></circle></svg>';
    const BOOK_SVG = '<svg width="15" height="15" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true"><path d="M4 19.5A2.5 2.5 0 0 1 6.5 17H20"></path><path d="M6.5 2H20v20H6.5A2.5 2.5 0 0 1 4 19.5v-15A2.5 2.5 0 0 1 6.5 2z"></path></svg>';
    const ROBOT_SVG = '<svg width="15" height="15" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true"><rect x="4" y="8" width="16" height="11" rx="3"></rect><line x1="12" y1="4" x2="12" y2="8"></line><circle cx="9.2" cy="13.2" r="1.1"></circle><circle cx="14.8" cy="13.2" r="1.1"></circle></svg>';
    const CLOUD_DONE_SVG = '<svg width="15" height="15" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true"><path d="M17.5 19H7a4 4 0 0 1-.8-7.9A5.5 5.5 0 0 1 17 9.5a3.5 3.5 0 0 1 .5 9.5z"></path><polyline points="9.5 14 11.5 16 15.5 12"></polyline></svg>';
    const CLOUD_SYNC_SVG = '<svg width="15" height="15" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true"><path d="M17.5 19H7a4 4 0 0 1-.8-7.9A5.5 5.5 0 0 1 17 9.5a3.5 3.5 0 0 1 .5 9.5z"></path><path d="M12 11.5v4"></path><path d="M10.5 13.5L12 11.5l1.5 2"></path></svg>';
    const CLOUD_OFF_SVG = '<svg width="15" height="15" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true"><path d="M22.6 16.9A5 5 0 0 0 18 10h-1.3A8 8 0 0 0 9 4.2"></path><path d="M5 5a8 8 0 0 0 4 15h9a5 5 0 0 0 1.8-.3"></path><line x1="2" y1="2" x2="22" y2="22"></line></svg>';
    const CHECK_CIRCLE_SVG = '<svg width="15" height="15" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2.2" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true"><circle cx="12" cy="12" r="9"></circle><polyline points="8.5 12.5 11 15 15.5 9.5"></polyline></svg>';
    const ERROR_CIRCLE_SVG = '<svg width="15" height="15" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2.2" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true"><circle cx="12" cy="12" r="9"></circle><line x1="12" y1="8" x2="12" y2="13"></line><circle cx="12" cy="16.2" r="0.8" fill="currentColor"></circle></svg>';

    let activeTab = 'tags';
    let companionName = '小恐龙';
    let companionEnabled = false;
    let deepAvailable = false;
    let hostOnline = false;
    let hostLoaded = false;
    let unavailableHint = '';
    let isSearching = false;
    let bubbleTimer = null;
    let bubbleSeq = 0;
    const cachedHtmlByTab = { tags: '', keyword: '', prompt: '' };

    function formatDurationLabel(ms) {
        const safeMs = Math.max(1, Math.round(ms));
        return safeMs < 1000 ? safeMs + 'ms' : (safeMs / 1000).toFixed(1) + '秒';
    }

    function hideSearchBubble() {
        if (bubbleTimer) { clearTimeout(bubbleTimer); bubbleTimer = null; }
        bubbleEl && bubbleEl.classList.remove('visible');
    }

    function showSearchBubble(kind, text, isLoading, autoHideMs) {
        if (!bubbleEl) return;
        const seq = ++bubbleSeq;
        if (bubbleTimer) { clearTimeout(bubbleTimer); bubbleTimer = null; }
        let iconHtml = '';
        if (isLoading) {
            iconHtml = '<span class="bubble-spin" aria-hidden="true"></span>' + (kind === 'deep' ? ROBOT_SVG : BOOK_SVG);
        } else if (kind === 'local') {
            iconHtml = CHECK_CIRCLE_SVG + BOOK_SVG;
        } else if (kind === 'deep') {
            iconHtml = CHECK_CIRCLE_SVG + ROBOT_SVG;
        } else if (kind === 'error') {
            iconHtml = ERROR_CIRCLE_SVG;
        } else {
            iconHtml = CLOUD_OFF_SVG;
        }
        bubbleEl.className = 'companion-search-bubble ' + (kind || 'info') + (isLoading ? ' is-loading' : '');
        bubbleEl.innerHTML = '<span class="bubble-icons" aria-hidden="true">' + iconHtml + '</span><span>' + DC.escapeHtml(text) + '</span>';
        bubbleEl.onclick = isLoading ? null : hideSearchBubble;
        void bubbleEl.offsetWidth;
        bubbleEl.classList.add('visible');
        if (autoHideMs > 0) {
            bubbleTimer = setTimeout(() => { if (seq === bubbleSeq) hideSearchBubble(); }, autoHideMs);
        }
    }

    function copyPhraseWithBubble(text) {
        const fallbackCopy = () => {
            const ta = document.createElement('textarea');
            ta.value = text;
            ta.style.position = 'fixed';
            ta.style.opacity = '0';
            document.body.appendChild(ta);
            ta.select();
            try {
                document.execCommand('copy');
                showSearchBubble('local', '已复制好词好句', false, 2000);
            } catch (e) {
                showSearchBubble('error', '复制失败，请手动选中复制', false, 2500);
            }
            ta.remove();
        };
        if (navigator.clipboard && navigator.clipboard.writeText) {
            navigator.clipboard.writeText(text)
                .then(() => showSearchBubble('local', '已复制好词好句', false, 2000))
                .catch(fallbackCopy);
        } else {
            fallbackCopy();
        }
    }

    function syncClearButtons() {
        if (kwClearBtn && kwInput) {
            kwClearBtn.style.display = kwInput.value.length > 0 ? 'inline-flex' : 'none';
        }
        if (promptClearBtn && promptInput) {
            promptClearBtn.style.display = promptInput.value.length > 0 ? 'inline-flex' : 'none';
        }
        if (promptCountEl && promptInput) {
            promptCountEl.textContent = promptInput.value.length + ' / 600 字';
        }
    }

    function syncActionButtons() {
        if (kwBtn) kwBtn.disabled = isSearching;
        if (promptBtn) {
            promptBtn.disabled = isSearching || !deepAvailable;
            if (isSearching && activeTab === 'prompt') {
                promptBtn.innerHTML = '<span class="bubble-spin" aria-hidden="true"></span><span>' + DC.escapeHtml(companionName + '思考中…') + '</span>';
            } else {
                promptBtn.textContent = '🦕 请' + companionName + '挑素材';
            }
        }
    }

    function applyHostStatus(status) {
        if (!status || !status.enabled) {
            companionEnabled = false;
            deepAvailable = false;
            hostOnline = false;
            hostLoaded = false;
            if (status && status.companion_name) companionName = status.companion_name;
            unavailableHint = (status && status.ai_unavailable_hint) || '当前账号暂未开启深度分析，可用「按标签找」或「搜关键词」快速查找';
        } else {
            companionEnabled = true;
            companionName = status.companion_name || '小恐龙';
            deepAvailable = !!status.ai_search_available;
            hostOnline = !!status.host_online;
            hostLoaded = !!status.host_loaded;
            unavailableHint = status.ai_unavailable_hint || (deepAvailable ? '' : (companionName + '正在打盹，可用「按标签找」或「搜关键词」'));
        }
        if (pageTitleEl) {
            pageTitleEl.textContent = '🔍 ' + companionName + '素材淘金';
        }
        const isLoadingModel = companionEnabled && !deepAvailable && hostOnline && !hostLoaded;
        if (hostStatusBtn) {
            hostStatusBtn.classList.toggle('online', companionEnabled && deepAvailable);
            hostStatusBtn.classList.toggle('loading', isLoadingModel);
            hostStatusBtn.classList.toggle('offline', !companionEnabled || (!deepAvailable && !isLoadingModel));
        }
        if (hostStatusIcon) {
            hostStatusIcon.innerHTML = ROBOT_SVG + ((companionEnabled && deepAvailable) ? CLOUD_DONE_SVG : (isLoadingModel ? CLOUD_SYNC_SVG : CLOUD_OFF_SVG));
        }
        if (hostStatusText) {
            hostStatusText.textContent = !companionEnabled ? '未开启分析' : (deepAvailable ? '主机在线' : (isLoadingModel ? '加载中' : '主机离线'));
        }
        if (hostHintEl) {
            hostHintEl.textContent = (companionEnabled ? '💤 ' : '📚 ') + unavailableHint;
        }
        if (offlineGuideCard) {
            offlineGuideCard.style.display = (!deepAvailable && unavailableHint) ? 'flex' : 'none';
        }
        syncActionButtons();
    }

    async function refreshHostStatus(forceRefresh, showFeedbackBubble) {
        if (hostStatusBtn) hostStatusBtn.disabled = true;
        if (hostStatusText) hostStatusText.textContent = '检测中...';
        try {
            const status = await DC.fetchStatus(forceRefresh);
            applyHostStatus(status);
            if (showFeedbackBubble && !isSearching) {
                if (!companionEnabled) {
                    showSearchBubble('info', unavailableHint, false, 2500);
                } else if (deepAvailable) {
                    showSearchBubble('deep', companionName + '深度主机已在线', false, 2500);
                } else {
                    showSearchBubble('info', unavailableHint, false, 2500);
                }
            }
            return status;
        } finally {
            if (hostStatusBtn) hostStatusBtn.disabled = false;
        }
    }

    function renderModeBadge(data) {
        const count = (data.matches || []).length;
        const rawCnt = Number(data.raw_match_count || 0);
        const isDeep = data.search_mode === 'ai';
        const isTags = data.search_kind === 'tags';
        let label = '标签筛选 · ' + count + ' 篇';
        let iconSvg = TAG_SVG;
        if (data.search_kind === 'keyword') {
            label = rawCnt > 0 ? '关键词速查 · ' + count + ' 篇（含 ' + rawCnt + ' 篇原文命中）' : '关键词速查 · ' + count + ' 篇';
            iconSvg = BOOK_SVG;
        } else if (data.search_kind === 'prompt') {
            label = isDeep ? companionName + '深度精选 · ' + count + ' 篇' : '词库回退 · ' + count + ' 篇';
            iconSvg = isDeep ? ROBOT_SVG : BOOK_SVG;
        } else if (!isTags) {
            iconSvg = BOOK_SVG;
        }
        return '<div class="companion-mode-badge' + (isDeep ? ' deep' : '') + '">' + iconSvg + '<span>' + DC.escapeHtml(label) + '</span></div>';
    }

    function renderOutlineCard(data) {
        const outline = data.outline || [];
        const tips = data.writing_tips || '';
        if (!outline.length && !tips) return '';
        const listHtml = outline.length
            ? '<ol style="margin:8px 0 0 0; padding-left:20px; display:flex; flex-direction:column; gap:6px; font-size:0.92rem; line-height:1.6;">' +
                outline.map((s) => '<li>' + DC.escapeHtml(s) + '</li>').join('') + '</ol>'
            : '';
        return '<div class="companion-outline-card"><h3 class="companion-title" style="font-size:1.05rem;">📝 ' + DC.escapeHtml(companionName) + '理出的写作提纲</h3>' +
            listHtml + (tips ? '<p class="companion-subtitle" style="margin-top:10px; color:var(--text-main);">💡 小窍门：' + DC.escapeHtml(tips) + '</p>' : '') + '</div>';
    }

    function renderMatchesGrid(data) {
        const matches = data.matches || [];
        if (!matches.length) {
            return '<div class="companion-card"><div class="companion-empty-state">' + DC.escapeHtml(data.degraded_message || '暂时没翻到匹配素材，试试换个关键词或少选几个标签吧～') + '</div></div>';
        }
        return '<div class="companion-match-grid">' + matches.map((m) => {
            const isRaw = m.source_type === 'raw_diary';
            const pillHtml = isRaw
                ? '<span class="companion-raw-pill" style="flex-shrink:0;">📝 原文命中</span>'
                : (m.richness_grade === 'TREASURE'
                    ? '<span class="companion-grade-pill companion-grade-treasure" style="flex-shrink:0;">💎 宝藏素材</span>'
                    : '');
            const hitTags = (m.matched_terms || []).length
                ? '<span class="companion-hit-label">命中：</span>' + (m.matched_terms || []).map((t) => '<span class="companion-hit-pill">' + DC.escapeHtml(t) + '</span>').join('')
                : '';
            const mergedTags = [].concat(m.emotion_arcs || [], m.themes || []).slice(0, 5);
            const tags = mergedTags.map((t) => '<span class="companion-pill companion-pill-blue">' + DC.escapeHtml(t) + '</span>').join('');
            const bodyHtml = isRaw
                ? ((m.excerpt ? '<div class="companion-raw-excerpt">' + DC.escapeHtml(m.excerpt) + '</div>' : '') +
                   '<div class="companion-raw-note">这篇日记尚未完成深度整理，点击可查看全文</div>')
                : (m.event_summary ? '<div style="font-size:0.9rem; line-height:1.6;">' + DC.escapeHtml(m.event_summary) + '</div>' : '');
            return [
                '<div class="companion-match-card is-clickable' + (isRaw ? ' is-raw' : '') + '" data-log-uuid="' + DC.escapeHtml(m.log_uuid) + '" role="link" tabindex="0">',
                '  <div style="display:flex; justify-content:space-between; gap:8px; align-items:flex-start;">',
                '    <div><div style="font-size:1.02rem; font-weight:800;">' + DC.escapeHtml(m.title || '无标题日记') + '</div>',
                '    <div class="companion-meta-text" style="margin-top:3px;">' + DC.escapeHtml((m.incident_date || '').slice(0, 10)) + '</div></div>',
                '    ' + pillHtml,
                '  </div>',
                hitTags ? '  <div class="companion-badge-row" style="margin-bottom:0;">' + hitTags + '</div>' : '',
                '  ' + bodyHtml,
                (!isRaw && m.reason) ? '  <div class="companion-diff-box companion-diff-better"><strong>🎯 ' + DC.escapeHtml(companionName) + '推荐理由：</strong>' + DC.escapeHtml(m.reason) + '</div>' : '',
                (!isRaw && m.suggested_section) ? '  <div style="font-size:0.84rem; color:var(--text-main);"><strong>📌 建议放在：</strong>' + DC.escapeHtml(m.suggested_section) + '</div>' : '',
                (!isRaw && m.skip_fluff) ? '  <div class="companion-meta-text">✂️ 可跳过流水账：' + DC.escapeHtml(m.skip_fluff) + '</div>' : '',
                (!isRaw && tags) ? '  <div class="companion-badge-row" style="margin-bottom:0;">' + tags + '</div>' : '',
                '  <div style="margin-top:auto; padding-top:8px; border-top:1px solid var(--card-border); display:flex; justify-content:flex-end;">',
                '    <a class="companion-btn" href="/diary/detail?uuid=' + encodeURIComponent(m.log_uuid) + '">📖 打开这篇日记</a>',
                '  </div>',
                '</div>'
            ].join('');
        }).join('') + '</div>';
    }

    function renderRelatedPhrases(phrases, matches) {
        if (!phrases || !phrases.length) return '';
        const titleByUuid = {};
        (matches || []).forEach((m) => {
            if (m && m.log_uuid) titleByUuid[m.log_uuid] = m.title || (m.incident_date || '').slice(0, 10) || '对应日记';
        });
        return '<h3 class="companion-section-title" style="margin-top:22px;">✨ 以上日记里的好词好句</h3>' +
            '<p class="companion-meta-text" style="margin:-6px 0 10px 0;">来自上方命中日记的摘录与润色示范，点卡片可打开原日记</p>' +
            '<div class="companion-phrase-grid">' +
            phrases.map((p) => {
                const isOriginal = p.source_type === 'child_original';
                const rolePill = isOriginal
                    ? '<span class="companion-pill companion-pill-blue">✍️ 我的原句</span>'
                    : '<span class="companion-pill companion-pill-green">💡 ' + DC.escapeHtml(companionName) + '示范</span>';
                const catPill = p.category ? '<span class="companion-hit-pill">' + DC.escapeHtml(p.category) + '</span>' : '';
                const srcTitle = titleByUuid[p.log_uuid] || '对应日记';
                return [
                    '<div class="companion-phrase-card is-clickable" data-log-uuid="' + DC.escapeHtml(p.log_uuid) + '" role="link" tabindex="0">',
                    '  <div class="companion-phrase-meta" style="justify-content:space-between;">',
                    '    <div style="display:flex; flex-wrap:wrap; gap:6px; align-items:center;">' + rolePill + catPill + '</div>',
                    '    <button type="button" class="companion-btn js-copy-rel-phrase" data-phrase="' + DC.escapeHtml(p.phrase) + '" style="height:26px; padding:0 9px; font-size:0.74rem;">📋 复制</button>',
                    '  </div>',
                    '  <div class="companion-phrase-text" style="font-size:0.94rem;">“' + DC.escapeHtml(p.phrase) + '”</div>',
                    p.explanation ? '  <div class="companion-meta-text">' + DC.escapeHtml(p.explanation) + '</div>' : '',
                    '  <div class="companion-phrase-src">📖 出自《' + DC.escapeHtml(srcTitle) + '》 · 点击看原日记 ›</div>',
                    '</div>'
                ].join('');
            }).join('') + '</div>';
    }

    function bindResultCardEvents() {
        resultMount.querySelectorAll('.js-copy-rel-phrase').forEach((btn) => {
            btn.addEventListener('click', (e) => {
                e.stopPropagation();
                copyPhraseWithBubble(btn.getAttribute('data-phrase') || '');
            });
        });
        resultMount.querySelectorAll('[data-log-uuid]').forEach((card) => {
            const goDetail = () => {
                const uuid = card.getAttribute('data-log-uuid');
                if (uuid) window.location.href = '/diary/detail?uuid=' + encodeURIComponent(uuid);
            };
            card.addEventListener('click', (e) => {
                if (e.target && e.target.closest('a, button')) return;
                goDetail();
            });
            card.addEventListener('keydown', (e) => {
                if ((e.key === 'Enter' || e.key === ' ') && e.target === card) {
                    e.preventDefault();
                    goDetail();
                }
            });
        });
    }

    function paintResult(tabKey, html) {
        cachedHtmlByTab[tabKey] = html;
        if (activeTab === tabKey) {
            resultMount.innerHTML = html;
            bindResultCardEvents();
        }
    }

    function switchTab(nextTab) {
        activeTab = nextTab;
        document.querySelectorAll('.mat-mode-tab').forEach((btn) => {
            const on = btn.getAttribute('data-tab') === nextTab;
            btn.classList.toggle('active', on);
            btn.setAttribute('aria-selected', on ? 'true' : 'false');
        });
        if (tagsPaneEl) tagsPaneEl.style.display = nextTab === 'tags' ? 'flex' : 'none';
        if (kwPaneEl) kwPaneEl.style.display = nextTab === 'keyword' ? 'flex' : 'none';
        if (promptPaneEl) promptPaneEl.style.display = nextTab === 'prompt' ? 'flex' : 'none';
        if (cachedHtmlByTab[nextTab]) {
            paintResult(nextTab, cachedHtmlByTab[nextTab]);
        } else {
            const tip = nextTab === 'tags'
                ? '点选上面的标签，或者点「全部标签」按分类/拼音秒定位哦～'
                : (nextTab === 'keyword' ? '输入关键词就能快速查找，没来得及整理的最新日记原文也能直接搜到！' : '把你想找的素材需求告诉' + companionName + '，它会帮你挑出最贴题的素材并理好提纲～');
            resultMount.innerHTML = '<div class="companion-card"><div class="companion-empty-state">' + DC.escapeHtml(tip) + '</div></div>';
        }
        syncActionButtons();
    }

    async function executeSearch(kind, payload, bubbleStartText, opts) {
        const silent = !!(opts && opts.silentBubble);
        if (isSearching) return;
        isSearching = true;
        syncActionButtons();
        const startedAt = window.performance ? performance.now() : Date.now();
        if (!silent) showSearchBubble(kind === 'prompt' ? 'deep' : 'local', bubbleStartText, true, 0);
        try {
            const res = await DC.apiFetch('/api/ai/materials/search', {
                method: 'POST',
                headers: { 'Content-Type': 'application/json' },
                body: JSON.stringify(payload)
            });
            const elapsedMs = Math.max(1, Math.round((window.performance ? performance.now() : Date.now()) - startedAt));
            if (!res.ok) {
                const err = await res.json().catch(() => ({}));
                paintResult(kind, '<div class="companion-card"><div class="companion-empty-state">' + DC.escapeHtml(err.detail || '暂时无法检索，请稍后重试。') + '</div></div>');
                if (!silent) showSearchBubble('error', '查询未成功（耗时 ' + formatDurationLabel(elapsedMs) + '）', false, 3500);
                return;
            }
            const data = await res.json();
            if (data.facets && tagCtrl) tagCtrl.setFacets(data.facets);
            if (typeof data.host_online === 'boolean') {
                deepAvailable = !!data.ai_search_available;
                applyHostStatus({ enabled: companionEnabled, companion_name: data.companion_name, ai_search_available: deepAvailable, host_online: data.host_online, host_loaded: data.host_loaded, ai_unavailable_hint: data.degraded ? data.degraded_message : '' });
            }
            const banner = data.degraded && data.degraded_message ? '<div class="companion-degraded-banner">💤 ' + DC.escapeHtml(data.degraded_message) + '</div>' : '';
            paintResult(kind, renderModeBadge(data) + banner + renderOutlineCard(data) + renderMatchesGrid(data) + renderRelatedPhrases(data.related_phrases || [], data.matches || []));
            if (!silent) {
                const cnt = (data.matches || []).length;
                const rawCnt = Number(data.raw_match_count || 0);
                const prefix = kind === 'prompt' ? (data.search_mode === 'ai' ? '深度精选完成' : '词库回退完成') : (kind === 'tags' ? '标签筛选完成' : '关键词速查完成');
                const tail = rawCnt > 0 ? '（含 ' + rawCnt + ' 篇原文命中）' : '';
                showSearchBubble(data.search_mode === 'ai' ? 'deep' : 'local', prefix + ' · 耗时 ' + formatDurationLabel(elapsedMs) + ' · 找到 ' + cnt + ' 篇' + tail, false, 4000);
            }
        } catch (e) {
            const elapsedMs = Math.max(1, Math.round((window.performance ? performance.now() : Date.now()) - startedAt));
            paintResult(kind, '<div class="companion-card"><div class="companion-empty-state">网络有点忙，请稍后重试。</div></div>');
            if (!silent) showSearchBubble('error', '查询未成功（耗时 ' + formatDurationLabel(elapsedMs) + '）', false, 3500);
        } finally {
            isSearching = false;
            syncActionButtons();
        }
    }

    const tagCtrl = window.DinoMaterialTags && window.DinoMaterialTags.createTagController({
        paneEl: tagsPaneEl,
        onSelectionChange: (sel) => {
            const hasSel = tagCtrl && tagCtrl.hasAnySelected();
            executeSearch('tags', Object.assign({ search_kind: 'tags', limit: 24, include_facets: true }, sel), hasSel ? '正在按所选标签快速筛选...' : '正在加载全部标签素材...');
        }
    });

    async function loadInitialFacets() {
        tagCtrl && tagCtrl.setLoading(true);
        try {
            const res = await DC.apiFetch('/api/ai/materials/facets', { method: 'POST', headers: { 'Content-Type': 'application/json' }, body: JSON.stringify({ max_keywords: 500 }) });
            if (res.ok && tagCtrl) {
                const f = await res.json();
                tagCtrl.setFacets(f);
                if (f.total_materials > 0) {
                    executeSearch('tags', { search_kind: 'tags', limit: 24, include_facets: false }, '', { silentBubble: true });
                } else {
                    paintResult('tags', '<div class="companion-card"><div class="companion-empty-state">点选上面的标签，或者切到「🔎 搜关键词」直接查找日记原文哦～</div></div>');
                }
            } else {
                tagCtrl && tagCtrl.setLoading(false);
                paintResult('tags', '<div class="companion-card"><div class="companion-empty-state">点选上面的标签，或者点「全部标签」按分类/拼音秒定位哦～</div></div>');
            }
        } catch (err) {
            console.warn('加载动态标签失败', err);
            tagCtrl && tagCtrl.setLoading(false);
            paintResult('tags', '<div class="companion-card"><div class="companion-empty-state">标签加载失败，请稍后刷新重试。</div></div>');
        }
    }

    function runKeywordSearch() {
        const q = (kwInput && kwInput.value || '').trim();
        if (!q) { showSearchBubble('info', '先输入关键词再搜索吧～', false, 2200); kwInput && kwInput.focus(); return; }
        executeSearch('keyword', { search_kind: 'keyword', query: q, limit: 24, include_raw_logs: true }, '正在通过关键词快速查询...');
    }

    function runPromptSearch() {
        const q = (promptInput && promptInput.value || '').trim();
        if (!q) { showSearchBubble('info', '先描述一下你的需求吧～', false, 2200); promptInput && promptInput.focus(); return; }
        if (!deepAvailable) { showSearchBubble('info', unavailableHint || '当前暂不可用深度精选', false, 2500); return; }
        executeSearch('prompt', { search_kind: 'prompt', query: q, limit: 8 }, '正在请' + companionName + '深度分析查询...');
    }

    function bindEvents() {
        document.querySelectorAll('.mat-mode-tab').forEach((btn) => btn.addEventListener('click', () => switchTab(btn.getAttribute('data-tab'))));
        document.querySelectorAll('[data-jump-tab]').forEach((btn) => btn.addEventListener('click', () => switchTab(btn.getAttribute('data-jump-tab'))));
        if (hostStatusBtn) hostStatusBtn.addEventListener('click', () => refreshHostStatus(true, true));
        if (kwBtn) kwBtn.addEventListener('click', runKeywordSearch);
        if (kwInput) {
            kwInput.addEventListener('input', syncClearButtons);
            kwInput.addEventListener('keydown', (e) => { if (e.key === 'Enter') runKeywordSearch(); });
        }
        if (kwClearBtn) {
            kwClearBtn.addEventListener('click', () => {
                if (kwInput) { kwInput.value = ''; kwInput.focus(); }
                syncClearButtons();
            });
        }
        document.querySelectorAll('#materialKeywordChips .companion-chip').forEach((c) => c.addEventListener('click', () => {
            if (kwInput) kwInput.value = c.getAttribute('data-kw') || '';
            syncClearButtons();
            runKeywordSearch();
        }));
        if (promptBtn) promptBtn.addEventListener('click', runPromptSearch);
        if (promptInput) promptInput.addEventListener('input', syncClearButtons);
        if (promptClearBtn) {
            promptClearBtn.addEventListener('click', () => {
                if (promptInput) { promptInput.value = ''; promptInput.focus(); }
                syncClearButtons();
            });
        }
        document.querySelectorAll('#materialPromptChips .companion-chip').forEach((c) => c.addEventListener('click', () => {
            if (promptInput) { promptInput.value = c.getAttribute('data-prompt') || ''; syncClearButtons(); }
        }));
    }

    bindEvents();
    syncClearButtons();
    refreshHostStatus(false, false);
    loadInitialFacets();
})();
