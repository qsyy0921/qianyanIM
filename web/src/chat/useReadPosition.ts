import { useCallback, useEffect, useLayoutEffect, useRef, useState } from 'react'
import { current, request } from '../session/api'
import type { Room } from '../contacts/workspace'
import type { Timeline } from './store'

type Conditions = {
  online:boolean; focused:boolean; visible:boolean; uncovered:boolean; complete:boolean; atBottom:boolean
}
export function canRead(conditions: Conditions) {
  return Object.values(conditions).every(Boolean)
}

export function useReadPosition(room:Room,timeline:Timeline,tail:string|undefined,online:boolean,
                                session:string,refresh:()=>Promise<boolean>) {
  const feed=useRef<HTMLDivElement>(null)
  const following=useRef(true)
  const initialized=useRef(false)
  const sending=useRef(false)
  const confirmed=useRef(0n)
  const [away,setAway]=useState(false)
  const [retry,setRetry]=useState(0)
  const last=timeline.messages.at(-1)
  const jump=useCallback(()=>{
    const el=feed.current
    if(el) {
      el.scrollTop=el.scrollHeight
      following.current=true
      setAway(false)
      setRetry(n=>n+1)
    }
  },[])

  useLayoutEffect(()=>{
    const el=feed.current
    if(!el || !tail || last?.messageId!==tail) return
    if(!initialized.current) {
      initialized.current=true
      const start=room.firstUnreadSeq && el.querySelector<HTMLElement>('[data-seq="'+room.firstUnreadSeq+'"]')
      if(start) el.scrollTop+=start.getBoundingClientRect().top-el.getBoundingClientRect().top
      else el.scrollTop=el.scrollHeight
      following.current=el.scrollHeight-el.clientHeight-el.scrollTop<3
      setAway(!following.current)
    } else if(following.current) el.scrollTop=el.scrollHeight
  },[last?.messageId,tail,room.firstUnreadSeq])

  useEffect(()=>{
    const el=feed.current
    if(!el) return
    const menu=el.parentElement?.querySelector('details')
    let live=true
    let timer:number|undefined
    let frame:number
    const check=async ()=>{
      if(!live || !last || !initialized.current || sending.current || current()!==session ||
          BigInt(last.seq)<=BigInt(room.readThrough) || BigInt(last.seq)<=confirmed.current) return
      const marker=el.querySelector('[data-seq="'+last.seq+'"]')?.getBoundingClientRect()
      const area=el.getBoundingClientRect()
      if(!canRead({
        online:online && navigator.onLine,
        focused:document.hasFocus(),
        visible:document.visibilityState==='visible',
        uncovered:!menu?.open && !document.documentElement.classList.contains('rechecking'),
        complete:tail===last.messageId && last.seq===timeline.cursor && room.latest?.messageId===last.messageId,
        atBottom:!!marker && marker.bottom>area.top && marker.bottom<=area.bottom+1
      })) return
      sending.current=true
      let saved=false
      try {
        const target={throughSeq:last.seq,throughMessageId:last.messageId}
        const reply=room.group
          ? await request<{readThrough:string}>('groups/'+room.id+'/read-position','PUT',
              {...target,generation:room.group.generation},undefined,'v4')
          : await request<{readThrough:string}>('conversations/'+room.id+'/read-position','PUT',target,undefined,'v3')
        confirmed.current=BigInt(reply.readThrough)
        saved=true
      } catch { /* The next workspace read distinguishes a lost reply from an uncommitted write. */ }
      const verified=await refresh()
      sending.current=false
      if(saved && verified) setRetry(n=>n+1)
      else if(live) timer=window.setTimeout(()=>setRetry(n=>n+1),1500)
    }
    const schedule=()=>{
      cancelAnimationFrame(frame)
      frame=requestAnimationFrame(()=>void check())
    }
    const scroll=()=>{
      following.current=el.scrollHeight-el.clientHeight-el.scrollTop<3
      setAway(!following.current)
      schedule()
    }
    const resize=new ResizeObserver(schedule)
    resize.observe(el)
    el.addEventListener('scroll',scroll)
    window.addEventListener('focus',schedule)
    document.addEventListener('visibilitychange',schedule)
    menu?.addEventListener('toggle',schedule)
    schedule()
    return ()=>{
      live=false
      resize.disconnect()
      cancelAnimationFrame(frame)
      clearTimeout(timer)
      el.removeEventListener('scroll',scroll)
      window.removeEventListener('focus',schedule)
      document.removeEventListener('visibilitychange',schedule)
      menu?.removeEventListener('toggle',schedule)
    }
  },[session,room,last,tail,online,refresh,retry,timeline.cursor])
  return {feed,away,jump}
}
