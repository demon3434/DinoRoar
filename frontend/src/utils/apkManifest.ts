/**
 * 浏览器端零依赖 APK 清单元数据解析工具（仅读取 ZIP 尾部目录与 AndroidManifest.xml）。
 *
 * 与服务端 `backend/app/services/apk_parser.py` 保持 1:1 协议一致：
 * - 通过 `file.slice()` 按需读取 EOCD、Central Directory 与压缩后的 `AndroidManifest.xml`，
 *   无需将整包读入内存（几十 MB 安装包仅读取约 36 KB，毫秒级完成）。
 * - 支持 Stored（0）与 Deflate（8，依赖浏览器原生 `DecompressionStream('deflate-raw')`）。
 * - 解析失败或运行环境不支持时抛出错误，由调用方优雅降级为服务端校验。
 */

export interface ParsedApkManifest {
  packageName: string
  versionCode: number
  versionName: string
  abiList: string[]
}

const SIG_EOCD = 0x06054b50
const SIG_CD_HEADER = 0x02014b50
const SIG_LOCAL_HEADER = 0x04034b50
const MAX_EOCD_SEARCH = 65557 // 22 字节固定头 + 65535 字节最大注释

// Android 二进制 XML（AXML）常量
const RES_STRING_POOL_TYPE = 0x0001
const RES_XML_TYPE = 0x0003
const RES_XML_START_ELEMENT_TYPE = 0x0102
const RES_XML_RESOURCE_MAP_TYPE = 0x0180
const FLAG_UTF8 = 0x0100

const ATTR_RES_VERSION_CODE = 0x0101021b
const ATTR_RES_VERSION_NAME = 0x0101021c
const ATTR_RES_VERSION_CODE_MAJOR = 0x01010576

const TYPE_STRING = 0x03
const TYPE_INT_DEC = 0x10
const TYPE_INT_HEX = 0x11

const utf8Decoder = new TextDecoder('utf-8')
const utf16leDecoder = new TextDecoder('utf-16le')

interface ManifestZipEntry {
  compressionMethod: number
  compressedSize: number
  localHeaderOffset: number
}

function readLength8(bytes: Uint8Array, pos: number): [number, number] {
  if (pos >= bytes.length) {
    throw new Error('APK 清单字符串池长度字段越界')
  }
  const first = bytes[pos]!
  pos += 1
  if (first & 0x80) {
    if (pos >= bytes.length) {
      throw new Error('APK 清单字符串池扩展长度字段越界')
    }
    const second = bytes[pos]!
    pos += 1
    return [((first & 0x7f) << 8) | second, pos]
  }
  return [first, pos]
}

function readLength16(view: DataView, pos: number, totalLen: number): [number, number] {
  if (pos + 2 > totalLen) {
    throw new Error('APK 清单 UTF-16 字符串池长度字段越界')
  }
  const first = view.getUint16(pos, true)
  pos += 2
  if (first & 0x8000) {
    if (pos + 2 > totalLen) {
      throw new Error('APK 清单 UTF-16 字符串池扩展长度字段越界')
    }
    const second = view.getUint16(pos, true)
    pos += 2
    return [((first & 0x7fff) << 16) | second, pos]
  }
  return [first, pos]
}

