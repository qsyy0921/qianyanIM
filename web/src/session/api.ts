export type Session = {
  account: string
  name: string
  expiresAt: number
  sessionId: string
  serverTime: number
}

let binding = ''
let activity = new AbortController()
export function bind(id: string) {
  if (binding !== id) {
    activity.abort()
    activity = new AbortController()
    binding = id
  }
}
export function current() { return binding }

export function validate(username: string, displayName: string, password: string) {
  if (!/^[a-zA-Z][a-zA-Z0-9_]{4,23}$/.test(username.trim())) return '千言号需为 5 至 24 位，以字母开头，仅含字母、数字或下划线'
  if (!displayName.trim() || [...displayName.trim()].length > 24 || /[\u0000-\u001f\u007f-\u009f]/.test(displayName)) return '昵称需为 1 至 24 个字符，不含控制字符'
  if (!password.trim() || [...password].length < 15 || new TextEncoder().encode(password).length > 72) return '密码至少 15 个字符，最多 72 字节，不能全为空白'
  return ''
}

export function describe(error: unknown) {
  if (error instanceof ApiError) {
    if (error.status === 429) return '操作频繁，请在 ' + error.wait + ' 秒后重试'
    if (error.status === 401) return '账号或密码有误'
    if (error.code === 'UNAVAILABLE') return '千言号不可用，请更换或登录核对'
    if (error.code === 'REGISTRATION_CLOSED') return '暂未开放注册'
    if (error.status === 426) return '请刷新页面升级'
    if (error.status === 403) return '暂时无法执行此操作'
    if (error.status === 409) return '状态已变更，请刷新核对'
    if (error.status === 422) return '请检查输入格式'
  }
  return '结果尚未确认，请刷新核对'
}

export class ApiError extends Error {
  constructor(public status: number, public code: string, public wait = 1) {
    super(code)
  }
}

export function sequence(value: unknown): bigint {
  if (typeof value !== 'string' || !/^(0|[1-9][0-9]{0,18})$/.test(value) || BigInt(value) > 9223372036854775807n)
    throw new Error('无效的消息序号')
  return BigInt(value)
}

export async function request<T>(path: string, method = 'GET', data?: unknown, signal?: AbortSignal, version: 'v2' | 'v3' | 'v4' | 'v5' = 'v2'): Promise<T> {
  const timeout = AbortSignal.timeout(8000)
  const response = await fetch('/api/' + version + '/' + path, {
    method,
    signal: AbortSignal.any([timeout, activity.signal, ...(signal ? [signal] : [])]),
    headers: { 'Content-Type': 'application/json', 'X-QY-Request': '1', ...(binding ? { 'X-QY-Session': binding } : {}) },
    body: data === undefined ? undefined : JSON.stringify(data),
  })
  const result = await response.text()
  let parsed
  try { parsed = result ? JSON.parse(result) : null }
  catch { throw new ApiError(response.status, 'OUTCOME_UNKNOWN') }
  if (!response.ok) throw new ApiError(response.status, parsed?.code ?? 'OUTCOME_UNKNOWN', Number(response.headers.get('Retry-After')) || 1)
  return parsed as T
}

export function timing(phase: 'confirmation' | 'recovery' | 'workspace' | 'cleanup', start: number, clientId?: string) {
  void request('timing', 'POST', { phase, millis: Math.round(performance.now() - start), clientId })
    .catch(() => {}) // Telemetry failures must not change message state.
}
