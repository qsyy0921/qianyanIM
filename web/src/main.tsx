import { useCallback, useEffect, useRef, useState } from 'react'
import { createRoot } from 'react-dom/client'
import { Users, Monitor, ArrowRight, LogOut, MessageCircleMore, RotateCw, Send, WifiOff } from 'lucide-react'
import { SessionList } from './session/SessionList'
import { Groups } from './contacts/Groups'
import { Panel, type Change } from './contacts/Panel'
import { canRetry, type Room } from './contacts/workspace'
import { useBoundary, announce } from './session/SessionBoundary'
import { bind, current, validate, describe, ApiError, request, type Session } from './session/api'
import { ChatStore, newDraft, type Draft, type Message, type Timeline } from './chat/store'
import { submit } from './chat/send'
import { connect, type Connection } from './sync/channel'
import { ConversationList, draftKey } from './chat/ConversationList'
import { MessageStatus } from './chat/MessageStatus'
import { ViewActions, RecallButton } from './chat/ViewActions'
import { ReceiptSettings } from './chat/ReceiptSettings'
import { useReadPosition } from './chat/useReadPosition'
import './style.css'

function Brand() {
  return <strong className="brand"><i><MessageCircleMore size={26}/></i>千言</strong>
}

function Login({ enter }: { enter: (s: Session) => void }) {
  const [preview, setPreview] = useState('')
  const [register, setRegister] = useState(false)
  const [error, setError] = useState('')
  const [busy, setBusy] = useState(false)
  return <main className="login"><section className="intro">
    <Brand/>
    <div className="art" aria-hidden><div className="orbit"/><div className="bubble">•••</div><div className="bubble back">✳</div></div>
    <h1>千言万语，从你好开始。</h1>
  </section><form onSubmit={async e => {
    e.preventDefault()
    setBusy(true)
    const form = e.currentTarget
    const { username, displayName, password } = Object.fromEntries(new FormData(form)) as Record<string,string>
    try {
      if (register) {
        const warning = validate(username, displayName, password)
        if (warning) return setError(warning)
        await request('registrations','POST',{username,displayName,password})
        setRegister(false)
        form.reset()
        setError('注册成功，请使用千言号登录')
      } else enter(await request<Session>('session', 'POST', {username,password}))
    } catch (err) {
      if (!register && (!(err instanceof ApiError) || err.status === 409 || err.status >= 500)) {
        try { return enter(await request<Session>('session')) } catch { /* Never resubmit a login automatically. */ }
      }
      setError(register && (!(err instanceof ApiError) || err.status >= 500) ? '注册结果未确认，请先登录核对' : describe(err))
    } finally { setBusy(false) }
  }}>
    <h2>{register ? '注册千言' : '登录千言'}</h2>
    <p>{register ? '选择你的千言号，方便朋友找到你。' : '使用已有账号，继续你的对话。'}</p>
    <label>千言号<input required name="username" onChange={e=>setPreview(e.target.value.trim().toLowerCase())} placeholder={register ? '5 至 24 位，以字母开头' : '输入千言号'} autoComplete="username"/></label>
    {register && /^[a-z][a-z0-9_]{4,23}$/.test(preview) && <small>将使用 @{preview}</small>}
    {register && <label>昵称<input required name="displayName" placeholder="1 至 24 个字符"/></label>}
    <label>密码<input key={String(register)} required name="password" type="password" placeholder={register ? '至少 15 个字符，最多 72 字节' : '输入密码'} autoComplete={register ? 'new-password' : 'current-password'}/></label>
    <span role="alert">{error}</span>
    <button disabled={busy}>{busy ? '请稍候…' : register ? '注册' : '登录'} <ArrowRight size={18}/></button>
    <button className="quiet" disabled={busy} type="button" onClick={() => { setRegister(!register); setError('') }}>{register ? '返回登录' : '注册新账号'}</button>
  </form></main>
}

