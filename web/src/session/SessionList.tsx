import { useEffect, useState } from 'react'
import { request, describe } from './api'

type Device = { id: string; browser: string; platform: string; issuedAt: number; expiresAt: number; current: boolean }
const date = (n: number) => new Date(n).toLocaleString('zh-CN', { hour12: false })

export function SessionList() {
  const [devices, set] = useState<Device[]>([])
  const [error, report] = useState('')
  async function refresh() {
    try { set(await request<Device[]>('sessions')) }
    catch (e) { report(describe(e)) }
  }
  useEffect(() => {
    void refresh()
    const timer = setInterval(refresh, 5000)
    return () => clearInterval(timer)
  }, [])
  async function revoke(id: string) {
    if (!confirm('确定退出这处登录？该窗口将无法继续收发消息。')) return
    try { await request('sessions/' + id, 'DELETE'); report('') }
    catch (e) { report(describe(e)) }
    await refresh()
  }
  return <>
    <h2>登录设备</h2><p>每个浏览器配置对应一处登录，共享登录的标签页会一起退出。</p>
    <span role="alert">{error}</span>
    {devices.map(d => <div className="row" key={d.id} data-device={d.id}>
      <div><b>{d.browser} · {d.platform}　#{d.id.slice(0, 8)}</b>
        <p>登录于 {date(d.issuedAt)}<br/>到期于 {date(d.expiresAt)}</p></div>
      {d.current ? <small>当前登录</small> : <button onClick={() => revoke(d.id)}>退出设备</button>}
    </div>)}
  </>
}
