import { useState } from 'react'
import { request, describe } from '../session/api'
import type { Person, Workspace } from './workspace'

type Found = Person & { allowed: boolean }
export type Change = (path: string, method: string, data: object) => Promise<void>

export function Panel({ workspace, change }: {workspace: Workspace; change: Change}) {
  const [query, search] = useState('')
  const [result, show] = useState<Found>()
  const [message, report] = useState('')
  const [busy, wait] = useState(false)
  const block = (p: Person) => <button className="quiet" onClick={() => {
    if (confirm('拉黑后将解除好友关系并终止申请，确定继续？'))
      void change('blocks/' + p.username, 'PUT', { blockVersion: p.blockVersion ?? '0' })
  }}>拉黑</button>
  return <>
    <h2>联系人</h2>
    <form onSubmit={async e => {
      e.preventDefault()
      wait(true); show(undefined); report('')
      try {
        const person = await request<Found>('directory/lookup', 'POST', { username: query })
        if (person.username) show(person)
        else report('未找到可添加的用户')
      } catch (err) { report(describe(err)) }
      finally { wait(false) }
    }}>
      <input placeholder="输入完整千言号" required value={query} onChange={e => {search(e.target.value); show(undefined)}}/>
      <button disabled={busy}>查找</button>
    </form>
    <span role="status">{message}</span>
    {result && <div className="row"><div>{result.peer}<p>@{result.username}</p></div>
      {result.allowed && !workspace.requests.some(p => p.username === result.username) &&
        !workspace.rooms.some(p => p.username === result.username && p.writable) &&
        !workspace.blocks.some(p => p.username === result.username) &&
        <button onClick={() => { void change('friend-requests', 'POST', {username:result.username}); show(undefined) }}>申请好友</button>}
      {result.username !== workspace.user.account && !workspace.blocks.some(p=>p.username===result.username) && block(result)}
    </div>}
    <h3>好友申请 · {workspace.requests.length}</h3>
    {workspace.requests.map(p => {
      const decide = (action: string) => change('friend-requests/' + p.id + '/decision', 'POST', {action})
      return <div className="row" key={p.id}>
        <div><b>{p.peer}</b><p>@{p.username} · {p.incoming ? '希望添加你' : '等待对方同意'}</p></div>
        {p.incoming ? <><button onClick={() => decide('accept')}>同意</button>
          <button className="quiet" onClick={() => decide('reject')}>拒绝</button></> :
          <button className="quiet" onClick={() => decide('withdraw')}>撤回</button>}
        {block(p)}
      </div>
    })}
    <h3>我的黑名单 · {workspace.blocks.length}</h3>
    {workspace.blocks.map(p => <div className="row" key={p.username}>
      <div>{p.peer}<p>@{p.username}</p></div>
      <button onClick={() => confirm('解除拉黑不会恢复好友关系，确定继续？') && change('blocks/' + p.username,'DELETE',{blockVersion:p.blockVersion})}>解除拉黑</button>
    </div>)}
  </>
}