const labels = { online: '已连接', offline: '连接已断开', syncing: '同步中', connecting: '连接中' }
const clock = new Intl.DateTimeFormat('zh-CN', { hour: '2-digit', minute: '2-digit', hour12: false })
const bytes = (s: string) => new TextEncoder().encode(s).length

function Chat({ user, room, exit, refresh, drafts, change, paused, limited, afterChange, manage, deselect, report }: {
  deselect:()=>void; report:(s:string)=>void; manage:()=>void; user: Session; room: Room; exit: () => void; refresh: () => Promise<boolean>
  drafts: Map<string,string>; change: Change; paused:boolean; limited:boolean; afterChange:()=>Promise<boolean>
}) {
  const [store] = useState(() => new ChatStore(user.account, room.id,room.group,room.view))
  const [timeline, update] = useState<Timeline>({ pending: [], messages: [], cursor: '0' })
  const [status, setStatus] = useState<Connection>('connecting')
  const key=draftKey(room.id,room.friendEpoch)
  const [tail,complete]=useState<string>()
  const [hiddenVersion,hide]=useState<string>()
  const {feed,away,jump}=useReadPosition(room,timeline,tail,!paused && !limited && status==='online',user.sessionId,afterChange)
  const [text, setText] = useState(drafts.get(key) ?? '')
  const [warning, warn] = useState('')
  const [busy, setBusy] = useState('')
  const input = useRef<HTMLTextAreaElement>(null)
  useEffect(() => {
    return connect(room.id, store, update, setStatus, exit, warn, room.writable, refresh, complete,room.group?.generation)
  }, [room.id, room.writable, store, exit, refresh])
  const items: (Message | Draft)[] = [...timeline.messages, ...timeline.pending]
  const last = items.at(-1)
  async function send(retry?: Draft) {
    if (busy) return
    if (!retry && !text.trim()) return warn('不能发送空白消息')
    if (!retry && (bytes(text) > 16384 || text.includes('\0'))) return warn('请检查消息内容，最多 16 KiB')
    const item = retry ?? newDraft(user.account, text, room.friendEpoch)
    setBusy(item.clientId)
    warn('')
    try {
      await submit(store, room.id, item, update, exit, () => {
        if (!retry) {
          if(drafts.get(key)===item.text) drafts.delete(key)
          setText(old => old === item.text ? '' : old)
        }
      }, !canRetry(room, item.friendEpoch), () => current() === user.sessionId, room.group?.generation)
      if (current() === user.sessionId) void afterChange()
    } catch { warn('无法保存本地记录，请检查浏览器存储空间') }
    finally { setBusy(''); input.current?.focus() }
  }
  return <section className="thread">
      <header><div><b>{room.peer}</b> <small>{room.group?room.group.members.length+' 位成员':'@'+room.username}</small></div>
        <small className={status} data-testid="connection">{status === 'offline' && <WifiOff size={14}/>}{labels[status]}</small>
        {!limited && <>{room.group ? <button className="quiet" onClick={manage}>群管理</button> : null}
        <details><summary>管理</summary><div>
          <ViewActions room={room} refresh={afterChange} report={report} deselect={deselect}/>
          {!room.group&&<>
          {room.writable && <ReceiptSettings room={room} refresh={afterChange}
            hide={()=>hide(room.myReceipt.version)}/>}
          {room.writable && <button onClick={() => confirm('删除后仅保留历史记录，确定删除好友？') &&
            change('friends/'+room.username,'DELETE',{friendEpoch:room.friendEpoch})}>删除好友</button>}
          {!room.blocked && <button onClick={() => confirm('确定拉黑并解除好友关系？') &&
            change('blocks/'+room.username,'PUT',{blockVersion:room.blockVersion})}>拉黑</button>}
          </>}
        </div></details></>}
      </header>
      <div ref={feed} className="feed" role="log" data-cursor={timeline.cursor}>
        {limited && <p role="status">会话列表暂不可用。仍可发送，历史和已读将在恢复后更新。</p>}
        {!limited && !last && <div className="empty">向{room.peer}打个招呼吧</div>}
        {!limited && items.map((m, index) => {
          const mine = m.senderId === user.account
          const sender=mine?user.name:room.group
            ? room.group.members.find(member=>member.username===m.senderId)?.name??m.senderId :room.peer
          const saved = 'messageId' in m
          const date = new Date(m.createdAt).toLocaleDateString('zh-CN')
          const showDate = !index || new Date(items[index-1].createdAt).toLocaleDateString('zh-CN') !== date
          return <div key={m.senderId + m.clientId}>
            {showDate && <div className="date">{date}</div>}
            <article className={mine ? 'mine' : ''} data-client={m.clientId} data-sender={m.senderId}
              data-seq={'seq' in m ? m.seq : undefined}>
              <i>{[...sender][0]}</i>
              <div>{room.group&&!mine&&<small>{sender} · @{m.senderId}</small>}{saved&&m.recalled?<div className="retracted">消息已撤回</div>:<div className="body">{m.text}</div>}
              <footer>{clock.format(m.createdAt)}
                {mine && (saved ? !m.recalled&&<><MessageStatus seq={m.seq} range={paused || hiddenVersion===room.myReceipt.version ? null : room.acknowledged}/>
                  {room.writable&&Date.now()-m.createdAt<120000&&<RecallButton id={m.messageId} room={room}
                    report={report} refresh={afterChange}/>}</> : <>
                  <span className={m.failure ? 'bad' : ''}>{m.failure === 'VERIFY_ONLY' ? '尚未查到' : m.failure ? '未保存' : '待确认'}</span>
                  <button disabled={!!busy} onClick={() => send(m)}><RotateCw size={12}/>{canRetry(room,m.friendEpoch) ? '重试' : '核对'}</button>
                </>)}
              </footer></div>
            </article>
          </div>
        })}
      </div>
      {away && <button className="jump" onClick={jump}>回到最新 ↓</button>}
      {!room.writable ? <div className="readonly">只读 · 可以查看历史消息，重新成为好友后才能发送</div> : <div className="composer">
        <textarea ref={input} aria-label="消息" placeholder="输入消息…" value={text}
          onChange={e => { drafts.set(key,e.target.value); setText(e.target.value); warn('') }}
          onKeyDown={e => {
            if (e.key === 'Enter' && !e.shiftKey && !e.nativeEvent.isComposing) {
              e.preventDefault()
              void send()
            }
          }}/>
        <div className="tools"><span role="alert">{warning}</span>
          {!warning && <small>{bytes(text) > 12000 ? bytes(text) + ' / 16384 字节' : 'Enter 发送 · Shift + Enter 换行'}</small>}
          <button disabled={!!busy} onClick={() => send()}>发送 <Send size={16}/></button>
        </div>
      </div>}
    </section>
}

