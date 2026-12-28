/**
 * 孩子端 Web 零依赖拼音首字母缩写提取工具
 * 基于浏览器内置 Intl.Collator('zh-Hans-CN') 单例与一级汉字音序边界表，带按字缓存，
 * 行为与 Android 端 PinyinUtils.getAbbreviation 保持一致。
 */
(function () {
    const BOUNDARIES = [
        ['A', '阿'], ['B', '八'], ['C', '嚓'], ['D', '哒'], ['E', '妸'], ['F', '发'],
        ['G', '旮'], ['H', '铪'], ['J', '讥'], ['K', '咔'], ['L', '垃'], ['M', '妈'],
        ['N', '拿'], ['O', '噢'], ['P', '趴'], ['Q', '七'], ['R', '然'], ['S', '仨'],
        ['T', '他'], ['W', '挖'], ['X', '夕'], ['Y', '压'], ['Z', '匝']
    ];
    const collator = (window.Intl && typeof Intl.Collator === 'function')
        ? new Intl.Collator('zh-Hans-CN')
        : null;
    const charCache = Object.create(null);

    function getInitialChar(ch) {
        if (!ch) return '';
        if (Object.prototype.hasOwnProperty.call(charCache, ch)) {
            return charCache[ch];
        }
        let result = '';
        if (/^[A-Za-z]$/.test(ch)) {
            result = ch.toUpperCase();
        } else if (/^[0-9]$/.test(ch)) {
            result = ch;
        } else {
            const code = ch.charCodeAt(0);
            if (collator && code >= 0x4e00 && code <= 0x9fa5) {
                for (let i = 0; i < BOUNDARIES.length; i += 1) {
                    if (collator.compare(ch, BOUNDARIES[i][1]) >= 0) {
                        result = BOUNDARIES[i][0];
                    } else {
                        break;
                    }
                }
            }
        }
        charCache[ch] = result;
        return result;
    }

    function getAbbreviation(text) {
        const raw = String(text || '');
        if (!raw.trim()) return '';
        let out = '';
        for (let i = 0; i < raw.length; i += 1) {
            out += getInitialChar(raw[i]);
        }
        return out;
    }

    function getBucketLetter(text) {
        const abbr = getAbbreviation(text);
        const first = abbr ? abbr[0].toUpperCase() : '';
        return /^[A-Z]$/.test(first) ? first : '#';
    }

    window.DinoPinyin = {
        getInitialChar,
        getAbbreviation,
        getBucketLetter
    };
})();

