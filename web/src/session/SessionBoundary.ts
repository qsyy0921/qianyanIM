import { useCallback, useEffect, useLayoutEffect, useMemo, useRef, useState } from 'react'
import { ApiError, current, request, timing, type Session } from './api'
import { refreshQueue, validateRoom, type Room, type Workspace } from '../contacts/workspace'

export function announce(previous: string) {
  if (!previous || typeof BroadcastChannel === 'undefined') return
  const channel = new BroadcastChannel('qy-session')
  channel.postMessage(previous)
  channel.close()
}

export function useBoundary(user: Session, exit: () => void, active: string, opened: string) {
  const [workspace, set] = useState<Workspace>()
  const [paused, pause] = useState(!navigator.onLine)
  const [upgrade, setUpgrade] = useState(false)
  const [limited, limit] = useState(false)
  const chat = useRef<Room | undefined>(undefined)
  useLayoutEffect(() => {
    chat.current = workspace?.rooms.find(r => r.id === opened && r.writable)
  }, [workspace, opened])
  const selected = useRef('')
  const queue = useMemo(() => refreshQueue(async valid => {
    if (!navigator.onLine || current() !== user.sessionId) return false
    const start = performance.now()
    const room = selected.current
    try {
      const path = 'workspace' + (room ? '?activeRoom=' + encodeURIComponent(room) : '')
      const next = await request<Workspace>(path,'GET',undefined,AbortSignal.timeout(3000),'v5')
      if (!valid() || current() !== user.sessionId || !navigator.onLine) return false
      if (next.user.sessionId !== user.sessionId) { exit(); return false }
      next.rooms.forEach(validateRoom)
      if (next.rooms.some(r => r.acknowledged && r.id !== room) ||
          next.rooms.filter(r=>!r.view.muted).reduce((n,r) => n + BigInt(r.unread),0n).toString() !== next.totalUnread)
        throw new Error('会话快照不一致')
      limit(false)
      set(next)
      setUpgrade(false)
      pause(false)
      timing('workspace', start)
      return true
    } catch (err) {
      if (!valid() || current() !== user.sessionId) return false
      if (err instanceof ApiError && err.status === 401) exit()
      else {
        // Only a confirmed server outage may enter compose-only mode. A timeout,
        // stale login or invalid response still conceals the entire workspace.
        const open = chat.current
        if (open && navigator.onLine && err instanceof ApiError && err.status >= 500) {
          try {
            const signal = AbortSignal.timeout(2500)
            const session = await request<Session>('session','GET',undefined,signal)
            if (session.sessionId !== user.sessionId) { exit(); return false }
            if (open.group) await request('groups/'+open.id+'/messages?limit=1&generation='+open.group.generation,'GET',undefined,signal,'v4')
            else await request('conversations/'+open.id+'/messages?limit=1','GET',undefined,signal)
            if (!valid() || chat.current !== open || current() !== user.sessionId || !navigator.onLine) return false
            limit(true)
            pause(false)
            return false
          } catch (failure) {
            if (!valid() || current() !== user.sessionId) return false
            if (failure instanceof ApiError && failure.status === 401) { exit(); return false }
          }
        }
        setUpgrade(err instanceof ApiError && [404,426].includes(err.status))
        pause(true)
      }
      return false
    }
  }), [user, exit])
  useLayoutEffect(()=>{
    if(workspace && !paused && document.visibilityState==='visible')
      document.documentElement.classList.remove('rechecking')
  },[workspace,paused])
  const refresh = useCallback(() => queue(), [queue])
  const afterChange = useCallback(() => queue(true), [queue])
  const conceal = useCallback(() => {
    set(old => old && ({...old, rooms:old.rooms.map(r => r.acknowledged ? {...r,acknowledged:null} : r)}))
  }, [])
  useLayoutEffect(() => {
    selected.current = active
    conceal()
    void afterChange()
  }, [active, afterChange, conceal])

  useEffect(() => {
    const timeout = window.setTimeout(exit, Math.max(0, user.expiresAt - user.serverTime))
    const timer = window.setInterval(refresh, 5000)
    const channel = typeof BroadcastChannel !== 'undefined' ? new BroadcastChannel('qy-session') : undefined
    if (channel) channel.onmessage = e => { if (e.data === user.sessionId) exit() }
    const offline = () => { pause(true); conceal(); void afterChange() }
    const hide = () => { document.documentElement.classList.add('rechecking'); conceal() }
    const show = async () => {
      if (document.visibilityState === 'visible') await afterChange()
    }
    const resume = () => { if (document.visibilityState === 'visible') void refresh() }
    const controller = new AbortController()
    const options = {signal:controller.signal}
    window.addEventListener('offline', offline, options)
    window.addEventListener('online', show, options)
    window.addEventListener('focus', resume, options)
    window.addEventListener('pagehide', hide, options)
    window.addEventListener('pageshow', show, options)
    document.addEventListener('visibilitychange', resume, options)
    return () => {
      channel?.close()
      controller.abort()
      document.documentElement.classList.remove('rechecking')
      clearInterval(timer)
      clearTimeout(timeout)
    }
  }, [user, exit, refresh, afterChange, conceal])
  return { workspace, paused, limited, refresh, afterChange, upgrade }
}
