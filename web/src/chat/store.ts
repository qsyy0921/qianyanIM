export interface Draft {
  clientId: string
  senderId: string
  text: string
  createdAt: number
  failure?: string
  friendEpoch?: string
}

export interface Message extends Draft {
  seq: string
  recalled?: boolean
  messageId: string
  conversationId: string
}

export type Timeline = {
  pending: Draft[]
  messages: Message[]
  cursor: string
}

export function decimal(value: string) {
  if (typeof value !== 'string' || !/^(0|[1-9]\d{0,18})$/.test(value) || BigInt(value) > 9223372036854775807n)
    throw new Error('Invalid sequence')
  return value.padStart(19, '0')
}

const opened = new Map<string, Promise<IDBDatabase>>()

function database(name: string) {
  if (!opened.has(name)) {
    const ready = new Promise<IDBDatabase>((resolve, reject) => {
      const open = indexedDB.open(name, 2)
      open.onupgradeneeded = event => {
        const db = open.result
        if (event.oldVersion === 1) {
          const tx = open.transaction!
          const messages = tx.objectStore('messages')
          messages.deleteIndex('seq')
          messages.createIndex('seq', 'seqKey', { unique: true })
          messages.openCursor().onsuccess = e => {
            const row = (e.target as IDBRequest<IDBCursorWithValue>).result
            if (!row) return
            const seq = String(row.value.seq)
            row.update({ ...row.value, seq, seqKey: decimal(seq) })
            row.continue()
          }
          const meta = tx.objectStore('meta')
          const old = meta.get('cursor')
          old.onsuccess = () => meta.put(String(old.result ?? 0), 'cursor')
          return
        }
        db.createObjectStore('pending', { keyPath: 'clientId' })
        const messages = db.createObjectStore('messages', { keyPath: 'messageId' })
        messages.createIndex('seq', 'seqKey', { unique: true })
        messages.createIndex('intent', ['senderId', 'clientId'], { unique: true })
        db.createObjectStore('meta')
      }
      open.onblocked = () => reject(new Error('UPGRADE_BLOCKED'))
      open.onerror = () => reject(open.error)
      open.onsuccess = () => {
        open.result.onversionchange = () => { open.result.close(); opened.delete(name) }
        resolve(open.result)
      }
    })
    opened.set(name, ready)
    ready.catch(() => opened.delete(name))
  }
  return opened.get(name)!
}

export function newDraft(senderId: string, text: string, friendEpoch?: string): Draft {
  return { clientId: crypto.randomUUID(), senderId, text, friendEpoch, createdAt: Date.now() }
}

export class ChatStore {
  private name: string
  constructor(private user: string, private room: string,
              private group?: {generation:string;joinedAfter:string},
              private view={clearedThrough:'0',contentRevision:'0'}) {
    this.name = 'qy001:' + user + ':' + room + (group ? ':member:' + group.generation : '')
  }

  private floor() {
    const joined=this.group?.joinedAfter??'0'
    return BigInt(joined)>BigInt(this.view.clearedThrough)?joined:this.view.clearedThrough
  }

  private async transact(change?: (tx: IDBTransaction) => void): Promise<Timeline> {
    const db = await database(this.name)
    return new Promise((resolve, reject) => {
      const tx = db.transaction(['meta', 'messages', 'pending'], 'readwrite')
      tx.onabort = () => reject(tx.error ?? new Error('Local write failed'))
      const meta=tx.objectStore('meta')
      const previous=meta.get('view')
      previous.onsuccess=()=>{
        try {
          const revision=this.view.contentRevision, cleared=this.view.clearedThrough
          const old=previous.result??{revision:'0',cleared:'0'}
          if(BigInt(old.cleared)>BigInt(cleared) || (old.cleared===cleared && BigInt(old.revision)>BigInt(revision)))
            throw new Error('过期的会话视图')
          if(old.revision!==revision || old.cleared!==cleared) {
            tx.objectStore('messages').clear()
            meta.put(this.floor(),'cursor')
            meta.put({revision,cleared},'view')
          }
          change?.(tx)
          meta.get('cursor').onsuccess = () => {
            const messages = tx.objectStore('messages').index('seq').getAll()
            const pending = tx.objectStore('pending').getAll()
            const cursor = tx.objectStore('meta').get('cursor')
            tx.oncomplete = () => resolve({
              messages: messages.result.map(({ seqKey, ...message }) => message),
              pending: (pending.result as (Draft&{visibleAfter?:string})[]).filter(item=>(item.visibleAfter??'0')===cleared)
                .map(({visibleAfter,...draft})=>draft).sort((a,b) => a.createdAt - b.createdAt),
              cursor: cursor.result ?? this.floor(),
            })
          }
        } catch (error) {
          tx.abort()
          reject(error)
        }
      }
    })
  }

  read() { return this.transact() }

  save(draft: Draft) {
    if (draft.senderId !== this.user) throw new Error('Account mismatch')
    return this.transact(tx => {
      const existing = tx.objectStore('messages').index('intent').getKey([this.user, draft.clientId])
      existing.onsuccess = () => {
        if (!existing.result) tx.objectStore('pending').put({...draft,visibleAfter:this.view.clearedThrough})
      }
    })
  }

  merge(items: Message[], next?: string) {
    return this.transact(tx => {
      for (const item of items) {
        if(BigInt(item.seq)<=BigInt(this.floor())) throw new Error('不可见的消息')
        if (item.conversationId !== this.room) throw new Error('Room mismatch')
        const messages=tx.objectStore('messages')
        const existing=messages.get(item.messageId)
        existing.onsuccess=()=>{
          // A delayed confirmation cannot replace an already observed retraction.
          if(!existing.result?.recalled)
            messages.put({ ...item, text:item.recalled?'':item.text, seqKey: decimal(item.seq) })
        }
        if (item.senderId === this.user) tx.objectStore('pending').delete(item.clientId)
      }
      if (next !== undefined) {
        if(BigInt(next)<BigInt(this.floor())) throw new Error('过期的历史页')
        decimal(next)
        const current = tx.objectStore('meta').get('cursor')
        current.onsuccess = () => tx.objectStore('meta').put(BigInt(current.result ?? 0) > BigInt(next) ? current.result : next, 'cursor')
      }
    })
  }
}
