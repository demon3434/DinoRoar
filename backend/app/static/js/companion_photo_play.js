/**
 * 孩子端 Web 看图互动底座（操作方式 A + 异步多花样排队 + 停止保旧 + 单花样独立风格记忆）。
 * UI 切片渲染委托给 companion_photo_play_ui.js；严格遵守无原生弹窗、防拖拽误触与 LIFO Escape。
 */
(function () {
    const DC = window.DinoCompanion;
    if (!DC) return;

    const MODE_SPECS = [
        { code: 'voice', label: '💬 配台词' },
        { code: 'detective', label: '🔍 大侦探' },
        { code: 'encyclopedia', label: '🏛️ 图鉴卡' },
        { code: 'mini_story', label: '📖 3句小番外' }
    ];
    const ACTIVE_STATUSES = { pending: true, running: true, sleeping: true };

    let currentAttUuid = null;
    let currentCompanionName = '小恐龙';
    let currentCompanionEnabled = false;
    let currentHasHistory = false;
    let lbExpanded = false;
    let lbSelectedMode = null;
    let lbCachedMap = {};
    let lbTasksMap = {};
    let lbDraftChoices = {};
    let lbLocalStartMs = {};
    let lbQuotaBlock = null;
    let lbHint = '';
    let lbIsUnreadable = false;
    let lbReactionReply = '';
    let pollTimer = null;
    let tickTimer = null;

    function getAuthToken() {
        return localStorage.getItem('dinoroar_token') || localStorage.getItem('token') || '';
    }

    function buildPhotoUrl(attUuid) {
        return '/api/attachments/download/' + encodeURIComponent(attUuid) + '?token=' + encodeURIComponent(getAuthToken());
    }

    function getAliveImageMap() {
        const map = {};
        (window.__currentDiaryAttachments || []).forEach((att) => {
            if (att && att.uuid && String(att.mime_type || '').startsWith('image/')) map[att.uuid] = att;
        });
        return map;
    }

    function getActiveTasks() {
        return Object.keys(lbTasksMap)
            .map((k) => lbTasksMap[k])
            .filter((t) => t && ACTIVE_STATUSES[t.status]);
    }

    function stopTimers() {
        if (pollTimer) { clearTimeout(pollTimer); pollTimer = null; }
        if (tickTimer) { clearInterval(tickTimer); tickTimer = null; }
    }

    function scheduleTimersIfNeeded() {
        const active = getActiveTasks();
        if (!currentAttUuid || active.length === 0) {
            stopTimers();
            return;
        }
        if (!tickTimer) {
            tickTimer = setInterval(() => {
                if (lbExpanded && getActiveTasks().length > 0) renderLightboxOverlay();
            }, 1000);
        }
        if (!pollTimer) {
            pollTimer = setTimeout(async () => {
                pollTimer = null;
                await fetchCachedPlaysForCurrent();
            }, 2500);
        }
    }

    function getModePreferenceChoice(mode) {
        const cached = lbCachedMap[mode];
        if (cached && cached.preferred_template_mode === 'fixed' && cached.preferred_template_id) {
            return { mode: 'fixed', templateId: Number(cached.preferred_template_id) };
        }
        return lbDraftChoices[mode] || { mode: 'random', templateId: null };
    }

    function renderDiaryStrip(photoPlays, companionName, enabled) {
        currentCompanionName = companionName || currentCompanionName;
        currentCompanionEnabled = !!enabled;
        const aliveMap = getAliveImageMap();
        const valid = (photoPlays || []).filter((p) => p && p.attachment_uuid && aliveMap[p.attachment_uuid]);
        if (!valid.length) return '';

        return (
            '<div class="photo-play-strip">' +
            valid.map((p, pIdx) => {
                const att = aliveMap[p.attachment_uuid];
                const imgUrl = buildPhotoUrl(p.attachment_uuid);
                const reacts = (p.reactions || []).map((r, rIdx) => (
                    '<button type="button" class="photo-play-react-btn" data-pidx="' + pIdx + '" data-ridx="' + rIdx + '" ' +
                    'data-reply="' + DC.escapeHtml(r.reply || '') + '">' + DC.escapeHtml(r.label || '') + '</button>'
                )).join('');
                return (
                    '<div class="photo-play-polaroid" data-att="' + DC.escapeHtml(p.attachment_uuid) + '">' +
                    '  <div class="photo-play-polaroid-top">' +
                    '    <img class="photo-play-thumb" src="' + imgUrl + '" alt="' + DC.escapeHtml(p.headline || '照片') + '" ' +
                    '         data-att-uuid="' + DC.escapeHtml(p.attachment_uuid) + '" data-att-title="' + DC.escapeHtml(att.title || att.file_name || '照片预览') + '" />' +
                    '    <div class="photo-play-body">' +
                    '      <div><span class="companion-pill">' + DC.escapeHtml(p.lens_label || '脑洞小剧场') + '</span></div>' +
                    (p.headline ? '      <div class="photo-play-headline">' + DC.escapeHtml(p.headline) + '</div>' : '') +
                    '      <div class="photo-play-bubble">' + DC.escapeHtml(p.bubble || '') + '</div>' +
                    '    </div>' +
                    '  </div>' +
                    '  <div class="photo-play-footer">' +
                    '    <div class="photo-play-reactions">' + reacts + '</div>' +
                    '    <button type="button" class="photo-play-more-link" data-att-uuid="' + DC.escapeHtml(p.attachment_uuid) + '" data-att-title="' + DC.escapeHtml(att.title || att.file_name || '照片预览') + '">大图玩更多 →</button>' +
                    '  </div>' +
                    '  <div class="photo-play-react-reply" data-reply-box="' + pIdx + '" style="display:none;"></div>' +
                    '</div>'
                );
            }).join('') +
            '</div>'
        );
    }

    function bindDiaryStripEvents(container) {
        if (!container) return;
        container.querySelectorAll('.photo-play-react-btn').forEach((btn) => {
            btn.addEventListener('click', () => {
                const pidx = btn.getAttribute('data-pidx');
                const reply = btn.getAttribute('data-reply') || '';
                const parent = btn.closest('.photo-play-polaroid');
                if (!parent) return;
                parent.querySelectorAll('.photo-play-react-btn').forEach((b) => b.classList.remove('is-selected'));
                btn.classList.add('is-selected');
                const box = parent.querySelector('[data-reply-box="' + pidx + '"]');
                if (box) { box.textContent = '🦕 ' + currentCompanionName + '：' + reply; box.style.display = 'block'; }
            });
        });
        container.querySelectorAll('[data-att-uuid]').forEach((el) => {
            el.addEventListener('click', () => {
                openPhotoLightbox(el.getAttribute('data-att-uuid'), buildPhotoUrl(el.getAttribute('data-att-uuid')), el.getAttribute('data-att-title') || '照片预览');
            });
        });
    }

    function openStylePickerForMode(mode, isRefreshAction) {
        const SP = window.DinoStylePicker;
        if (!SP) return;
        SP.openStylePickerModal({
            currentChoice: getModePreferenceChoice(mode),
            hideReset: true,
            onPick: (picked) => {
                const norm = (picked && picked.mode === 'fixed' && picked.templateId)
                    ? { mode: 'fixed', templateId: Number(picked.templateId) }
                    : { mode: 'random', templateId: null };
                lbDraftChoices[mode] = norm;
                if (isRefreshAction) {
                    enqueuePlayMode(mode, true, norm.mode, norm.templateId);
                } else {
                    renderLightboxOverlay();
                }
            }
        });
    }

    function renderLightboxOverlay() {
        const host = document.getElementById('lightboxPhotoPlayHost');
        const UI = window.DinoPhotoPlayUI;
        if (!host || !UI) return;
        const unlockedCount = Object.keys(lbCachedMap).length;
        const activeTasks = getActiveTasks();
        if (!currentAttUuid || (!currentCompanionEnabled && unlockedCount === 0 && activeTasks.length === 0)) {
            host.innerHTML = '';
            return;
        }
        const queueSuffix = activeTasks.length > 0 ? ' · ' + activeTasks.length + ' 个排队中' : '';
        const headerText = lbExpanded
            ? '🦕 逗一逗' + currentCompanionName + queueSuffix
            : '✨ 逗一逗' + currentCompanionName + '（' + unlockedCount + '/4 已解锁' + queueSuffix + '）';
        const showStopAll = activeTasks.length >= 2;
        const SP = window.DinoStylePicker;
        const canSwitch = !!(currentCompanionEnabled && SP && SP.canShowSwitch());

        let bodyHtml = '';
        if (lbExpanded) {
            const modesHtml = MODE_SPECS.map((m) => {
                const hasCache = !!lbCachedMap[m.code];
                const t = lbTasksMap[m.code];
                let badge = hasCache ? ' ✓' : '';
                if (t && ACTIVE_STATUSES[t.status]) badge = t.status === 'sleeping' ? ' 🌙' : ' ⏳';
                const cls = 'lb-play-mode-btn' + (lbSelectedMode === m.code ? ' active' : '');
                return '<button type="button" class="' + cls + '" data-mode="' + m.code + '">' + DC.escapeHtml(m.label + badge) + '</button>';
            }).join('');

            let detailHtml = '';
            if (lbQuotaBlock && lbQuotaBlock.quota_exceeded) {
                detailHtml += UI.buildQuotaBlockHtml(lbQuotaBlock);
            }
            if (lbSelectedMode) {
                const selTask = lbTasksMap[lbSelectedMode];
                const selItem = lbCachedMap[lbSelectedMode];
                const isActive = !!(selTask && ACTIVE_STATUSES[selTask.status]);
                if (isActive) {
                    detailHtml += UI.buildWaitingBarHtml({
                        task: selTask, companionName: currentCompanionName,
                        localStartMs: lbLocalStartMs[lbSelectedMode], compact: !!selItem
                    });
                } else if (selTask && selTask.status === 'unreadable' && !selItem) {
                    detailHtml += '<div class="lb-play-hint is-unreadable">' + DC.escapeHtml(selTask.result_message || (currentCompanionName + '揉揉眼睛，这张没看清～')) + '</div>';
                } else if (selTask && selTask.status === 'failed' && !selItem) {
                    detailHtml += '<div class="lb-play-hint">' + DC.escapeHtml(selTask.result_message || (currentCompanionName + '刚才走神了，再点一次试试吧')) + '</div>';
                }
                if (lbHint) {
                    detailHtml += '<div class="lb-play-hint' + (lbIsUnreadable ? ' is-unreadable' : '') + '">' + DC.escapeHtml(lbHint) + '</div>';
                }
                if (selItem) {
                    detailHtml += UI.buildResultCardHtml({
                        item: selItem, companionName: currentCompanionName, reactionReply: lbReactionReply,
                        canTrigger: currentCompanionEnabled, canSwitchStyle: canSwitch, isBusyMode: isActive
                    });
                } else if (!isActive) {
                    detailHtml += UI.buildReadyCardHtml({
                        mode: lbSelectedMode, companionName: currentCompanionName,
                        draftChoice: lbDraftChoices[lbSelectedMode] || { mode: 'random', templateId: null },
                        canTrigger: currentCompanionEnabled, canSwitchStyle: canSwitch
                    });
                }
            }
            bodyHtml = '<div class="lb-play-modes">' + modesHtml + '</div>' + detailHtml;
        }

        host.innerHTML =
            '<div class="lb-play-card" id="lbPlayCardInner">' +
            '  <div class="lb-play-bar" id="lbPlayToggleBar">' +
            '    <span>' + DC.escapeHtml(headerText) + '</span>' +
            '    <div class="lb-play-bar-right">' +
            (showStopAll ? '<button type="button" class="lb-play-stop-btn" id="lbStopAllBtn">⏹ 全部停止</button>' : '') +
            '      <span style="font-size:0.78rem; color:#cbd5e1;">' + (lbExpanded ? '收起 ▾' : '展开 ▴') + '</span>' +
            '    </div>' +
            '  </div>' + bodyHtml +
            '</div>';

        const cardInner = document.getElementById('lbPlayCardInner');
        if (cardInner) ['mousedown', 'click', 'wheel'].forEach((evt) => cardInner.addEventListener(evt, (e) => e.stopPropagation()));
        const toggleBar = document.getElementById('lbPlayToggleBar');
        if (toggleBar) toggleBar.addEventListener('click', () => { lbExpanded = !lbExpanded; renderLightboxOverlay(); });
        const stopAllBtn = document.getElementById('lbStopAllBtn');
        if (stopAllBtn) stopAllBtn.addEventListener('click', (e) => { e.stopPropagation(); cancelAllTasksForCurrentPhoto(); });

        host.querySelectorAll('.lb-play-mode-btn').forEach((btn) => {
            btn.addEventListener('click', () => {
                lbSelectedMode = btn.getAttribute('data-mode');
                lbReactionReply = ''; lbHint = ''; lbIsUnreadable = false; lbQuotaBlock = null;
                renderLightboxOverlay();
            });
        });
        const rStyleBtn = document.getElementById('lbReadyStyleBtn');
        if (rStyleBtn && lbSelectedMode) rStyleBtn.addEventListener('click', () => openStylePickerForMode(lbSelectedMode, false));
        const rSummonBtn = document.getElementById('lbReadySummonBtn');
        if (rSummonBtn && lbSelectedMode) {
            rSummonBtn.addEventListener('click', () => {
                const c = lbDraftChoices[lbSelectedMode] || { mode: 'random', templateId: null };
                enqueuePlayMode(lbSelectedMode, false, c.mode, c.templateId);
            });
        }
        const refreshBtn = document.getElementById('lbPlayRefreshBtn');
        if (refreshBtn && lbSelectedMode) {
            refreshBtn.addEventListener('click', () => enqueuePlayMode(lbSelectedMode, true, 'default', null));
        }
        const styleBtn = document.getElementById('lbPlayStyleToggleBtn');
        if (styleBtn && lbSelectedMode) styleBtn.addEventListener('click', () => openStylePickerForMode(lbSelectedMode, true));
        host.querySelectorAll('[data-stop-mode]').forEach((btn) => {
            btn.addEventListener('click', () => cancelModeTask(btn.getAttribute('data-stop-mode')));
        });
        host.querySelectorAll('[data-cancel-log]').forEach((btn) => {
            btn.addEventListener('click', () => cancelLogTasks(btn.getAttribute('data-cancel-log')));
        });
        host.querySelectorAll('[data-writer-badge="1"]').forEach((el) => {
            el.addEventListener('click', () => {
                if (!SP || !lbSelectedMode || !lbCachedMap[lbSelectedMode]) return;
                SP.openWriterMiniModal(lbCachedMap[lbSelectedMode], {
                    canSwitch: canSwitch,
                    onSwitchClick: () => openStylePickerForMode(lbSelectedMode, true)
                });
            });
        });
        host.querySelectorAll('.lb-react-btn').forEach((btn) => {
            btn.addEventListener('click', () => { lbReactionReply = btn.getAttribute('data-reply') || ''; renderLightboxOverlay(); });
        });
    }

    async function fetchCachedPlaysForCurrent() {
        if (!currentAttUuid) return;
        const reqUuid = currentAttUuid;
        try {
            const res = await DC.apiFetch('/api/ai/photos/' + encodeURIComponent(reqUuid) + '/plays');
            if (!res.ok || currentAttUuid !== reqUuid) return;
            const data = await res.json();
            currentCompanionName = data.companion_name || currentCompanionName;
            const nextItems = {};
            (data.items || []).forEach((it) => { nextItems[it.play_mode] = it; });
            lbCachedMap = nextItems;

            const nextTasks = {};
            const readNotifIds = [];
            (data.tasks || []).forEach((t) => {
                nextTasks[t.play_mode] = t;
                if (t.status === 'completed' && t.notification_id) readNotifIds.push(t.notification_id);
                if (ACTIVE_STATUSES[t.status] && !lbLocalStartMs[t.play_mode]) lbLocalStartMs[t.play_mode] = Date.now();
                if (!ACTIVE_STATUSES[t.status]) delete lbLocalStartMs[t.play_mode];
            });
            lbTasksMap = nextTasks;

            // 前台停留在大图时命中完成即静默已读，不重复打扰
            if (readNotifIds.length) {
                DC.markNotificationsRead(readNotifIds).then(() => DC.refreshNavBadge && DC.refreshNavBadge());
            }
            renderLightboxOverlay();
            scheduleTimersIfNeeded();
        } catch (err) {
            console.warn('读取单图互动缓存失败', err);
        }
    }

    async function enqueuePlayMode(mode, forceRefresh, templateMode, templateId) {
        if (!currentAttUuid || !mode) return;
        if (!currentCompanionEnabled) {
            lbHint = '当前账号为只读存档模式，可查看已解锁花样';
            renderLightboxOverlay();
            return;
        }
        lbHint = ''; lbIsUnreadable = false; lbQuotaBlock = null;
        try {
            const res = await DC.apiFetch('/api/ai/photos/' + encodeURIComponent(currentAttUuid) + '/play', {
                method: 'POST',
                headers: { 'Content-Type': 'application/json' },
                body: JSON.stringify({
                    play_mode: mode,
                    force_refresh: !!forceRefresh,
                    template_mode: templateMode || 'default',
                    template_id: (templateMode === 'fixed' && templateId) ? Number(templateId) : null
                })
            });
            const data = await res.json();
            currentCompanionName = data.companion_name || currentCompanionName;
            if (data.quota_exceeded) {
                lbQuotaBlock = data;
            } else if (data.cached && data.item) {
                lbCachedMap[data.item.play_mode] = data.item;
            } else if (data.queued) {
                lbLocalStartMs[mode] = Date.now();
                lbTasksMap[mode] = { task_id: data.task_id, play_mode: mode, status: data.task_status || 'pending', result_message: '' };
                window.showToast && window.showToast(data.message || '已排上队啦！', 'info');
            } else if (!data.ok) {
                lbHint = data.message || (currentCompanionName + '正在打盹，稍后再试吧');
            }
        } catch (err) {
            lbHint = '网络有点忙，稍后再来逗' + currentCompanionName + '吧';
        }
        renderLightboxOverlay();
        scheduleTimersIfNeeded();
    }

    async function cancelModeTask(mode) {
        if (!currentAttUuid || !mode) return;
        try {
            const res = await DC.apiFetch('/api/ai/photos/' + encodeURIComponent(currentAttUuid) + '/play-tasks/' + encodeURIComponent(mode), { method: 'DELETE' });
            const data = await res.json();
            delete lbTasksMap[mode];
            delete lbLocalStartMs[mode];
            window.showToast && window.showToast(data.message || '已停止排队', 'success');
            renderLightboxOverlay();
            scheduleTimersIfNeeded();
        } catch (err) {
            window.showToast && window.showToast('停止失败，请稍后重试', 'error');
        }
    }

    async function cancelAllTasksForCurrentPhoto() {
        if (!currentAttUuid) return;
        try {
            const res = await DC.apiFetch('/api/ai/photos/' + encodeURIComponent(currentAttUuid) + '/play-tasks', { method: 'DELETE' });
            const data = await res.json();
            lbTasksMap = {}; lbLocalStartMs = {};
            window.showToast && window.showToast(data.message || '已全部停止', 'success');
            renderLightboxOverlay();
            scheduleTimersIfNeeded();
        } catch (err) {
            window.showToast && window.showToast('停止失败，请稍后重试', 'error');
        }
    }

    async function cancelLogTasks(logUuid) {
        if (!logUuid) return;
        try {
            const res = await DC.apiFetch('/api/ai/photos/logs/' + encodeURIComponent(logUuid) + '/play-tasks', { method: 'DELETE' });
            const data = await res.json();
            if (lbQuotaBlock && Array.isArray(lbQuotaBlock.queued_logs)) {
                lbQuotaBlock.queued_logs = lbQuotaBlock.queued_logs.filter((it) => it.log_uuid !== logUuid);
                lbQuotaBlock.active_queued_log_count = data.active_queued_log_count;
                if (lbQuotaBlock.queued_logs.length < (lbQuotaBlock.max_queued_photo_play_logs || 5)) {
                    lbQuotaBlock = null;
                }
            }
            window.showToast && window.showToast(data.message || '已释放排队名额', 'success');
            renderLightboxOverlay();
        } catch (err) {
            window.showToast && window.showToast('停止失败，请稍后重试', 'error');
        }
    }

    function openPhotoLightbox(attUuid, imageUrl, title, initialPlayMode) {
        stopTimers();
        currentAttUuid = attUuid || null;
        lbExpanded = !!initialPlayMode;
        lbSelectedMode = initialPlayMode || null;
        lbCachedMap = {}; lbTasksMap = {}; lbDraftChoices = {}; lbLocalStartMs = {};
        lbQuotaBlock = null; lbHint = ''; lbIsUnreadable = false; lbReactionReply = '';
        if (typeof openLightbox === 'function') {
            openLightbox(imageUrl, title || '照片预览', () => {
                stopTimers();
                currentAttUuid = null;
                renderLightboxOverlay();
            });
        }
        renderLightboxOverlay();
        if (currentAttUuid && (currentCompanionEnabled || currentHasHistory)) {
            fetchCachedPlaysForCurrent();
        }
    }

    window.DinoPhotoPlay = {
        setCompanionMeta: function (name, enabled, hasHistory) {
            if (name) currentCompanionName = name;
            currentCompanionEnabled = !!enabled;
            currentHasHistory = !!hasHistory;
        },
        renderDiaryStrip,
        bindDiaryStripEvents,
        openPhotoLightbox
    };

    if (typeof initLightboxEvents === 'function') initLightboxEvents();
})();
