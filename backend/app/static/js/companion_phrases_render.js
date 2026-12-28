/**
 * 孩子端「好词好句本」卡片与按原日记归组安全渲染工具（自 companion_phrases.js 拆出以守住 500 行上限）。
 * 所有文本均先经 escapeHtml 转义，再对命中词安全包裹 <mark class="phrase-hit">。
 */
(function () {
    const DC = window.DinoCompanion;
    if (!DC) return;

    const CAT_ICONS = {
        '精炼好词': '💎',
        '画面景物': '🎨',
        '动作神态': '🏃',
        '心理感受': '💭',
        '修辞比喻': '✨',
        '对话金句': '💬',
        '表达润色': '📝'
    };

    function escapeRegex(str) {
        return str.replace(/[.*+?^${}()|[\]\\]/g, '\\$&');
    }

    function highlightSafe(rawText, matchedTerms) {
        const escaped = DC.escapeHtml(rawText || '');
        if (!matchedTerms || !matchedTerms.length) return escaped;
        const safeTerms = Array.from(new Set(
            matchedTerms.map((t) => DC.escapeHtml(String(t || '').trim())).filter(Boolean)
        )).sort((a, b) => b.length - a.length);
        if (!safeTerms.length) return escaped;
        const re = new RegExp('(' + safeTerms.map(escapeRegex).join('|') + ')', 'gi');
        return escaped.replace(re, '<mark class="phrase-hit">$1</mark>');
    }

    function buildSourceBadge(item, companionName) {
        return item.source_type === 'child_original'
            ? '<span class="companion-pill companion-pill-green">✍️ 我的原句</span>'
            : '<span class="companion-pill companion-pill-blue">💡 ' + DC.escapeHtml(companionName) + '示范</span>';
    }

    function buildCardHtml(item, companionName, activeCategory) {
        const cat = item.canonical_category || item.category || '表达润色';
        const catIcon = CAT_ICONS[cat] || '📝';
        const diaryTitle = item.diary_title || '我的日记';
        const dateStr = item.incident_date || (item.created_at || '').slice(0, 10);
        const starCls = item.is_favorite ? 'phrase-icon-btn is-fav' : 'phrase-icon-btn';
        const starChar = item.is_favorite ? '⭐' : '☆';
        return [
            '<div class="companion-phrase-card is-clickable" data-uuid="' + DC.escapeHtml(item.log_uuid) + '">',
            '  <div class="phrase-card-head">',
            '    <div class="phrase-card-badges">',
            buildSourceBadge(item, companionName),
            '      <button type="button" class="phrase-cat-btn js-cat-filter' + (activeCategory === cat ? ' active' : '') +
                '" data-cat="' + DC.escapeHtml(cat) + '">' + catIcon + ' ' + DC.escapeHtml(cat) + '</button>',
            '    </div>',
            '    <div class="phrase-icon-actions">',
            '      <button type="button" class="' + starCls + ' js-fav-phrase" data-id="' + item.id + '" data-fav="' + (item.is_favorite ? '1' : '0') + '" title="' + (item.is_favorite ? '取消收藏' : '收藏这句') + '">' + starChar + '</button>',
            '      <button type="button" class="phrase-icon-btn is-del js-del-phrase" data-id="' + item.id + '" title="移出好词好句本">🗑️</button>',
            '    </div>',
            '  </div>',
            '  <div class="companion-phrase-text">“' + highlightSafe(item.phrase, item.matched_terms) + '”</div>',
            item.explanation
                ? '  <div class="companion-subtitle" style="margin:0;">💡 ' + highlightSafe(item.explanation, item.matched_terms) + '</div>'
                : '',
            '  <div class="phrase-card-foot">',
            '    <a class="phrase-source-link js-stop-prop" href="/diary/detail?uuid=' + encodeURIComponent(item.log_uuid) + '">📖 《' + DC.escapeHtml(diaryTitle) + '》 · ' + DC.escapeHtml(dateStr) + '</a>',
            '    <button type="button" class="companion-btn js-copy-phrase" data-phrase="' + DC.escapeHtml(item.phrase) + '" style="height:28px; padding:0 10px; font-size:0.76rem;">📋 复制</button>',
            '  </div>',
            '</div>'
        ].join('');
    }

    function buildGroupedHtml(items, companionName, activeCategory) {
        const groups = [];
        const byUuid = new Map();
        items.forEach((item) => {
            let g = byUuid.get(item.log_uuid);
            if (!g) {
                g = {
                    uuid: item.log_uuid,
                    title: item.diary_title || '我的日记',
                    date: item.incident_date || (item.created_at || '').slice(0, 10),
                    tags: [].concat(item.diary_themes || [], item.diary_emotions || []).slice(0, 4),
                    items: []
                };
                byUuid.set(item.log_uuid, g);
                groups.push(g);
            }
            g.items.push(item);
        });
        return '<div class="phrase-group-list">' + groups.map((g) => [
            '<div class="phrase-group-card">',
            '  <a class="phrase-group-head" href="/diary/detail?uuid=' + encodeURIComponent(g.uuid) + '">',
            '    <div>',
            '      <h3 class="phrase-group-title">📖 《' + DC.escapeHtml(g.title) + '》</h3>',
            '      <div class="companion-meta-text" style="margin-top:3px;">' + DC.escapeHtml(g.date) +
                (g.tags.length ? ' · ' + DC.escapeHtml(g.tags.join(' / ')) : '') + ' · 共 ' + g.items.length + ' 条 ›</div>',
            '    </div>',
            '  </a>',
            g.items.map((it) => {
                const cat = it.canonical_category || it.category || '表达润色';
                const starChar = it.is_favorite ? '⭐' : '☆';
                const starCls = it.is_favorite ? 'phrase-icon-btn is-fav' : 'phrase-icon-btn';
                return [
                    '<div class="phrase-group-item">',
                    '  <div class="phrase-card-head">',
                    '    <div class="phrase-card-badges">',
                    buildSourceBadge(it, companionName),
                    '      <button type="button" class="phrase-cat-btn js-cat-filter' + (activeCategory === cat ? ' active' : '') +
                        '" data-cat="' + DC.escapeHtml(cat) + '">' + (CAT_ICONS[cat] || '📝') + ' ' + DC.escapeHtml(cat) + '</button>',
                    '    </div>',
                    '    <div class="phrase-icon-actions">',
                    '      <button type="button" class="' + starCls + ' js-fav-phrase" data-id="' + it.id + '" data-fav="' + (it.is_favorite ? '1' : '0') + '">' + starChar + '</button>',
                    '      <button type="button" class="phrase-icon-btn js-copy-phrase" data-phrase="' + DC.escapeHtml(it.phrase) + '" title="复制">📋</button>',
                    '      <button type="button" class="phrase-icon-btn is-del js-del-phrase" data-id="' + it.id + '" title="移出">🗑️</button>',
                    '    </div>',
                    '  </div>',
                    '  <div class="companion-phrase-text" style="font-size:0.96rem;">“' + highlightSafe(it.phrase, it.matched_terms) + '”</div>',
                    it.explanation ? '  <div class="companion-subtitle" style="margin:0;">💡 ' + highlightSafe(it.explanation, it.matched_terms) + '</div>' : '',
                    '</div>'
                ].join('');
            }).join(''),
            '</div>'
        ].join('')).join('') + '</div>';
    }

    window.DinoPhrasesRender = {
        CAT_ICONS,
        highlightSafe,
        buildCardHtml,
        buildGroupedHtml
    };
})();

