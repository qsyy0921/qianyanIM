import type { ChatStore, Timeline, Message } from '../chat/store'
import { ApiError, request, timing, current } from '../session/api'

type Page = { items: Message[]; nextCursor: string; highWatermark: string; hasMore: boolean }
export type Connection = 'connecting' | 'online' | 'offline' | 'syncing'

export function completeTail(snapshot: Timeline, high: string) {
  const last=snapshot.messages.at(-1)
  return snapshot.cursor===high && last?.seq===high ? last : undefined
}

export function contiguous(items:Message[], after:string, next:string) {
  const unique=new Map<string,Message>()
  for(const m of items) {
    const prior=unique.get(m.seq)
    if(prior && prior.messageId!==m.messageId) throw new Error('消息序号冲突')
    unique.set(m.seq,m)
  }
  const page=[...unique.values()].sort((a,b)=>BigInt(a.seq)<BigInt(b.seq)?-1:1)
  if(page.some((item,i)=>BigInt(item.seq)!==BigInt(after)+BigInt(i+1)) ||
      BigInt(next)!==BigInt(after)+BigInt(page.length))
    throw new Error('历史分页不连续')
  return page
}

export function connect(room: string, store: ChatStore, update: (state: Timeline) => void,
                        status: (state: Connection) => void, expire: () => void, warn: (s: string) => void,
                        writable: boolean, refresh: () => Promise<boolean>, complete: (id?:string) => void, generation?:string) {
  const controller = new AbortController()
  const { signal } = controller
  let socket: WebSocket | undefined
  let timer: number | undefined
  let lastSeen = 0
  let backoff = 250
  let subscribed = false
  let pendingSync = false
  let syncing = false
  let offlineAt: number | undefined

  async function sync() {
    pendingSync = true
    if (syncing || !subscribed || signal.aborted) return
    syncing = true
    complete()
    try {
      let snapshot = await store.read()
      if (!signal.aborted) update(snapshot)
      while (pendingSync && subscribed && !signal.aborted) {
        pendingSync = false
        let high: string | undefined
        let more = true
        while (more && subscribed && !signal.aborted) {
          const query = new URLSearchParams({ after: String(snapshot.cursor) })
          if (high !== undefined) query.set('until', String(high))
          if(generation) query.set('generation',generation)
          const page: Page = generation
            ? await request('groups/'+room+'/messages?'+query,'GET',undefined,signal,'v4')
            : await request('conversations/' + room + '/messages?' + query, 'GET', undefined, signal)
          if (signal.aborted) return
          const items=contiguous(page.items,snapshot.cursor,page.nextCursor)
          if ((high!==undefined && page.highWatermark!==high) ||
              BigInt(page.nextCursor)>BigInt(page.highWatermark) || (page.hasMore && !items.length) ||
              page.hasMore !== (BigInt(page.nextCursor)<BigInt(page.highWatermark)))
            throw new Error('历史分页不连续')
          snapshot = await store.merge(items, page.nextCursor)
          if (!signal.aborted) update(snapshot)
          high = page.highWatermark
          more = page.hasMore
        }
        if (high && !pendingSync && subscribed && !signal.aborted)
          complete(completeTail(snapshot,high)?.messageId)
      }
      if (subscribed && !signal.aborted) {
        if (offlineAt !== undefined) timing('recovery', offlineAt)
        offlineAt = undefined
        status('online')
        backoff = 250
      }
    } catch (error) {
      if (signal.aborted) return
      if (error instanceof ApiError && error.status === 401) return expire()
      if (error instanceof Error && error.message === 'UPGRADE_BLOCKED') warn('请关闭其他旧版千言页面后刷新')
      if (error instanceof DOMException && !['TimeoutError','AbortError'].includes(error.name)) {
        warn('无法保存聊天记录，请检查浏览器存储空间')
      }
      status('offline')
      socket?.close()
    } finally {
      syncing = false
    }
  }

  let opening = false
  async function open() {
    window.clearTimeout(timer)
    if (signal.aborted || !navigator.onLine || (socket && socket.readyState < 2)) return
    if (opening) return
    opening = true
    const valid = await refresh()
    opening = false
    if (signal.aborted) return
    if (!valid) {
      status('offline')
      timer = window.setTimeout(open, 2000)
      return
    }
    if (!writable) {
      subscribed = true
      void sync()
      return
    }
    const scheme = location.protocol === 'https:' ? 'wss:' : 'ws:'
    const params=new URLSearchParams({room,session:current()})
    if(generation) params.set('generation',generation)
    const active = new WebSocket(scheme + '//' + location.host + (generation?'/ws/v4?':'/ws/v2?') + params)
    socket = active
    lastSeen = Date.now()
    active.onmessage = ({data}) => {
      if (socket !== active || signal.aborted) return
      lastSeen = Date.now()
      if (data === 'pong') return
      if (data === 'ready') {
        subscribed = true
        status('syncing')
      } else void refresh()
      void sync()
    }
    active.onclose = () => {
      if (signal.aborted || socket !== active) return
      subscribed = false
      offlineAt ??= performance.now()
      status('offline')
      void request('session', 'GET', undefined, signal).catch(error => {
        if (!signal.aborted && error instanceof ApiError && error.status === 401) expire()
      })
      timer = window.setTimeout(open, Math.min(5000, backoff * (1 + Math.random())))
      backoff = Math.min(backoff * 2, 5000)
    }
  }
  window.addEventListener('offline', () => {
    offlineAt ??= performance.now()
    status('offline')
    subscribed = false
    socket?.close()
  }, { signal })
  window.addEventListener('online', open, { signal })
  document.addEventListener('visibilitychange', () => {
    if (document.visibilityState === 'visible') {
      void open()
    }
  }, { signal })
  const heartbeat = window.setInterval(() => {
    if (!writable) return
    if (Date.now() - lastSeen > 9000) socket?.close()
    else if (socket?.readyState === WebSocket.OPEN) socket.send('ping')
  }, 3000)
  const reconcile = window.setInterval(() => void sync(), 10000)
  open()
  return () => {
    controller.abort()
    window.clearInterval(heartbeat)
    window.clearInterval(reconcile)
    window.clearTimeout(timer)
    socket?.close()
  }
}
