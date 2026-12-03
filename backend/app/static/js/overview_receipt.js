/**
 * 孩子端蛋能量电子回单详情与凭证单号复制模块
 */

let currentSelectedReceipt = null;

function openEnergyReceiptByIndex(idx) {
    if (typeof currentLedgerItems !== 'undefined' && currentLedgerItems[idx]) {
        openEnergyReceipt(currentLedgerItems[idx]);
    }
}

function openEnergyReceipt(item) {
    currentSelectedReceipt = item;
    const modal = document.getElementById('energyReceiptModal');
    if (!modal) return;

    const isIncome = item.change_amount > 0;
    const amtEl = document.getElementById('receiptAmount');
    if (amtEl) {
        amtEl.textContent = isIncome ? `+${item.change_amount}` : `${item.change_amount}`;
        amtEl.style.color = isIncome ? 'var(--dino-green, #16a34a)' : 'var(--dino-orange, #ea580c)';
    }

    const titleEl = document.getElementById('receiptTitle');
    if (titleEl) titleEl.textContent = item.title || item.event_name;

    const badgeEl = document.getElementById('receiptBadge');
    if (badgeEl) {
        badgeEl.textContent = item.badge_label || (isIncome ? '获得奖励' : '商城兑换');
        badgeEl.style.color = item.theme_color || (isIncome ? 'var(--dino-green, #16a34a)' : 'var(--accent-sunny, #ea580c)');
    }

    const timeEl = document.getElementById('receiptTime');
    if (timeEl) timeEl.textContent = item.created_at ? item.created_at.replace('T', ' ').substring(0, 19) : '--';

    const prevEl = document.getElementById('receiptPrevBalance');
    if (prevEl) prevEl.textContent = `${item.balance_after - item.change_amount} ⚡`;

    const afterEl = document.getElementById('receiptAfterBalance');
    if (afterEl) afterEl.textContent = `${item.balance_after} ⚡`;

    const uuidEl = document.getElementById('receiptUuid');
    const fullUuid = item.transaction_uuid || item.request_uuid || (`TX-2026-${item.id}`);
    if (uuidEl) {
        uuidEl.textContent = fullUuid;
        uuidEl.title = fullUuid;
    }

    const assetBox = document.getElementById('receiptAssetBox');
    const assetImg = document.getElementById('receiptAssetImg');
    const assetName = document.getElementById('receiptAssetName');
    const assetDesc = document.getElementById('receiptAssetDesc');
    if (item.image_url && assetBox && assetImg && assetName) {
        assetImg.src = item.image_url;
        assetName.textContent = item.subtitle || item.title || item.event_name;
        if (assetDesc) {
            assetDesc.textContent = item.detail_info?.series_name
                ? `系列: ${item.detail_info.series_name}`
                : (item.detail_info?.mood_name ? `心情恐龙: ${item.detail_info.mood_name}` : '关联实体档案');
        }
        assetBox.style.display = 'flex';
    } else if (assetBox) {
        assetBox.style.display = 'none';
    }

    const btnAction = document.getElementById('btnReceiptAction');
    if (btnAction) {
        if (item.target_type_id === 3 && item.detail_info?.diary_uuid) {
            btnAction.textContent = '📖 查看对应手账';
            btnAction.style.display = 'block';
        } else if (item.target_type_id === 1) {
            btnAction.textContent = '🛍️ 前往手账商城';
            btnAction.style.display = 'block';
        } else {
            btnAction.style.display = 'none';
        }
    }

    modal.style.display = 'flex';
}

function handleReceiptAction() {
    if (!currentSelectedReceipt) return;
    if (currentSelectedReceipt.target_type_id === 3 && currentSelectedReceipt.detail_info?.diary_uuid) {
        window.location.href = `/diary?uuid=${currentSelectedReceipt.detail_info.diary_uuid}`;
    } else if (currentSelectedReceipt.target_type_id === 1) {
        window.location.href = '/mall';
    }
}

function closeEnergyReceipt() {
    const modal = document.getElementById('energyReceiptModal');
    if (modal) modal.style.display = 'none';
}

function _fallbackCopyText(text) {
    try {
        const ta = document.createElement('textarea');
        ta.value = text;
        ta.style.position = 'fixed';
        ta.style.opacity = '0';
        document.body.appendChild(ta);
        ta.select();
        const ok = document.execCommand('copy');
        ta.remove();
        return ok;
    } catch (e) {
        return false;
    }
}

function copyCurrentReceiptUuid() {
    if (!currentSelectedReceipt) return;
    const fullUuid = currentSelectedReceipt.transaction_uuid || currentSelectedReceipt.request_uuid || (`TX-2026-${currentSelectedReceipt.id}`);
    const notifySuccess = () => {
        if (typeof window.showToast === 'function') {
            window.showToast(`已复制流水凭证单号：${fullUuid}`, 'success');
        }
    };
    const notifyFail = () => {
        if (typeof window.showToast === 'function') {
            window.showToast('当前环境不支持自动剪贴板写入，请长按单号文本复制', 'info');
        }
    };

    if (navigator.clipboard && typeof navigator.clipboard.writeText === 'function') {
        navigator.clipboard.writeText(fullUuid).then(notifySuccess).catch(() => {
            if (_fallbackCopyText(fullUuid)) notifySuccess();
            else notifyFail();
        });
    } else if (_fallbackCopyText(fullUuid)) {
        notifySuccess();
    } else {
        notifyFail();
    }
}

window.openEnergyReceiptByIndex = openEnergyReceiptByIndex;
window.openEnergyReceipt = openEnergyReceipt;
window.closeEnergyReceipt = closeEnergyReceipt;
window.handleReceiptAction = handleReceiptAction;
window.copyCurrentReceiptUuid = copyCurrentReceiptUuid;

