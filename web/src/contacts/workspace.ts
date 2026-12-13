import { sequence, type Session } from '../session/api'

export type Person = { peer: string; username: string; blockVersion: string }
export type Range = { firstOwnSeq: string; lastOwnSeq: string }
type Latest = { messageId: string; seq: string; createdAt: number; mine: boolean; preview: string }
type Reading = {
  latest: Latest | null; unread: string; firstUnreadSeq: string | null; readThrough: string
  myReceipt: { enabled: boolean; version: string }; acknowledged: Range | null
}
export type Group = {
  generation:string; joinedAfter:string; owner:string
  members:{username:string; name:string; generation:string}[]
}
export type View = {
  clearedThrough:string; contentRevision:string; version:string
  pinned:boolean; muted:boolean; archived:boolean
}
export type Room = {group?:Group;view:View} & Person & Reading & { id: string; writable: boolean; friendEpoch: string; blocked: boolean }
export type Workspace = {
  groupsUnavailable?: boolean
  user: Session
  rooms: Room[]
  invitations: {id:string;groupId:string;name:string;owner:string}[]
  requests: (Person & { id: string; incoming: boolean })[]
  blocks: Person[]
  totalUnread: string
}
export function canRetry(room: Pick<Room, 'writable'|'friendEpoch'>, epoch?: string) {
  return room.writable && epoch !== undefined && room.friendEpoch === epoch
}

export function validateRoom(row: Reading & {group?:Group;view?:View}) {
  const cleared=sequence(row.view?.clearedThrough??'0')
  const high = row.latest === null ? cleared : sequence(row.latest.seq)
  if(row.view) {
    sequence(row.view.contentRevision)
    sequence(row.view.version)
    if([row.view.pinned,row.view.muted,row.view.archived].some(v=>typeof v!=='boolean') ||
        (row.latest && high<=cleared)) throw new Error('无效的个人会话视图')
  }
  if (row.group && (sequence(row.group.generation)===0n || row.acknowledged ||
      row.myReceipt.enabled || (row.latest && high<=sequence(row.group.joinedAfter))))
    throw new Error('无效的群聊状态')
  const read = sequence(row.readThrough)
  const count = sequence(row.unread)
  const first = row.firstUnreadSeq === null ? 0n : sequence(row.firstUnreadSeq)
  sequence(row.myReceipt.version)
  const range = row.acknowledged
  if (typeof row.myReceipt.enabled !== 'boolean' || read > high || count > high ||
      (count === 0n ? row.firstUnreadSeq !== null : first <= read || first > high) ||
      (range !== null && (!row.myReceipt.enabled || sequence(range.firstOwnSeq) === 0n ||
        sequence(range.firstOwnSeq) > sequence(range.lastOwnSeq) || sequence(range.lastOwnSeq) > high)))
    throw new Error('无效的会话状态')
}

// One in-flight snapshot, one queued refresh. A mutation invalidates the old snapshot.
export function refreshQueue(load: (current: () => boolean) => Promise<boolean>) {
  let running: Promise<boolean> | undefined
  let generation = 0
  let queued = false
  async function drain() {
    try {
      let result: boolean
      do {
        queued = false
        const version = generation
        result = await load(() => version === generation)
      } while (queued)
      return result
    } finally { running = undefined }
  }
  return (invalidate = false) => {
    if (invalidate) { generation++; queued = true }
    return running ??= drain()
  }
}
