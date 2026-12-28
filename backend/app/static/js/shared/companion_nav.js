/**
 * 孩子端写作伙伴公共导航与提醒弹窗底座
 * 提供状态探测、未读角标、自定义提醒弹窗（双事件防误触 + Escape 逐层关闭）与公共工具函数
 */
(function () {
    let cachedStatus = null;
    let statusPromise = null;
    let modalMouseDownOnBackdrop = false;

    function getToken() {
        return localStorage.getItem('token') || localStorage.getItem('dinoroar_token') || '';
    }

    function escapeHtml(raw) {
        return String(raw === null || raw === undefined ? '' : raw)
            .replace(/&/g, '&amp;')
            .replace(/</g, '&lt;')
            .replace(/>/g, '&gt;')
            .replace(/"/g, '&quot;')
            .replace(/'/g, '&#39;');
    }

    function gradeLabel(grade) {
        const map = {
            TREASURE: { text: '💎 宝藏素材', cls: 'companion-grade-treasure' },
            GOOD: { text: '🌟 优质素材', cls: 'companion-grade-good' },
            DAILY: { text: '📝 日常记录', cls: 'companion-grade-daily' },
            BRIEF: { text: '🌱 简短小记', cls: 'companion-grade-brief' }
        };
        return map[grade] || map.DAILY;
    }

    async function apiFetch(url, options) {
        const authToken = getToken();
        const opts = Object.assign({}, options || {});
        opts.headers = Object.assign(
            { 'Authorization': 'Bearer ' + authToken },
            opts.headers || {}
        );
        return fetch(url, opts);
    }

    function updateNavVisibility(status) {
        const notifEl = document.getElementById('menu-companion-notif-tab');
        const notifTextEl = document.getElementById('companionNotifNavText');
        const badgeEl = document.getElementById('companionNotifBadge');

        const count = Number(status && status.unread_notification_count || 0);
        // 素材淘金与好词好句本常驻显示；提醒入口在启用中或仍有未读历史提醒时展示
        const showNotif = !!(status && status.enabled) || count > 0;
        if (notifEl) notifEl.style.display = showNotif ? '' : 'none';
        if (notifTextEl && status && status.companion_name) {
            notifTextEl.textContent = status.companion_name + '的提醒';
        }
        if (badgeEl) {
            badgeEl.textContent = count > 99 ? '99+' : String(count);
            badgeEl.style.display = showNotif && count > 0 ? 'inline-flex' : 'none';
        }
    }

    async function fetchStatus(forceRefresh) {
        if (!getToken()) return null;
        if (!forceRefresh && cachedStatus) return cachedStatus;
        if (!forceRefresh && statusPromise) return statusPromise;
        statusPromise = (async () => {
            try {
                const url = forceRefresh ? '/api/ai/status?refresh_host=true' : '/api/ai/status';
                const res = await apiFetch(url);
                if (!res.ok) return null;
                cachedStatus = await res.json();
                updateNavVisibility(cachedStatus);
                return cachedStatus;
            } catch (err) {
                console.warn('获取伙伴状态失败', err);
                return null;
            } finally {
                statusPromise = null;
            }
        })();
        return statusPromise;
    }

    async function refreshNavBadge() {
        return fetchStatus(true);
    }

    function isConfirmModalOpen() {
        const confirmModal = document.getElementById('confirmModal');
        return !!(confirmModal && confirmModal.style.display && confirmModal.style.display !== 'none');
    }

    function onGlobalKeyDown(e) {
        if (e.key !== 'Escape') return;
        // 遵守 LIFO 逐层关闭：若顶层确认框已打开，交由确认框优先处理
        if (isConfirmModalOpen()) return;
        const modal = document.getElementById('companionNotifModal');
        if (modal && modal.style.display === 'flex') {
            closeNotifModal();
        }
    }

    function ensureNotifModal() {
        let modal = document.getElementById('companionNotifModal');
        if (modal) return modal;

        modal = document.createElement('div');
        modal.id = 'companionNotifModal';
        modal.className = 'companion-modal-backdrop';
        modal.innerHTML = [
            '<div class="companion-modal-dialog" role="dialog" aria-modal="true" aria-labelledby="companionNotifModalTitle">',
            '  <div class="companion-modal-head">',
            '    <h3 id="companionNotifModalTitle" style="margin:0; font-size:1.05rem; font-weight:800;">🔔 伙伴提醒</h3>',
            '    <div style="display:flex; gap:8px; align-items:center;">',
            '      <button type="button" id="companionNotifMarkAllBtn" class="companion-btn companion-btn-ghost" style="height:32px; font-size:0.78rem;">全部标为已读</button>',
            '      <button type="button" id="companionNotifCloseBtn" class="companion-btn" style="height:32px; width:32px; padding:0;">✕</button>',
            '    </div>',
            '  </div>',
            '  <div id="companionNotifModalBody" class="companion-modal-body"></div>',
            '</div>'
        ].join('');
        document.body.appendChild(modal);

        // 双事件组合守卫：防止内部拖拽滑出到遮罩时误关闭
        modal.addEventListener('mousedown', (e) => {
            modalMouseDownOnBackdrop = (e.target === modal);
        });
        modal.addEventListener('click', (e) => {
            if (e.target === modal && modalMouseDownOnBackdrop) closeNotifModal();
            modalMouseDownOnBackdrop = false;
        });
        document.addEventListener('keydown', onGlobalKeyDown);

        document.getElementById('companionNotifCloseBtn').addEventListener('click', closeNotifModal);
        document.getElementById('companionNotifMarkAllBtn').addEventListener('click', markAllNotificationsRead);
        return modal;
    }

    function closeNotifModal() {
        const modal = document.getElementById('companionNotifModal');
        if (modal) modal.style.display = 'none';
    }

    async function markNotificationsRead(ids) {
        if (!ids || !ids.length) return;
        try {
            await apiFetch('/api/ai/notifications/ack', {
                method: 'POST',
                headers: { 'Content-Type': 'application/json' },
                body: JSON.stringify({ notification_ids: ids, mark_read: true })
            });
        } catch (err) {
            console.warn('标记提醒已读失败', err);
        }
    }

    let latestNotifIds = [];

    async function markAllNotificationsRead() {
        if (!latestNotifIds.length) {
            window.showToast && window.showToast('暂无未读提醒', 'info');
            return;
        }
        await markNotificationsRead(latestNotifIds);
        window.showToast && window.showToast('已全部标为已读', 'success');
        await refreshNavBadge();
        await loadNotifList();
    }

    async function loadNotifList() {
        const body = document.getElementById('companionNotifModalBody');
        const titleEl = document.getElementById('companionNotifModalTitle');
        if (!body) return;
        body.innerHTML = '<div class="companion-empty-state">正在翻看提醒小纸条...</div>';
        try {
            const res = await apiFetch('/api/ai/notifications?limit=30');
            if (!res.ok) {
                body.innerHTML = '<div class="companion-empty-state">暂时无法获取提醒，请稍后再试。</div>';
                return;
            }
            const data = await res.json();
            const name = data.companion_name || '小恐龙';
            if (titleEl) titleEl.textContent = '🔔 ' + name + '的提醒';
            const items = data.items || [];
            latestNotifIds = items.filter((it) => !it.is_read).map((it) => it.id);
            if (!items.length) {
                body.innerHTML = '<div class="companion-empty-state">还没有收到' + escapeHtml(name) + '的小纸条哦，写完一篇新日记再来瞧瞧吧！</div>';
                return;
            }
            body.innerHTML = items.map((item) => {
                const unreadCls = item.is_read ? '' : ' unread';
                const dot = item.is_read ? '已读' : '● 新提醒';
                return [
                    '<div class="companion-notif-item' + unreadCls + '" data-notif-id="' + escapeHtml(item.id) + '" data-log-uuid="' + escapeHtml(item.log_uuid) + '" data-photo-uuid="' + escapeHtml(item.attachment_uuid || '') + '" data-play-mode="' + escapeHtml(item.play_mode || '') + '" data-notif-type="' + escapeHtml(item.notif_type || 'diary_feedback') + '">',
                    '  <div style="display:flex; justify-content:space-between; gap:8px; align-items:center;">',
                    '    <strong style="font-size:0.9rem;">' + escapeHtml(item.title) + '</strong>',
                    '    <span class="companion-meta-text" style="white-space:nowrap;">' + escapeHtml(dot) + '</span>',
                    '  </div>',
                    '  <div style="font-size:0.84rem; margin-top:6px; line-height:1.5; color:var(--text-muted);">' + escapeHtml(item.preview_text) + '</div>',
                    '  <div class="companion-meta-text" style="margin-top:6px;">' + escapeHtml(item.created_at) + '</div>',
                    '</div>'
                ].join('');
            }).join('');

            body.querySelectorAll('.companion-notif-item').forEach((el) => {
                el.addEventListener('click', async () => {
                    const id = Number(el.getAttribute('data-notif-id'));
                    const logUuid = el.getAttribute('data-log-uuid');
                    const nType = el.getAttribute('data-notif-type') || 'diary_feedback';
                    const pUuid = el.getAttribute('data-photo-uuid') || '';
                    const pMode = el.getAttribute('data-play-mode') || '';
                    if (id) await markNotificationsRead([id]);
                    closeNotifModal();
                    if (logUuid) {
                        let url = '/diary/detail?uuid=' + encodeURIComponent(logUuid);
                        if (nType === 'photo_play' && pUuid) {
                            url += '&photo_uuid=' + encodeURIComponent(pUuid);
                            if (pMode) url += '&play_mode=' + encodeURIComponent(pMode);
                        }
                        window.location.href = url;
                    }
                });
            });
        } catch (err) {
            body.innerHTML = '<div class="companion-empty-state">网络有点忙，请稍后重试。</div>';
        }
    }

    async function openNotifModal() {
        const modal = ensureNotifModal();
        modal.style.display = 'flex';
        await loadNotifList();
    }

    function copyText(text, successMsg) {
        if (navigator.clipboard && navigator.clipboard.writeText) {
            navigator.clipboard.writeText(text).then(() => {
                window.showToast && window.showToast(successMsg || '已复制好句子', 'success');
            }).catch(() => fallbackCopy(text, successMsg));
        } else {
            fallbackCopy(text, successMsg);
        }
    }

    function fallbackCopy(text, successMsg) {
        const ta = document.createElement('textarea');
        ta.value = text;
        ta.style.position = 'fixed';
        ta.style.opacity = '0';
        document.body.appendChild(ta);
        ta.select();
        try {
            document.execCommand('copy');
            window.showToast && window.showToast(successMsg || '已复制好句子', 'success');
        } catch (e) {
            window.showToast && window.showToast('复制失败，请手动选中复制', 'error');
        }
        ta.remove();
    }

    window.DinoCompanion = {
        getToken,
        escapeHtml,
        gradeLabel,
        apiFetch,
        fetchStatus,
        refreshNavBadge,
        openNotifModal,
        closeNotifModal,
        markNotificationsRead,
        copyText
    };

    if (getToken()) {
        fetchStatus(false);
    }
})();

