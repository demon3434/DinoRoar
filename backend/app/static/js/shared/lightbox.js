/**
 * 孩子端画布大图 Lightbox 预览共用模块
 * 严格遵循 mousedown + click 双事件防拖拽误触及 Escape 键关闭约定
 */

let lightboxScale = 1;
let lightboxTranslateX = 0;
let lightboxTranslateY = 0;
let lightboxIsDragging = false;
let lightboxStartX = 0;
let lightboxStartY = 0;
let lightboxBackdropDown = false;
let lightboxOnClose = null;

function openLightbox(imageUrl, title, onClose) {
    const overlay = document.getElementById('lightboxOverlay');
    const img = document.getElementById('lightboxImage');
    const titleEl = document.getElementById('lightboxTitle');
    if (!overlay || !img) return;

    lightboxOnClose = typeof onClose === 'function' ? onClose : null;
    img.src = imageUrl;
    if (titleEl) titleEl.textContent = title || '画布预览';

    resetLightboxZoom();
    overlay.style.display = 'flex';
}

function closeLightbox() {
    const overlay = document.getElementById('lightboxOverlay');
    if (overlay) overlay.style.display = 'none';
    if (lightboxOnClose) {
        const cb = lightboxOnClose;
        lightboxOnClose = null;
        cb();
    }
}

function zoomIn() {
    lightboxScale = Math.min(lightboxScale + 0.25, 4.0);
    updateLightboxTransform();
}

function zoomOut() {
    lightboxScale = Math.max(lightboxScale - 0.25, 0.5);
    updateLightboxTransform();
}

function resetLightboxZoom() {
    lightboxScale = 1;
    lightboxTranslateX = 0;
    lightboxTranslateY = 0;
    updateLightboxTransform();
}

function updateLightboxTransform() {
    const img = document.getElementById('lightboxImage');
    const zoomLevelEl = document.getElementById('lightboxZoomLevel');
    if (!img) return;

    img.style.transform = `translate(${lightboxTranslateX}px, ${lightboxTranslateY}px) scale(${lightboxScale})`;
    img.style.cursor = lightboxIsDragging ? 'grabbing' : 'grab';
    if (zoomLevelEl) {
        zoomLevelEl.textContent = `${Math.round(lightboxScale * 100)}%`;
    }
}

function initLightboxEvents() {
    const overlay = document.getElementById('lightboxOverlay');
    const content = document.getElementById('lightboxContent');
    const img = document.getElementById('lightboxImage');
    if (!overlay || !content || !img) return;

    const closeBtn = document.getElementById('lightboxCloseBtn');
    if (closeBtn) closeBtn.onclick = closeLightbox;

    // 遮罩关闭防拖拽误触：mousedown 与 click 均落在空白遮罩才关闭
    overlay.addEventListener('mousedown', (e) => {
        lightboxBackdropDown = (e.target === overlay || e.target === content);
    });
    overlay.addEventListener('click', (e) => {
        if ((e.target === overlay || e.target === content) && lightboxBackdropDown) {
            closeLightbox();
        }
        lightboxBackdropDown = false;
    });

    document.addEventListener('keydown', (e) => {
        if (e.key === 'Escape' && overlay.style.display === 'flex') {
            closeLightbox();
        }
    });

    const zoomInBtn = document.getElementById('lightboxZoomIn');
    const zoomOutBtn = document.getElementById('lightboxZoomOut');
    const resetBtn = document.getElementById('lightboxResetZoom');

    if (zoomInBtn) zoomInBtn.onclick = zoomIn;
    if (zoomOutBtn) zoomOutBtn.onclick = zoomOut;
    if (resetBtn) resetBtn.onclick = resetLightboxZoom;

    content.addEventListener('wheel', (e) => {
        e.preventDefault();
        if (e.deltaY < 0) zoomIn();
        else zoomOut();
    }, { passive: false });

    content.addEventListener('mousedown', (e) => {
        if (e.target !== img) return;
        e.preventDefault();
        lightboxIsDragging = true;
        lightboxStartX = e.clientX - lightboxTranslateX;
        lightboxStartY = e.clientY - lightboxTranslateY;
        updateLightboxTransform();
    });

    document.addEventListener('mousemove', (e) => {
        if (!lightboxIsDragging) return;
        lightboxTranslateX = e.clientX - lightboxStartX;
        lightboxTranslateY = e.clientY - lightboxStartY;
        updateLightboxTransform();
    });

    document.addEventListener('mouseup', () => {
        if (lightboxIsDragging) {
            lightboxIsDragging = false;
            updateLightboxTransform();
        }
    });
}