function parseStringPool(
  bytes: Uint8Array,
  view: DataView,
  chunkOffset: number,
  headerSize: number,
  chunkSize: number
): string[] {
  if (headerSize < 28 || chunkOffset + chunkSize > bytes.length) {
    throw new Error('APK 清单字符串池头信息损坏')
  }
  const stringCount = view.getUint32(chunkOffset + 8, true)
  const flags = view.getUint32(chunkOffset + 16, true)
  const stringsStart = view.getUint32(chunkOffset + 20, true)
  const isUtf8 = (flags & FLAG_UTF8) !== 0
  const offsetsPos = chunkOffset + headerSize
  const dataBase = chunkOffset + stringsStart
  const chunkEnd = chunkOffset + chunkSize

  if (offsetsPos + stringCount * 4 > chunkEnd) {
    throw new Error('APK 清单字符串偏移表越界')
  }

  const result: string[] = []
  for (let i = 0; i < stringCount; i++) {
    const strRelOffset = view.getUint32(offsetsPos + i * 4, true)
    let pos = dataBase + strRelOffset
    if (pos >= chunkEnd) {
      result.push('')
      continue
    }
    if (isUtf8) {
      // UTF-8 字符串前先存放 UTF-16 字符数，再存放 UTF-8 字节数
      ;[, pos] = readLength8(bytes, pos)
      const [byteLen, nextPos] = readLength8(bytes, pos)
      pos = nextPos
      if (pos + byteLen > chunkEnd) {
        throw new Error('APK 清单 UTF-8 字符串内容越界')
      }
      result.push(utf8Decoder.decode(bytes.subarray(pos, pos + byteLen)))
    } else {
      const [charLen, nextPos] = readLength16(view, pos, chunkEnd)
      pos = nextPos
      const byteLen = charLen * 2
      if (pos + byteLen > chunkEnd) {
        throw new Error('APK 清单 UTF-16 字符串内容越界')
      }
      result.push(utf16leDecoder.decode(bytes.subarray(pos, pos + byteLen)))
    }
  }
  return result
}

function parseResourceMap(
  view: DataView,
  chunkOffset: number,
  headerSize: number,
  chunkSize: number
): Map<number, number> {
  const payloadStart = chunkOffset + headerSize
  const payloadEnd = chunkOffset + chunkSize
  const count = Math.max(0, Math.floor((payloadEnd - payloadStart) / 4))
  const resMap = new Map<number, number>()
  for (let i = 0; i < count; i++) {
    resMap.set(i, view.getUint32(payloadStart + i * 4, true))
  }
  return resMap
}

