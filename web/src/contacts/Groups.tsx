import { useRef, useState } from 'react'
import { request, describe } from '../session/api'
import type { Room, Workspace } from './workspace'

export function Groups({workspace,room,refresh,choose,close}: {
  workspace:Workspace; room?:Room; refresh:()=>Promise<boolean>; choose:(id:string)=>void; close:()=>void
}) {
  const group=room?.group
  const owner=workspace.user.account===group?.owner
  const [name,setName]=useState(room?.peer??'')
  const [busy,wait]=useState(false)
  const [status,report]=useState('')
  const pending=useRef(new Map<string,string>())

  async function apply(action:string,data:object={}) {
    if(busy) return
    wait(true)
    report('')
    const body={action,groupId:room?.id,...data}
    const key=JSON.stringify(body)
    const operationId=pending.current.get(key)??crypto.randomUUID()
    pending.current.set(key,operationId)
    try {
      const {result}=await request<{result:string}>('groups','POST',{...body,operationId},undefined,'v4')
      pending.current.delete(key)
      if(!await refresh()) { report('已提交，等待网络恢复后核对'); return }
      if(action==='create'||action==='accept') choose(result)
      else if(action==='leave'||action==='dissolve') close()
      else report(action==='invite'?'邀请已发送':'已更新')
    } catch(error) { report(describe(error)); await refresh() }
    finally { wait(false) }
  }

  return <>
    <h2>{room?.peer??'群聊'}</h2>
    <p>{group?'仅能查看本次加入后的消息。退出后将无法查看群记录。':'创建群聊，邀请好友加入。每个群最多 20 人。'}</p>
    {(!group||owner) && <form onSubmit={e=>{e.preventDefault();void apply(group?'rename':'create',{name})}}>
      <input required placeholder="群名称" aria-label="群名称" value={name} onChange={e=>setName(e.target.value)}/>
      <button disabled={busy||!name.trim()||[...name.trim()].length>32}>{group?'修改群名':'创建群聊'}</button>
    </form>}
    <span role="status">{status}</span>
    {!group ? <>
      <h3>群邀请</h3>
      {!workspace.invitations.length&&<p>暂无邀请</p>}
      {workspace.invitations.map(i=>{
        const invitation={groupId:i.groupId,invitationId:i.id}
        return <div className="row" key={i.id}>
          <div>{i.name}<p>@{i.owner} 邀请你加入</p></div>
          <button disabled={busy} onClick={()=>apply('accept',invitation)}>加入</button>
          <button className="quiet" disabled={busy} onClick={()=>apply('reject',invitation)}>拒绝</button>
        </div>
      })}
      <h3>我的群聊</h3>
      {workspace.rooms.filter(r=>r.group).map(r=><div className="row" key={r.id}>
        <div>{r.peer}<p>{r.group!.members.length} 人</p></div>
        <button className="quiet" onClick={()=>choose(r.id)}>打开</button>
      </div>)}
    </> : <>
      <h3>群成员 · {group.members.length} / 20</h3>
      {group.members.map(m=><div className="row" key={m.username}>
        <div>{m.name}{group.owner===m.username?' · 群主':''}<p>@{m.username}</p></div>
        {owner && m.username!==group.owner && <button disabled={busy} className="quiet"
          onClick={()=>confirm('移除 @'+m.username+'？对方将无法查看群记录。') &&
            apply('remove',{username:m.username,generation:m.generation})}>移除</button>}
      </div>)}
      {owner && <>
        <h3>邀请好友</h3>
        {workspace.rooms.filter(r=>!r.group && r.writable && !group.members.some(m=>m.username===r.username))
          .map(r=><div className="row" key={r.id}><div>{r.peer}<p>@{r.username}</p></div>
            <button disabled={busy||group.members.length>=20} onClick={()=>apply('invite',{username:r.username})}>邀请</button></div>)}
      </>}
      <div className="row"><button className="quiet danger" disabled={busy} onClick={()=>{
        if(owner) { if(confirm('解散后所有成员都将失去群聊访问权。确定解散？')) void apply('dissolve') }
        else if(confirm('退出后将无法查看群聊历史。确定退出？')) void apply('leave',{generation:group.generation})
      }}>{owner?'解散群聊':'退出群聊'}</button></div>
    </>}
  </>
}