function Home({ user, exit }: { user: Session; exit: () => void }) {
  const [warning, warn] = useState('')
  const [selected, select] = useState('')
  const [groupSelected,asGroup]=useState(false)
  const choose=(id:string,group:boolean)=>{select(id);asGroup(group);open('')}
  const [panel, open] = useState('')
  const {workspace,paused,limited,refresh,afterChange,upgrade}=useBoundary(user,exit,panel||groupSelected ? '' : selected,panel ? '' : selected)
  const [drafts] = useState(() => new Map<string,string>())
  useEffect(()=>{
    if(!workspace) return
    if(groupSelected && selected && !workspace.rooms.some(r=>r.id===selected)){
      select('')
      if(panel==='manage') open('')
    }
    const keep=new Set(workspace.rooms.filter(r=>r.writable).map(r=>draftKey(r.id,r.friendEpoch)))
    for(const key of drafts.keys()) if(!keep.has(key)) drafts.delete(key)
  },[workspace,drafts,groupSelected,selected,panel])
  const operations = useRef(new Map<string, string>())
  async function logout() {
    try { await request('session','DELETE'); exit() }
    catch (err) {
      if (err instanceof ApiError && err.status === 401) exit()
      else { warn('退出结果未确认，请连接网络后核对'); void refresh() }
    }
  }
  const change: Change = async (path, method, data) => {
    if (paused) return
    warn('')
    const key = JSON.stringify([path,method,data])
    const operationId = operations.current.get(key) ?? crypto.randomUUID()
    operations.current.set(key,operationId)
    try {
      await request<{result?:string}>(path,method,{...data,operationId})
      operations.current.delete(key)
    } catch (err) { warn(describe(err)) }
    await afterChange()
  }
  if (upgrade) return <main className="empty">服务版本已变更，请刷新页面升级</main>
  if (!workspace) return <main className="empty">{paused ? "连接已断开，等待重新核验登录" : "正在连接千言…"}</main>
  const room = workspace.rooms.find(r => r.id === selected)
  return <main className={'chat' + (paused ? ' paused' : '')} data-session={user.sessionId}>
    {paused && <div className="shield offline" role="status">连接已断开，等待重新核验登录</div>}
    <aside inert={paused || limited}><Brand/>
      {workspace.groupsUnavailable && <p role="status">群服务暂不可用，私聊可继续使用</p>}
      {!limited && <>
      <nav><button onClick={() => {warn('');open('contacts')}}><Users size={17}/>联系人{workspace.requests.length || ''}</button>
        <button aria-label="群聊" onClick={()=>{warn('');open('groups')}}><MessageCircleMore size={17}/>群聊{workspace.invitations.length || ''}</button>
        <button onClick={() => {warn('');open('devices')}}><Monitor size={17}/>设备</button></nav>
      <ConversationList workspace={workspace} active={room?.id} choose={r=>choose(r.id,!!r.group)}/>
      <div className="me"><i>{[...user.name][0]}</i><div>{user.name}<p>@{user.account}</p></div>
        <button title="退出登录" onClick={logout}><LogOut size={19}/></button></div>
      </>}
    </aside>
    {warning && <div className="notice" role="alert" onClick={() => warn('')}>{warning}</div>}
    {panel ? <section className="panel">
      <button className="quiet close" onClick={() => open('')}>返回消息</button>
      {panel==='groups'||panel==='manage'
        ? <Groups key={panel+selected} workspace={workspace} room={panel==='manage'?room:undefined}
            choose={id=>choose(id,true)} close={()=>choose('',false)} refresh={afterChange}/>
        : panel === 'contacts' ? <Panel workspace={workspace} change={change}/> : <SessionList/>}
    </section> : room ? <Chat report={warn} deselect={()=>choose('',false)} manage={()=>open('manage')} key={[room.id,room.friendEpoch,room.view.clearedThrough,room.view.contentRevision].join(':')} room={room} user={user} drafts={drafts}
      refresh={refresh} afterChange={afterChange} paused={paused} limited={limited} exit={exit} change={change}/> :
      <section className="empty"><h2>{workspace.rooms.length ? '选择一段对话' : '暂无可用对话'}</h2>
        <p>{workspace.rooms.length ? '打开会话，查看聊天记录。' : '通过完整千言号找到朋友，对方同意后即可聊天。'}</p>
        <button onClick={() => open('contacts')}>添加好友</button></section>}
  </main>
}

function App() {
  const [session, set] = useState<Session | null>()
  const enter = useCallback((value: Session | null) => {
    bind(value?.sessionId ?? '')
    set(value)

  }, [])
  const exit = useCallback(() => {
    if (session && current() === session.sessionId) { announce(session.sessionId); enter(null) }
  }, [session, enter])
  useEffect(() => { void request<Session>('session').then(enter, () => set(null)) }, [enter])
  if (session === undefined) return <Brand/>
  return session ? <Home key={session.sessionId} user={session} exit={exit}/> : <Login enter={enter}/>
}

createRoot(document.getElementById('root')!).render(<App/>)