function parseBinaryManifestXml(axmlBuffer: ArrayBuffer): {
  packageName: string
  versionCode: number
  versionName: string
} {
  const bytes = new Uint8Array(axmlBuffer)
  const view = new DataView(axmlBuffer)
  const totalLen = bytes.length
  if (totalLen < 8) {
    throw new Error('AndroidManifest.xml 内容过短')
  }
  const xmlType = view.getUint16(0, true)
  const xmlHeaderSize = view.getUint16(2, true)
  const xmlChunkSize = view.getUint32(4, true)
  if (xmlType !== RES_XML_TYPE) {
    throw new Error('AndroidManifest.xml 并非二进制 AXML 格式')
  }

  const parseEnd = xmlChunkSize >= xmlHeaderSize ? Math.min(totalLen, xmlChunkSize) : totalLen
  let offset = xmlHeaderSize
  let strings: string[] = []
  let resMap = new Map<number, number>()

  while (offset + 8 <= parseEnd) {
    const chunkType = view.getUint16(offset, true)
    const headerSize = view.getUint16(offset + 2, true)
    const chunkSize = view.getUint32(offset + 4, true)
    if (chunkSize < 8 || offset + chunkSize > totalLen) break

    if (chunkType === RES_STRING_POOL_TYPE) {
      strings = parseStringPool(bytes, view, offset, headerSize, chunkSize)
    } else if (chunkType === RES_XML_RESOURCE_MAP_TYPE) {
      resMap = parseResourceMap(view, offset, headerSize, chunkSize)
    } else if (chunkType === RES_XML_START_ELEMENT_TYPE) {
      const extOffset = offset + headerSize
      if (extOffset + 20 > offset + chunkSize) break
      const nameIdx = view.getInt32(extOffset + 4, true)
      const attrStart = view.getUint16(extOffset + 8, true)
      const attrSize = view.getUint16(extOffset + 10, true)
      const attrCount = view.getUint16(extOffset + 12, true)
      const tagName = nameIdx >= 0 && nameIdx < strings.length ? strings[nameIdx] : ''

      if (tagName === 'manifest') {
        let pkgName = ''
        let versionCodeMinor: number | null = null
        let versionCodeMajor = 0
        let versionName = ''
        let attrCursor = extOffset + attrStart
        const step = attrSize >= 20 ? attrSize : 20

        for (let i = 0; i < attrCount; i++) {
          if (attrCursor + 20 > offset + chunkSize) break
          const attrNameIdx = view.getInt32(attrCursor + 4, true)
          const rawValIdx = view.getInt32(attrCursor + 8, true)
          const typedType = view.getUint8(attrCursor + 15)
          const typedData = view.getUint32(attrCursor + 16, true)
          attrCursor += step

          const attrName = attrNameIdx >= 0 && attrNameIdx < strings.length ? strings[attrNameIdx] : ''
          const attrResId = resMap.get(attrNameIdx)

          if (attrName === 'package') {
            if (rawValIdx >= 0 && rawValIdx < strings.length) {
              pkgName = strings[rawValIdx]!.trim()
            } else if (typedType === TYPE_STRING && typedData < strings.length) {
              pkgName = strings[typedData]!.trim()
            }
          } else if (attrResId === ATTR_RES_VERSION_CODE || attrName === 'versionCode') {
            if (typedType === TYPE_INT_DEC || typedType === TYPE_INT_HEX) {
              versionCodeMinor = typedData
            } else if (rawValIdx >= 0 && rawValIdx < strings.length && /^\d+$/.test(strings[rawValIdx]!)) {
              versionCodeMinor = Number(strings[rawValIdx])
            }
          } else if (attrResId === ATTR_RES_VERSION_CODE_MAJOR || attrName === 'versionCodeMajor') {
            if (typedType === TYPE_INT_DEC || typedType === TYPE_INT_HEX) {
              versionCodeMajor = typedData
            }
          } else if (attrResId === ATTR_RES_VERSION_NAME || attrName === 'versionName') {
            if (rawValIdx >= 0 && rawValIdx < strings.length) {
              versionName = strings[rawValIdx]!.trim()
            } else if (typedType === TYPE_STRING && typedData < strings.length) {
              versionName = strings[typedData]!.trim()
            } else if (typedType === TYPE_INT_DEC || typedType === TYPE_INT_HEX) {
              versionName = String(typedData)
            }
          }
        }

        // 禁用 JS 位移 << 32（会自动对移位量取模 32），改用浮点乘法合并高低 32 位
        const fullVersionCode =
          versionCodeMinor !== null
            ? (versionCodeMajor >>> 0) * 0x100000000 + (versionCodeMinor >>> 0)
            : 0
        return { packageName: pkgName, versionCode: fullVersionCode, versionName }
      }
    }
    offset += chunkSize
  }

  throw new Error('未能从 AndroidManifest.xml 中定位 manifest 节点')
}

async function inflateRawBytes(compressedBuffer: ArrayBuffer): Promise<ArrayBuffer> {
  if (typeof DecompressionStream !== 'function') {
    throw new Error('当前浏览器不支持 DecompressionStream 解压')
  }
  const stream = new Blob([compressedBuffer])
    .stream()
    .pipeThrough(new DecompressionStream('deflate-raw'))
  return await new Response(stream).arrayBuffer()
}

