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

