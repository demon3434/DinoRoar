/**
 * 孩子端 Web 看图互动浮层纯 UI 渲染组件（从 companion_photo_play.js 拆出保持单文件 ≤ 500 行）。
 * 覆盖：操作方式 A 防误触准备卡、分阶段拟人等待卡、重刷保旧条、撞限一键解堵列表与结果卡。
 */
(function () {
    const DC = window.DinoCompanion;
    if (!DC) return;

    const MODE_META = {
        voice: { label: '💬 配台词', cta: '请{name}来配台词', desc: '让画面里最抢镜的主角开口说 2 句鲜活独白' },
        detective: { label: '🔍 大侦探', cta: '请{name}来破案', desc: '盯住照片里的真实小细节，抛一个俏皮观察猜谜' },
        encyclopedia: { label: '🏛️ 图鉴卡', cta: '颁一张图鉴卡', desc: '自动颁出博物/风景/运动/舞台/展品/战报纪念卡' },
        mini_story: { label: '📖 3句小番外', cta: '写 3 句小番外', desc: '围绕日记真实场景，编写轻松有趣的 3 句日常花絮' }
    };

    function formatElapsed(startedIsoOrMs) {
        if (!startedIsoOrMs) return 0;
        let ms = 0;
        if (typeof startedIsoOrMs === 'number') {
            ms = startedIsoOrMs;
        } else {
            const parsed = Date.parse(String(startedIsoOrMs).replace(' ', 'T'));
            ms = isNaN(parsed) ? 0 : parsed;
        }
        return ms > 0 ? Math.max(0, Math.floor((Date.now() - ms) / 1000)) : 0;
    }

    function stagedWaitingText(companionName, status, elapsedSec) {
        if (status === 'sleeping') {
            return companionName + '正在打盹休息，醒来后会第一时间写好并提醒你～';
        }
        if (status === 'pending') {
            return elapsedSec >= 5
                ? '正在排队轮候中（已等待 ' + elapsedSec + ' 秒），前面写完马上就轮到你～'
                : '已排上队啦！可以切换看别的花样或先关图逛逛，写好我叫你～';
        }
        if (elapsedSec < 3) return companionName + '正把放大镜擦得亮晶晶…（' + elapsedSec + 's）';
        if (elapsedSec < 8) return '发现画面里有个有意思的地方，正在仔细琢磨…（' + elapsedSec + 's）';
        if (elapsedSec < 15) return '正在请出作家朋友帮忙润色台词…（' + elapsedSec + 's）';
        return '马上写好啦～也可以先关掉图片逛别的，写好我叫你（' + elapsedSec + 's）';
    }

    function formatChoiceLabel(choice) {
        if (!choice || choice.mode !== 'fixed' || !choice.templateId) {
            return '🎲 随机风格';
        }
        const SP = window.DinoStylePicker;
        if (SP && typeof SP.findTemplateMeta === 'function') {
            const tpl = SP.findTemplateMeta(choice.templateId, null);
            if (tpl) return tpl.badge_display || ((tpl.badge_emoji || '') + ' ' + (tpl.badge_label || '')).trim();
        }
        return '🎨 指定作家';
    }

    function buildReadyCardHtml(opts) {
        const meta = MODE_META[opts.mode] || MODE_META.voice;
        const name = opts.companionName || '小恐龙';
        const ctaText = meta.cta.replace('{name}', name);
        const styleLabel = formatChoiceLabel(opts.draftChoice);
        const switchBtnHtml = opts.canSwitchStyle
            ? '<button type="button" class="lb-play-style-chip" id="lbReadyStyleBtn">风格：' + DC.escapeHtml(styleLabel) + ' ▾</button>'
            : '<span class="lb-play-style-chip is-static">风格：' + DC.escapeHtml(styleLabel) + '</span>';

        return (
            '<div class="lb-play-ready-card">' +
            '  <div class="lb-play-ready-head">' +
            '    <strong>' + DC.escapeHtml(meta.label) + ' · 还没解锁这个花样</strong>' +
            '  </div>' +
            '  <div class="lb-play-ready-desc">' + DC.escapeHtml(meta.desc) + '</div>' +
            '  <div class="lb-play-ready-actions">' +
            switchBtnHtml +
            (opts.canTrigger
                ? '<button type="button" class="lb-play-summon-btn" id="lbReadySummonBtn">' + DC.escapeHtml(ctaText) + '</button>'
                : '<span class="lb-play-readonly-tip">只读存档模式暂不可生成新花样</span>') +
            '  </div>' +
            '</div>'
        );
    }

    function buildWaitingBarHtml(opts) {
        const isSleep = opts.task.status === 'sleeping';
        const elapsed = formatElapsed(opts.localStartMs || opts.task.started_at || opts.task.created_at);
        const text = stagedWaitingText(opts.companionName || '小恐龙', opts.task.status, elapsed);
        const cls = 'lb-play-wait-bar' + (isSleep ? ' is-sleeping' : '') + (opts.compact ? ' is-compact' : '');
        const icon = isSleep ? '🌙' : '⏳';
        return (
            '<div class="' + cls + '">' +
            '  <div class="lb-play-wait-text">' +
            '    <span>' + icon + '</span>' +
            '    <span>' + DC.escapeHtml(text) + '</span>' +
            '  </div>' +
            '  <button type="button" class="lb-play-stop-btn" data-stop-mode="' + DC.escapeHtml(opts.task.play_mode) + '">⏹ 停止</button>' +
            '</div>'
        );
    }

    function buildQuotaBlockHtml(quotaData) {
        if (!quotaData || !quotaData.quota_exceeded) return '';
        const list = quotaData.queued_logs || [];
        const rowsHtml = list.map((lg) => {
            const meta = (lg.incident_date ? lg.incident_date + ' · ' : '') + lg.total_active_count + ' 个花样排队中';
            return (
                '<div class="lb-quota-row">' +
                '  <div class="lb-quota-meta">' +
                '    <strong>' + DC.escapeHtml(lg.log_title || '无标题日记') + '</strong>' +
                '    <span>' + DC.escapeHtml(meta) + '</span>' +
                '  </div>' +
                '  <button type="button" class="lb-play-stop-btn" data-cancel-log="' + DC.escapeHtml(lg.log_uuid) + '">⏹ 停止</button>' +
                '</div>'
            );
        }).join('');
        return (
            '<div class="lb-play-quota-card">' +
            '  <div class="lb-quota-title">🚦 ' + DC.escapeHtml(quotaData.message || '当前排队日记已达上限') + '</div>' +
            (rowsHtml ? '<div class="lb-quota-list">' + rowsHtml + '</div>' : '') +
            '</div>'
        );
    }

    function buildResultCardHtml(opts) {
        const item = opts.item;
        const extra = item.extra || {};
        const stars = extra.stars ? '★'.repeat(Math.max(1, Math.min(5, Number(extra.stars)))) + ' ' : '';
        const factHtml = (stars || extra.fun_fact)
            ? '<div class="lb-play-fact">' + DC.escapeHtml((stars + (extra.fun_fact || '')).trim()) + '</div>'
            : '';
        const reactBtns = Array.isArray(extra.reactions) && extra.reactions.length
            ? '<div class="photo-play-reactions" style="margin-top:8px;">' +
              extra.reactions.slice(0, 3).map((r) => (
                  '<button type="button" class="photo-play-react-btn lb-react-btn" data-reply="' + DC.escapeHtml(r.reply || '') + '">' +
                  DC.escapeHtml(r.label || '') + '</button>'
              )).join('') + '</div>' +
              (opts.reactionReply
                  ? '<div class="photo-play-react-reply" style="color:#fde68a; margin-top:6px;">🦕 ' + DC.escapeHtml((opts.companionName || '小恐龙') + '：' + opts.reactionReply) + '</div>'
                  : '')
            : '';
        const SP = window.DinoStylePicker;
        const writerBadgeHtml = SP ? SP.buildBadgeHtml(item, 'is-dark') : '';
        return (
            '<div class="lb-play-result">' +
            '  <div class="lb-play-result-head">' +
            '    <div class="lb-play-title-group">' +
            '      <span>' + DC.escapeHtml(item.headline || item.lens_label) + '</span>' +
            writerBadgeHtml +
            '    </div>' +
            (opts.canTrigger && !opts.isBusyMode
                ? '<div class="lb-play-head-actions">' +
                  '<button type="button" class="lb-play-refresh-btn" id="lbPlayRefreshBtn">🔄 换一句</button>' +
                  (opts.canSwitchStyle ? '<button type="button" class="lb-play-refresh-btn" id="lbPlayStyleToggleBtn">🎨 换风格</button>' : '') +
                  '</div>'
                : '') +
            '  </div>' +
            '  <div>' + DC.escapeHtml(item.content_text || '') + '</div>' +
            factHtml + reactBtns +
            '</div>'
        );
    }

    window.DinoPhotoPlayUI = {
        MODE_META,
        buildReadyCardHtml,
        buildWaitingBarHtml,
        buildQuotaBlockHtml,
        buildResultCardHtml
    };
})();

