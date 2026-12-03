/**
 * 孩子端公共心情恐龙配置与关系人标签渲染辅助模块
 * 供 overview.js、diary.js、diary_detail.js 共同引用，消除重复维护
 */

var dinoImgMap = {};
var dinoMap = {};
var moodTipMap = {};

const FALLBACK_DINOS = [
    { id: 1, legacy_key: 'Triceratops', name: '快乐三角龙', mood_label: '😊 开心', image_url: 'mood_triceratops.png', mood_tip: '快乐是会传染的，今天也要开心哦！' },
    { id: 2, legacy_key: 'Pterodactyl_happy', name: '冲天翼手龙', mood_label: '🤩 兴奋', image_url: 'mood_pterodactyl_happy.png', mood_tip: '有什么新鲜好玩的事？快跟好朋友分享吧！' },
    { id: 3, legacy_key: 'T-Rex_proud', name: '挺胸霸王龙', mood_label: '😎 得意', image_url: 'mood_t_rex_proud.png', mood_tip: '真棒！为你感到骄傲！继续加油！' },
    { id: 4, legacy_key: 'Brachiosaurus', name: '大眼睛雷龙', mood_label: '🌟 期待', image_url: 'mood_brachiosaurus.png', mood_tip: '满怀期待地迎接新的一天，好运正在路上！' },
    { id: 5, legacy_key: 'Stegosaurus', name: '呆呆剑龙', mood_label: '😮 惊讶', image_url: 'mood_stegosaurus.png', mood_tip: '哇！世界真奇妙，今天又发现了什么新奇事？' },
    { id: 6, legacy_key: 'Velociraptor', name: '佛系迅猛龙', mood_label: '😐 一般', image_url: 'mood_velociraptor.png', mood_tip: '平静的一天，吹吹风晒晒太阳也挺不错。' },
    { id: 7, legacy_key: 'Ankylosaurus_scared', name: '缩壳甲龙', mood_label: '😰 紧张', image_url: 'mood_ankylosaurus_scared.png', mood_tip: '别害怕，抱抱自己，或者找爸爸妈妈聊聊。' },
    { id: 8, legacy_key: 'Pachycephalosaurus', name: '叹气肿头龙', mood_label: '🍃 遗憾', image_url: 'mood_pachycephalosaurus.png', mood_tip: '没关系，轻轻叹口气，把不开心都吹走吧。' },
    { id: 9, legacy_key: 'Parasaurolophus_regret', name: '耷拉角副栉龙', mood_label: '😣 后悔', image_url: 'mood_parasaurolophus_regret.png', mood_tip: '每个人都会做错事，吸取教训下次会更好。' },
    { id: 10, legacy_key: 'Spinosaurus', name: '细雨棘龙', mood_label: '😭 伤心', image_url: 'mood_spinosaurus.png', mood_tip: '难过的时候可以哭出来，泪水会洗去阴霾。' },
    { id: 11, legacy_key: 'Dilophosaurus', name: '怒火双脊龙', mood_label: '😡 愤怒', image_url: 'mood_dilophosaurus.png', mood_tip: '深呼吸，慢慢吐气，褶伞张开，把肚子里的火喷出来！' }
];

function populateDinoMaps(list) {
    dinoImgMap = {};
    dinoMap = {};
    moodTipMap = {};
    (list || []).forEach(item => {
        dinoImgMap[item.id] = item.image_url;
        dinoMap[item.id] = `${item.mood_label} ${item.name}`;
        moodTipMap[item.id] = item.mood_tip;
    });
}

async function fetchSharedDinoConfig(onLoaded) {
    let resolvedList = FALLBACK_DINOS;
    try {
        const authToken = typeof token !== 'undefined' ? token : (localStorage.getItem('token') || '');
        const res = await fetch('/api/dino/config', {
            headers: { 'Authorization': 'Bearer ' + authToken }
        });
        if (!res.ok) {
            throw new Error('API failed');
        }
        resolvedList = await res.json();
    } catch (e) {
        console.warn('fetchSharedDinoConfig failed, using fallback:', e);
    }
    populateDinoMaps(resolvedList);
    if (typeof onLoaded === 'function') {
        onLoaded(resolvedList);
    }
    return resolvedList;
}

function getPersonTagHtml(pObj) {
    const isLight = document.documentElement.className.includes('theme-light-warm') ||
                    document.documentElement.className.includes('theme-nordic-cool') ||
                    document.documentElement.className.includes('theme-sakura-peach');
    const borderStyle = isLight ? 'border: 1px solid rgba(0, 0, 0, 0.12);' : 'border: 1px solid rgba(255, 255, 255, 0.1);';
    const colorMap = {
        red: { bg: 'rgba(239, 68, 68, 0.15)', text: '#fca5a5', lightText: '#b91c1c' },
        orange: { bg: 'rgba(249, 115, 22, 0.15)', text: '#fed7aa', lightText: '#c2410c' },
        yellow: { bg: 'rgba(234, 179, 8, 0.15)', text: '#fef08a', lightText: '#a16207' },
        green: { bg: 'rgba(34, 197, 94, 0.15)', text: '#bbf7d0', lightText: '#15803d' },
        blue: { bg: 'rgba(59, 130, 246, 0.15)', text: '#bfdbfe', lightText: '#1d4ed8' },
        purple: { bg: 'rgba(168, 85, 247, 0.15)', text: '#e9d5ff', lightText: '#7e22ce' },
        gray: { bg: 'rgba(100, 116, 139, 0.15)', text: '#cbd5e1', lightText: '#475569' }
    };
    const colors = colorMap[pObj.color_tag] || colorMap.red;
    const txtColor = isLight ? colors.lightText : colors.text;
    return `<span style="padding: 2px 8px; font-size: 0.72rem; border-radius: 6px; background:${colors.bg}; color:${txtColor}; font-weight:bold; ${borderStyle}">${pObj.name} (${pObj.relationship})</span>`;
}

