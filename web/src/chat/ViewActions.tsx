import { useState } from 'react'
import type { Room } from '../contacts/workspace'
import { ApiError, describe, request } from '../session/api'

type Action = 'pin'|'mute'|'archive'|'clear'

export function ViewActions({room,refresh,report,deselect}: {
  room:Room;refresh:()=>Promise<boolean>;report:(s:string)=>void;deselect:()=>void
}) {
  const [busy,wait]=useState(false)
  const view=room.view
  async function change(action:Action,enabled:boolean) {
    if(busy) return
    if(action==='clear'&&!confirm('清空本人所有设备上截至当前末条的聊天记录？对方的记录不受影响，之后的新消息仍会保留。')) return
    wait(true)
    report('')
    let committed=false
    try {
      const joined=room.group?.joinedAfter??'0'
      const floor=BigInt(joined)>BigInt(view.clearedThrough)?joined:view.clearedThrough
      await request('conversations/'+room.id+'/view','PUT',{
        action,enabled,version:view.version,generation:room.group?.generation??'0',
        through:room.latest?.seq??floor,messageId:room.latest?.messageId??null
      },undefined,'v5')
      committed=true
    } catch(e) {report(describe(e))}
    finally {
      await refresh()
      wait(false)
      if(committed && action==='archive' && enabled) deselect()
    }
  }

  return <>
    <button disabled={busy} onClick={()=>change('pin',!view.pinned)}>{view.pinned?'取消置顶':'置顶会话'}</button>
    <button disabled={busy} onClick={()=>change('mute',!view.muted)}>{view.muted?'关闭免打扰':'消息免打扰'}</button>
    <button disabled={busy} onClick={()=>change('archive',!view.archived)}>{view.archived?'移回消息列表':'收起会话'}</button>
    <button className="danger" disabled={busy||!room.latest} onClick={()=>change('clear',true)}>清空聊天记录</button>
  </>
}

export function RecallButton({room,id,report,refresh}: {
  room:Room;id:string;report:(s:string)=>void;refresh:()=>Promise<boolean>
}) {
  const [busy,wait]=useState(false)
  async function retract() {
    if(!confirm('为所有人撤回这条消息？已保存的副本无法收回。')) return
    wait(true)
    report('')
    try {
      await request('conversations/'+room.id+'/messages/'+id+'/recall?generation='+
        (room.group?.generation??'0'),'PUT',{},undefined,'v5')
    } catch(e) {
      report(e instanceof ApiError && e.code==='RECALL_EXPIRED'?'超过两分钟，无法撤回':describe(e))
    } finally {await refresh();wait(false)}
  }
  return <button disabled={busy} onClick={retract}>撤回</button>
}
