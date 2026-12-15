import { ApiBaseUrl } from '@/api/base'

export function bookReaderUrl(
  bookId: string | undefined,
  epub: boolean,
  incognito: boolean = false,
  readListId?: string,
): string | undefined {
  if (!bookId) return undefined
  // 2026-12-15：漫画与 EPUB 统一走 next-ui 的 /reader/:id，阅读器按 mediaType 自动分流
  // （EPUB 的 epub 参数只保留在签名里兼容调用方）
  void epub
  let url = `${ApiBaseUrl.noSlash}/reader/${bookId}?incognito=${incognito}`
  if (readListId) url += `&readListId=${readListId}`
  return url
}

export function oauth2LoginUrl(registrationId: string | undefined): string | undefined {
  if (registrationId) return `${ApiBaseUrl.noSlash}/oauth2/authorization/${registrationId}`
}