export async function parseApkManifest(file: File | Blob): Promise<ParsedApkManifest> {
  if (file.size < 22) {
    throw new Error('文件过小，不是有效的 APK 归档包')
  }

  // 1. 定位 EOCD
  const tailSize = Math.min(file.size, MAX_EOCD_SEARCH)
  const tailBuffer = await file.slice(file.size - tailSize, file.size).arrayBuffer()
  const tailView = new DataView(tailBuffer)
  let eocdOffset = -1
  for (let pos = tailSize - 22; pos >= 0; pos--) {
    if (tailView.getUint32(pos, true) !== SIG_EOCD) continue
    const commentLen = tailView.getUint16(pos + 20, true)
    if (pos + 22 + commentLen === tailSize) {
      eocdOffset = pos
      break
    }
  }
  if (eocdOffset < 0) {
    throw new Error('未找到 ZIP EOCD 目录尾标识')
  }

  const cdSize = tailView.getUint32(eocdOffset + 12, true)
  const cdOffset = tailView.getUint32(eocdOffset + 16, true)
  if (cdOffset + cdSize > file.size) {
    throw new Error('APK 中央目录偏移越界')
  }

  // 2. 扫描 Central Directory，收集 ABI 列表并定位 AndroidManifest.xml
  const cdBuffer = await file.slice(cdOffset, cdOffset + cdSize).arrayBuffer()
  const cdBytes = new Uint8Array(cdBuffer)
  const cdView = new DataView(cdBuffer)
  const abiSet = new Set<string>()
  let manifestEntry: ManifestZipEntry | null = null
  let cursor = 0

  while (cursor + 46 <= cdBytes.length) {
    if (cdView.getUint32(cursor, true) !== SIG_CD_HEADER) break
    const compressionMethod = cdView.getUint16(cursor + 10, true)
    const compressedSize = cdView.getUint32(cursor + 20, true)
    const fileNameLen = cdView.getUint16(cursor + 28, true)
    const extraLen = cdView.getUint16(cursor + 30, true)
    const commentLen = cdView.getUint16(cursor + 32, true)
    const localHeaderOffset = cdView.getUint32(cursor + 42, true)
    const nameStart = cursor + 46
    const nameEnd = nameStart + fileNameLen
    if (nameEnd > cdBytes.length) break

    const name = utf8Decoder.decode(cdBytes.subarray(nameStart, nameEnd))
    if (name.startsWith('lib/')) {
      const parts = name.split('/')
      if (parts.length >= 3 && parts[1]) {
        abiSet.add(parts[1])
      }
    }
    if (name === 'AndroidManifest.xml') {
      manifestEntry = { compressionMethod, compressedSize, localHeaderOffset }
    }
    cursor = nameEnd + extraLen + commentLen
  }

  if (!manifestEntry) {
    throw new Error('APK 缺少 AndroidManifest.xml')
  }

  // 3. 按需读取 Local File Header 与清单数据块
  const lhEnd = Math.min(file.size, manifestEntry.localHeaderOffset + 30)
  const lhBuffer = await file.slice(manifestEntry.localHeaderOffset, lhEnd).arrayBuffer()
  const lhView = new DataView(lhBuffer)
  if (lhBuffer.byteLength < 30 || lhView.getUint32(0, true) !== SIG_LOCAL_HEADER) {
    throw new Error('AndroidManifest.xml 本地文件头损坏')
  }
  const lhNameLen = lhView.getUint16(26, true)
  const lhExtraLen = lhView.getUint16(28, true)
  const dataStart = manifestEntry.localHeaderOffset + 30 + lhNameLen + lhExtraLen
  const dataEnd = dataStart + manifestEntry.compressedSize
  if (dataEnd > file.size) {
    throw new Error('AndroidManifest.xml 压缩数据越界')
  }

  const rawData = await file.slice(dataStart, dataEnd).arrayBuffer()
  let axmlBuffer: ArrayBuffer
  if (manifestEntry.compressionMethod === 0) {
    axmlBuffer = rawData
  } else if (manifestEntry.compressionMethod === 8) {
    axmlBuffer = await inflateRawBytes(rawData)
  } else {
    throw new Error(`暂不支持的 ZIP 压缩方式：${manifestEntry.compressionMethod}`)
  }

  // 4. 解析二进制 AXML
  const parsed = parseBinaryManifestXml(axmlBuffer)
  if (!parsed.packageName || parsed.versionCode <= 0 || !parsed.versionName) {
    throw new Error('APK 清单缺少有效的包名或版本字段')
  }

  return {
    packageName: parsed.packageName,
    versionCode: parsed.versionCode,
    versionName: parsed.versionName,
    abiList: Array.from(abiSet).sort()
  }
}

