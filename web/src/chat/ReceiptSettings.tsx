import { useState } from 'react'
import { ApiError, request } from '../session/api'
import type { Room } from '../contacts/workspace'

export function ReceiptSettings({room,refresh,hide}: {
  room:Room; refresh:()=>Promise<boolean>; hide:(on:boolean)=>void
}) {
  const [busy,setBusy] = useState(false)
  const [unknown,setUnknown] = useState<string>()
  const {enabled,version} = room.myReceipt
  const pending = unknown === version
  async function change() {
    const next = pending ? false : !enabled
    if (!confirm(next
      ? '开启这段私聊的已读回执？双方都开启后，仅共享此后新消息的已读状态。随时可在管理中关闭。'
      : '关闭后双方都不再显示已读标记。确定关闭？')) return
    hide(true)
    setBusy(true)
    try {
      await request('conversations/'+room.id+'/receipt-preference','PUT',
        {enabled:next,expectedVersion:version,friendEpoch:room.friendEpoch},undefined,'v3')
    } catch (err) {
      if (err instanceof ApiError && err.status===409) alert('设置已变更，请核对最新状态后再操作。')
    } finally {
      setUnknown(version)
      await refresh()
      setBusy(false)
    }
  }
  return <button disabled={busy} onClick={change} data-testid="receipt-setting">
    {busy ? '核对中…' : pending ? '状态待核对，确认关闭' : enabled ? '关闭已读回执' : '开启已读回执'}
  </button>
}
