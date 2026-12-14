/** 统一的 JSON 请求包装：credentials 默认带上，非 2xx 抛错。 */
export async function apiJson<T>(path: string, init?: RequestInit): Promise<T> {
  const headers = new Headers(init?.headers)
  // 有字符串 body 且没显式声明类型时补 JSON，避免 Spring 端 415
  if (typeof init?.body === 'string' && !headers.has('Content-Type')) {
    headers.set('Content-Type', 'application/json')
  }
  const res = await fetch(path, { credentials: 'same-origin', ...init, headers })
  if (!res.ok) throw new Error(`HTTP ${res.status}`)
  return (await res.json()) as T
}
