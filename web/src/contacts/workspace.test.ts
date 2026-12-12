import 'fake-indexeddb/auto'
import { expect, it, vi } from 'vitest'
import { canRetry } from './workspace'
import { ChatStore, newDraft, decimal } from '../chat/store'
import { submit } from '../chat/send'
import { validateRoom, refreshQueue } from './workspace'
import contract from '../../../tests/reading-contract.json'

it('checks reading fields before installing a snapshot',()=>{
  expect(()=>validateRoom(contract.empty)).not.toThrow()
  expect(()=>validateRoom({...contract.empty,unread:'01'})).toThrow()
  expect(()=>validateRoom({...contract.empty,acknowledged:{firstOwnSeq:'8',lastOwnSeq:'2'}})).toThrow()
})

it('discards stale requests and coalesces invalidations',async()=>{
  const done: (()=>void)[]=[]
  const results:boolean[]=[]
  const refresh=refreshQueue(async current=>{
    await new Promise<void>(resolve=>done.push(resolve))
    results.push(current())
    return current()
  })
  const first=refresh()
  refresh(true)
  refresh(true)
  expect(done.length).toBe(1)
  done[0]()
  await vi.waitFor(()=>expect(done.length).toBe(2))
  done[1]()
  await first
  expect(results).toEqual([false,true])
})

it('never substitutes a new friend epoch for an old intent', () => {
  const room={id:'r',username:'u',peer:'p',blockVersion:'0',blocked:false,writable:true,friendEpoch:'2'}
  expect(canRetry(room,'1')).toBe(false)
  expect(canRetry(room)).toBe(false)
  expect(canRetry({...room,writable:false},'2')).toBe(false)
  expect(canRetry(room,'2')).toBe(true)
})
it('opens v1 storage, preserves intent and verifies without writing',async () => {
  const item=newDraft('u','hello')
  const req=indexedDB.open('qy001:u:legacy',1)
  req.onupgradeneeded=()=>{
    const db=req.result
    db.createObjectStore('pending',{keyPath:'clientId'}).put(item)
    const msgs=db.createObjectStore('messages',{keyPath:'messageId'})
    msgs.createIndex('seq','seq',{unique:true})
    msgs.createIndex('intent',['senderId','clientId'],{unique:true})
    msgs.put({...newDraft('v','old'),seq:1,messageId:'m'})
    db.createObjectStore('meta').put(1,'cursor')
  }
  await new Promise<void>(resolve=>{req.onsuccess=()=>{req.result.close();resolve()}})
  const store=new ChatStore('u','legacy')
  const saved=await store.read()
  expect(saved.cursor).toBe('1')
  expect(saved.messages[0].seq).toBe('1')
  const network=vi.fn().mockResolvedValue(new Response('{}',{status:404}))
  vi.stubGlobal('fetch',network)
  await submit(store,'legacy',saved.pending[0],vi.fn(),vi.fn(),vi.fn())
  expect(network).toHaveBeenCalledTimes(1)
  expect(network.mock.calls[0][0]).toContain('/verify')
  vi.unstubAllGlobals()
})
it('preserves bigint ordering',()=>{
  expect(decimal('9007199254740993')>decimal('9007199254740992')).toBe(true)
  for(const n of ['-1','01','1e3','9223372036854775808']) expect(()=>decimal(n)).toThrow()
})

it('reports a blocked upgrade and leaves the existing data intact', async () => {
  const previous=indexedDB.open('qy001:u:blocked',1)
  previous.onupgradeneeded=()=>{
    const db=previous.result
    db.createObjectStore('pending',{keyPath:'clientId'}).put(newDraft('u','original'))
    const messages=db.createObjectStore('messages',{keyPath:'messageId'})
    messages.createIndex('seq','seq',{unique:true})
    messages.createIndex('intent',['senderId','clientId'],{unique:true})
    db.createObjectStore('meta')
  }
  await new Promise<void>(resolve=>{ previous.onsuccess=()=>resolve() })
  const store=new ChatStore('u','blocked')
  await expect(store.read()).rejects.toThrow('UPGRADE_BLOCKED')
  previous.result.close()
  expect((await store.read()).pending[0].text).toBe('original')
})
