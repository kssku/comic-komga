import { ApiBaseUrl } from '@/api/base'

export function bookReaderUrl(
  bookId: string | undefined,
  epub: boolean,
  incognito: boolean = false,
  readListId?: string,
): string | undefined {
  if (!bookId) return undefined
  // 2026-12-15：漫画（非 EPUB）走 next-ui 自己的阅读器 /reader/:id；
  // EPUB 阅读器仍在经典 UI 里（/classic/book/:id/read-epub），下一步再迁。
  if (epub) {
    let url = `${ApiBaseUrl.noSlash}/classic/book/${bookId}/read-epub?incognito=${incognito}`
    if (readListId) url += `&context=READLIST&contextId=${readListId}`
    return url
  }
  let url = `${ApiBaseUrl.noSlash}/reader/${bookId}?incognito=${incognito}`
  if (readListId) url += `&readListId=${readListId}`
  return url
}

export function oauth2LoginUrl(registrationId: string | undefined): string | undefined {
  if (registrationId) return `${ApiBaseUrl.noSlash}/oauth2/authorization/${registrationId}`
}
