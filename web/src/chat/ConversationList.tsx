import { useEffect, useState } from 'react'
import { Pin, BellOff } from 'lucide-react'
import type { Room, Workspace } from '../contacts/workspace'

export const draftKey = (id: string, epoch: string) => id + ':' + epoch
export function summary(last: {mine: boolean;preview: string} | null) {
  return last ? (last.mine ? '我：' : '') + last.preview : '暂无消息'
}

function badge(value: string) {
  return value === '0' ? null : <span className="badge" aria-label={value+' 条未读'}>{value}</span>
}

function localTime(at: number) {
  const date = new Date(at)
  return date.toDateString() === new Date().toDateString()
    ? date.toLocaleTimeString('zh-CN',{hour:'2-digit',minute:'2-digit',hour12:false})
    : date.toLocaleDateString('zh-CN',{month:'numeric',day:'numeric'})
}

export function ConversationList({workspace, active, choose}: {
  workspace: Workspace; active?: string; choose: (row: Room) => void
}) {
  const [expanded,show]=useState(false)
  const archived=workspace.rooms.filter(r=>r.view.archived)
  useEffect(()=>{if(archived.length===0) show(false)},[archived.length])
  const visible=expanded?workspace.rooms:workspace.rooms.filter(r=>!r.view.archived)
  return <>
    <h3>消息 {badge(workspace.totalUnread)}
      {archived.length>0&&<button className="archive" onClick={()=>show(!expanded)}>
        {expanded?'隐藏已收起':'已收起 '+archived.length}</button>}
    </h3>
    <div className="rooms">{visible.map(r => <button key={r.id} data-room={r.id}
        aria-pressed={r.id===active} className={'contact' + (r.id===active ? ' selected' : '')}
        onClick={() => choose(r)}>
      <i>{[...r.peer][0]}</i>
      <div className="summary">
        <div><b>{r.peer}</b>
          {r.view.pinned&&<Pin size={13} aria-label="已置顶"/>}
          {r.view.muted&&<BellOff size={13} aria-label="免打扰"/>}{r.latest && <time>{localTime(r.latest.createdAt)}</time>}</div>
        <p>{r.view.archived?'已收起 · ':''}{r.group?'群聊 · '+r.group.members.length+' 人':'@'+r.username}{r.writable ? '' : ' · 只读'}</p>
        <div className={r.view.muted?'muted':''}><p data-testid="preview">{summary(r.latest)}</p>{badge(r.unread)}</div>
      </div>
    </button>)}</div>
  </>
}
