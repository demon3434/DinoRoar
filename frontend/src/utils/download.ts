/**
 * 触发浏览器下载二进制 Blob 文件。
 */
export function triggerBlobDownload(
  data: BlobPart,
  filename: string,
  mimeType = 'application/zip'
) {
  const blob = new Blob([data], { type: mimeType })
  const url = URL.createObjectURL(blob)
  const link = document.createElement('a')
  link.href = url
  link.download = filename
  link.click()
  URL.revokeObjectURL(url)
}

/**
 * 通过浏览器原生下载管理器流式下载服务端文件（避免大文件 Blob 吃满前端内存）。
 */
export function triggerNativeUrlDownload(url: string, filename?: string) {
  const link = document.createElement('a')
  link.href = url
  if (filename) {
    link.download = filename
  }
  link.rel = 'noopener'
  link.style.display = 'none'
  document.body.appendChild(link)
  link.click()
  document.body.removeChild(link)
}
