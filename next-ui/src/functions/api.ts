/** 统一的 JSON 请求包装：credentials 默认带上，非 2xx 抛错。 */
export async function apiJson<T>(path: string, init?: RequestInit): Promise<T> {
  const headers = new Headers(init?.headers)
  // 有字符串 body 且没显式声明类型时补 JSON，避免 Spring 端 415
  if (typeof init?.body === 'string' && !headers.has('Content-Type')) {
    headers.set('Content-Type', 'application/json')
  }
  // 统一超时 60s（调用方没传 signal 时生效）：挂起的请求不会把页面轮询/加载卡死
  const signal = init?.signal ?? AbortSignal.timeout(60_000)
  const res = await fetch(path, { credentials: 'same-origin', ...init, headers, signal })
  if (!res.ok) {
    // 把后端给的 message 带出来，失败态能直接看原因
    let detail = ''
    try {
      const body = (await res.json()) as { message?: string; error?: string }
      detail = body.message || body.error || ''
    } catch {
      /* 非 JSON 错误体 */
    }
    throw new Error(`HTTP ${res.status}${detail ? `: ${detail}` : ''}`)
  }
  return (await res.json()) as T
}
