/**
 * 孩子端日记详情页「小恐龙的建议」只读卡片控制器
 * 支持展示正向亮点、精妙改写对照、启发性提问、深度探讨、单篇手动补跑与仔细阅读蛋能量奖励
 */
(function () {
    const mount = document.getElementById('companionFeedbackMount');
    if (!mount || !window.DinoCompanion) return;

    const DC = window.DinoCompanion;
    const urlParams = new URLSearchParams(window.location.search);
    const logUuid = urlParams.get('uuid');
    if (!logUuid) return;

    let companionName = '小恐龙';
    let companionEnabled = false;
    let readTimer = null;
    let pollTimer = null;
    let pollAttempts = 0;
    let bottomObserver = null;
    let readSeconds = 0;
    let scrolledToBottom = false;
    let rewardRequestSent = false;
    let lastFeedbackData = null;
    let comfortAdviceExpanded = false;

    function stopTimers() {
        if (readTimer) {
            clearInterval(readTimer);
            readTimer = null;
        }
        if (bottomObserver) {
            bottomObserver.disconnect();
            bottomObserver = null;
        }
    }

    function stopPolling() {
        if (pollTimer) {
            clearTimeout(pollTimer);
            pollTimer = null;
        }
    }

    async function markCurrentDiaryNotifsRead() {
        try {
            const res = await DC.apiFetch('/api/ai/notifications?only_unread=true&limit=50');
            if (!res.ok) return;
            const data = await res.json();
            const ids = (data.items || [])
                .filter((it) => it.log_uuid === logUuid && (it.notif_type || 'diary_feedback') === 'diary_feedback')
                .map((it) => it.id);
            if (ids.length) {
                await DC.markNotificationsRead(ids);
                await DC.refreshNavBadge();
            }
        } catch (err) {
            console.warn('静默已读通知失败', err);
        }
    }

    function renderWaitingCard(status) {
        const isSleeping = status === 'sleeping';
        const icon = isSleeping ? '😴' : '🦕';
        const desc = isSleeping
            ? companionName + '正在打盹休息，等醒来后会第一时间来读这篇日记哦！'
            : status === 'running' || status === 'pending'
                ? companionName + '正在认真读这篇日记，请稍等一小会儿哦～'
                : '这篇日记还没有' + companionName + '的阅读小建议。';
        const showInvite = !isSleeping && status !== 'running' && status !== 'pending';
        mount.innerHTML = [
            '<div class="companion-card">',
            '  <div class="companion-header" style="margin-bottom:0;">',
            '    <div>',
            '      <h3 class="companion-title">' + icon + ' ' + DC.escapeHtml(companionName) + '的建议</h3>',
            '      <p class="companion-subtitle">' + DC.escapeHtml(desc) + '</p>',
            '    </div>',
            '    <div style="display:flex; gap:8px; flex-wrap:wrap;">',
            showInvite
                ? '<button type="button" id="companionRerunBtn" class="companion-btn companion-btn-primary">✨ 请' + DC.escapeHtml(companionName) + '看看</button>'
                : '<button type="button" id="companionRefreshBtn" class="companion-btn">🔄 刷新看看</button>',
            '    </div>',
            '  </div>',
            '</div>'
        ].join('');
        const rerunBtn = document.getElementById('companionRerunBtn');
        if (rerunBtn) rerunBtn.addEventListener('click', handleManualRerun);
        const refreshBtn = document.getElementById('companionRefreshBtn');
        if (refreshBtn) refreshBtn.addEventListener('click', () => loadFeedback());
    }

    function buildIssuesHtml(issues) {
        if (!issues || !issues.length) return '';
        const cards = issues.map((item) => [
            '<div class="companion-issue-card">',
            '  <div style="display:flex; justify-content:space-between; gap:8px; align-items:center; flex-wrap:wrap;">',
            '    <span class="companion-pill companion-pill-blue">' + DC.escapeHtml(item.category || '表达小贴士') + '</span>',
            '    <span class="companion-meta-text">' + DC.escapeHtml(item.issue || '') + '</span>',
            '  </div>',
            '  <div class="companion-diff-grid">',
            '    <div class="companion-diff-box companion-diff-orig">',
            '      <div class="companion-meta-text" style="margin-bottom:4px; font-weight:700;">原句小节选</div>',
            '      <div>' + DC.escapeHtml(item.original || '—') + '</div>',
            '    </div>',
            '    <div class="companion-diff-box companion-diff-better">',
            '      <div class="companion-meta-text" style="margin-bottom:4px; font-weight:700;">' + DC.escapeHtml(companionName) + '的参考改写</div>',
            '      <div>' + DC.escapeHtml(item.suggestion || '—') + '</div>',
            '    </div>',
            '  </div>',
            '</div>'
        ].join('')).join('');
        return '<h4 class="companion-section-title">✍️ 表达小锦囊（仅参考，不改你的原文哦）</h4>' + cards;
    }

    function buildPromptsHtml(prompts) {
        if (!prompts || !prompts.length) return '';
        const lis = prompts.map((p) => '<li>' + DC.escapeHtml(p) + '</li>').join('');
        return '<h4 class="companion-section-title">💡 ' + DC.escapeHtml(companionName) + '想听你聊聊</h4><ul class="companion-prompt-list">' + lis + '</ul>';
    }

    function buildDeepDiscussionHtml(dd) {
        if (!dd || (!dd.highlight && !(dd.questions && dd.questions.length))) return '';
        const qs = (dd.questions || []).map((q) => '<li style="margin-top:4px;">' + DC.escapeHtml(q) + '</li>').join('');
        return [
            '<h4 class="companion-section-title">🌟 闪闪发光的想法</h4>',
            '<div class="companion-deep-box">',
            dd.highlight ? '  <div style="font-weight:700;">' + DC.escapeHtml(dd.highlight) + '</div>' : '',
            qs ? '  <ul style="margin:8px 0 0 0; padding-left:20px;">' + qs + '</ul>' : '',
            '</div>'
        ].join('');
    }

    function renderRewardBarHtml(data) {
        if (data.reward_claimed) {
            return '<div id="companionRewardBar" class="companion-reward-bar"><span>✅ 已领取仔细阅读小奖励 (+' + DC.escapeHtml(data.reward_amount || data.read_reward_energy) + ' 蛋能量)</span></div>';
        }
        if (!companionEnabled || !data.read_reward_energy || data.read_reward_energy <= 0) return '';
        return [
            '<div id="companionRewardBar" class="companion-reward-bar">',
            '  <span id="companionRewardStatus">📖 慢慢看完并滑到底部，可领 +' + DC.escapeHtml(data.read_reward_energy) + ' 蛋能量小奖励</span>',
            '  <span id="companionRewardProgress" class="companion-meta-text">阅读进度 0/' + DC.escapeHtml(data.read_min_seconds || 15) + ' 秒</span>',
            '</div>'
        ].join('');
    }

    function renderFeedbackCard(data) {
        stopTimers();
        lastFeedbackData = data;
        const isAnalyzing = data.task_status === 'pending' || data.task_status === 'running' || data.task_status === 'sleeping';
        const isComfortMode = data.response_mode === 'comfort' && !!(data.comfort_letter && data.comfort_letter.trim());
        const grade = DC.gradeLabel(data.richness_grade);
        const badges = (data.badges || []).map((b) => '<span class="companion-pill companion-pill-green">🏅 ' + DC.escapeHtml(b) + '</span>').join('');
        const tags = [].concat(
            (data.emotion_arcs || []).map((e) => '<span class="companion-pill">' + DC.escapeHtml(e) + '</span>'),
            (data.themes || []).map((t) => '<span class="companion-pill companion-pill-blue">#' + DC.escapeHtml(t) + '</span>')
        ).join('');

        const actionBtnHtml = !companionEnabled
            ? '<span class="companion-pill">📚 历史存档</span>'
            : (isAnalyzing
                ? '<button type="button" id="companionRerunBtn" class="companion-btn" disabled>⏳ ' + DC.escapeHtml(companionName) + '思考中...</button>'
                : '<button type="button" id="companionRerunBtn" class="companion-btn">🔄 请' + DC.escapeHtml(companionName) + '再看看</button>');

        const photoStripHtml = (!isComfortMode && window.DinoPhotoPlay)
            ? window.DinoPhotoPlay.renderDiaryStrip(data.photo_plays || [], companionName, companionEnabled)
            : '';

        const adviceBodyHtml = [
            (!isComfortMode && badges) ? '  <div class="companion-badge-row">' + badges + '</div>' : '',
            '  <div class="companion-summary-box">' + DC.escapeHtml(data.summary || '') + '</div>',
            tags ? '  <div class="companion-badge-row" style="margin-top:12px;">' + tags + '</div>' : '',
            buildIssuesHtml(data.issues),
            buildPromptsHtml(data.prompts),
            buildDeepDiscussionHtml(data.deep_discussion),
            renderRewardBarHtml(data),
        ].join('');

        const SP = window.DinoStylePicker;
        const writerBadgeHtml = SP ? SP.buildBadgeHtml(data, '') : '';

        if (isComfortMode) {
            const issueCount = (data.issues || []).length;
            const hasAdvice = issueCount > 0 || (data.prompts || []).length > 0 || !!data.deep_discussion || !!(data.summary && data.summary.trim());
            const toggleLabel = (comfortAdviceExpanded ? '▾' : '▸') + ' 顺便看看文字小建议' + (issueCount > 0 ? '（' + issueCount + ' 条）' : '');
            mount.innerHTML = [
                '<div class="companion-card companion-comfort-card">',
                '  <div class="companion-header">',
                '    <div>',
                '      <div class="companion-title-row">',
                '        <h3 class="companion-title">💛 ' + DC.escapeHtml(companionName) + '的回信</h3>',
                writerBadgeHtml,
                '      </div>',
                '      <p class="companion-subtitle">只读暖心回信 · 你的原始日记一字未改</p>',
                '    </div>',
                '    ' + actionBtnHtml,
                '  </div>',
                '  <div class="companion-comfort-box">' + DC.escapeHtml(data.comfort_letter) + '</div>',
                hasAdvice
                    ? ('  <button type="button" id="companionComfortToggleBtn" class="companion-comfort-toggle">' + DC.escapeHtml(toggleLabel) + '</button>' +
                       '  <div id="companionComfortAdviceWrap" class="companion-comfort-collapse" style="display:' + (comfortAdviceExpanded ? 'block' : 'none') + ';">' + adviceBodyHtml + '</div>')
                    : '',
                '  <div id="companionReadBottomSentinel" style="height:1px;"></div>',
                '</div>'
            ].join('');

            const toggleBtn = document.getElementById('companionComfortToggleBtn');
            if (toggleBtn) {
                toggleBtn.addEventListener('click', () => {
                    comfortAdviceExpanded = !comfortAdviceExpanded;
                    renderFeedbackCard(data);
                });
            }
            if (comfortAdviceExpanded && companionEnabled && !data.reward_claimed && data.read_reward_energy > 0) {
                setupReadTracker(Number(data.read_min_seconds || 15));
            }
        } else {
            mount.innerHTML = [
                '<div class="companion-card">',
                '  <div class="companion-header">',
                '    <div>',
                '      <div class="companion-title-row">',
                '        <h3 class="companion-title">🦕 ' + DC.escapeHtml(companionName) + '的建议</h3>',
                '        <span class="companion-grade-pill ' + grade.cls + '">' + DC.escapeHtml(grade.text) + '</span>',
                writerBadgeHtml,
                '      </div>',
                data.event_summary
                    ? '      <p class="companion-subtitle">素材小卡片：' + DC.escapeHtml(data.event_summary) + '</p>'
                    : '      <p class="companion-subtitle">只读小建议 · 你的原始日记一字未改</p>',
                '    </div>',
                '    ' + actionBtnHtml,
                '  </div>',
                photoStripHtml,
                adviceBodyHtml,
                '  <div id="companionReadBottomSentinel" style="height:1px;"></div>',
                '</div>'
            ].join('');

            if (photoStripHtml && window.DinoPhotoPlay) {
                window.DinoPhotoPlay.bindDiaryStripEvents(mount);
            }
            if (companionEnabled && !data.reward_claimed && data.read_reward_energy > 0) {
                setupReadTracker(Number(data.read_min_seconds || 15));
            }
        }

        mount.querySelectorAll('[data-writer-badge="1"]').forEach((el) => {
            el.addEventListener('click', () => {
                if (window.DinoStylePicker) {
                    window.DinoStylePicker.openWriterMiniModal(data, {
                        canSwitch: companionEnabled && window.DinoStylePicker.canShowSwitch(),
                        onSwitchClick: handleManualRerun
                    });
                }
            });
        });

        const rerunBtn = document.getElementById('companionRerunBtn');
        if (rerunBtn) rerunBtn.addEventListener('click', handleManualRerun);
    }

    function updateRewardProgress(minSec) {
        const el = document.getElementById('companionRewardProgress');
        if (!el) return;
        const shownSec = Math.min(readSeconds, minSec);
        const tail = scrolledToBottom ? ' · 已滑到底部' : ' · 请滑到底部';
        el.textContent = '阅读进度 ' + shownSec + '/' + minSec + ' 秒' + tail;
    }

    async function tryClaimReadReward(minSec) {
        if (rewardRequestSent || readSeconds < minSec || !scrolledToBottom) return;
        rewardRequestSent = true;
        const statusEl = document.getElementById('companionRewardStatus');
        try {
            const res = await DC.apiFetch('/api/ai/feedback/' + encodeURIComponent(logUuid) + '/claim-read-reward', {
                method: 'POST',
                headers: { 'Content-Type': 'application/json' },
                body: JSON.stringify({ read_seconds: readSeconds, scrolled_to_bottom: true })
            });
            const data = await res.json();
            if (data.new_balance !== null && data.new_balance !== undefined) {
                const navEnergyEl = document.getElementById('navEggEnergy');
                if (navEnergyEl) navEnergyEl.textContent = data.new_balance;
            }
            if (data.claimed) {
                stopTimers();
                const bar = document.getElementById('companionRewardBar');
                if (bar) {
                    bar.innerHTML = '<span>🎉 ' + DC.escapeHtml(data.message || ('获得 +' + data.reward_amount + ' 蛋能量！')) + '</span>';
                }
                window.showToast && window.showToast('🎉 +' + data.reward_amount + ' 蛋能量！仔细阅读真棒！', 'success');
            } else if (data.already_claimed) {
                stopTimers();
                const bar = document.getElementById('companionRewardBar');
                if (bar) {
                    bar.innerHTML = '<span>✅ ' + DC.escapeHtml(data.message || '这篇小奖励已经领过啦') + '</span>';
                }
            } else {
                if (statusEl) statusEl.textContent = data.message || '暂时还未能领取小奖励';
                stopTimers();
            }
        } catch (err) {
            rewardRequestSent = false;
            if (statusEl) statusEl.textContent = '网络有点忙，稍后再试试领取小奖励';
        }
    }

    function setupReadTracker(minSec) {
        readSeconds = 0;
        scrolledToBottom = false;
        rewardRequestSent = false;
        const sentinel = document.getElementById('companionReadBottomSentinel');
        if (sentinel && 'IntersectionObserver' in window) {
            bottomObserver = new IntersectionObserver((entries) => {
                if (entries.some((entry) => entry.isIntersecting)) {
                    scrolledToBottom = true;
                    updateRewardProgress(minSec);
                    tryClaimReadReward(minSec);
                }
            }, { threshold: 0.1 });
            bottomObserver.observe(sentinel);
        } else {
            scrolledToBottom = true;
        }
        updateRewardProgress(minSec);
        readTimer = setInterval(() => {
            if (document.hidden) return;
            readSeconds += 1;
            updateRewardProgress(minSec);
            tryClaimReadReward(minSec);
        }, 1000);
    }

    async function handleManualRerun() {
        let reqPayload = { template_mode: 'default', template_id: null };
        if (window.DinoStylePicker && window.DinoStylePicker.canShowSwitch()) {
            const picked = await window.DinoStylePicker.openRerunStyleModal(companionName);
            if (!picked) return;
            reqPayload = picked;
        } else {
            const ok = await window.showCustomConfirm(
                '✨ 请' + companionName + '看看',
                '要邀请' + companionName + '重新读一遍这篇日记并给出新的写作建议吗？\n\n（完全不会改动你原本的日记内容哦）',
                '✨ 马上邀请'
            );
            if (!ok) return;
        }
        const btn = document.getElementById('companionRerunBtn');
        if (btn) btn.disabled = true;
        try {
            const res = await DC.apiFetch('/api/ai/feedback/' + encodeURIComponent(logUuid) + '/rerun', {
                method: 'POST',
                headers: { 'Content-Type': 'application/json' },
                body: JSON.stringify(reqPayload)
            });
            const data = await res.json();
            if (!res.ok) {
                window.showToast && window.showToast(data.detail || '邀请失败，请稍后再试', 'error');
                return;
            }
            if (window.DinoStylePicker) {
                window.DinoStylePicker.applyPrefResponse(data);
            }
            window.showToast && window.showToast(data.message || ('已邀请' + companionName + '来阅读'), 'success');
            pollAttempts = 0;
            if (data.task_status === 'sleeping') {
                renderWaitingCard('sleeping');
            } else {
                const btnEl = document.getElementById('companionRerunBtn');
                if (btnEl) {
                    btnEl.disabled = true;
                    btnEl.textContent = '⏳ ' + companionName + '思考中...';
                }
                schedulePoll();
            }
        } catch (err) {
            window.showToast && window.showToast('网络有点忙，请稍后重试', 'error');
            if (btn) btn.disabled = false;
        }
    }

    function schedulePoll() {
        stopPolling();
        if (pollAttempts >= 12) return;
        pollAttempts += 1;
        pollTimer = setTimeout(async () => {
            const data = await loadFeedback(true);
            if (data && (data.task_status === 'pending' || data.task_status === 'running')) {
                schedulePoll();
            }
        }, 4000);
    }

    async function loadFeedback(isPoll) {
        try {
            const res = await DC.apiFetch('/api/ai/feedback/' + encodeURIComponent(logUuid));
            if (!res.ok) return null;
            const data = await res.json();
            companionName = data.companion_name || companionName;
            const isAnalyzing = data.task_status === 'pending' || data.task_status === 'running' || data.task_status === 'sleeping';
            if (data.has_feedback) {
                if (!isAnalyzing) stopPolling();
                renderFeedbackCard(data);
                markCurrentDiaryNotifsRead();
                if (!isPoll && (data.task_status === 'pending' || data.task_status === 'running')) {
                    pollAttempts = 0;
                    schedulePoll();
                }
            } else if (companionEnabled) {
                renderWaitingCard(data.task_status);
                if (!isPoll && (data.task_status === 'pending' || data.task_status === 'running')) {
                    pollAttempts = 0;
                    schedulePoll();
                }
            } else {
                mount.innerHTML = '';
            }
            return data;
        } catch (err) {
            console.warn('获取伙伴建议失败', err);
            return null;
        }
    }

    async function init() {
        window.addEventListener('dinoroar:diaryLoaded', () => {
            if (lastFeedbackData && lastFeedbackData.has_feedback) {
                renderFeedbackCard(lastFeedbackData);
            }
        });
        const status = await DC.fetchStatus(false);
        if (!status) return;
        companionEnabled = !!status.enabled;
        if (window.DinoStylePicker) {
            window.DinoStylePicker.applyStatusMeta(status);
        }
        if (!companionEnabled && !status.has_history_data) return;
        companionName = status.companion_name || '小恐龙';
        if (window.DinoPhotoPlay) {
            window.DinoPhotoPlay.setCompanionMeta(companionName, companionEnabled, !!status.has_history_data);
        }
        await loadFeedback(false);
    }

    window.addEventListener('beforeunload', () => {
        stopTimers();
        stopPolling();
    });

    init();
})();

