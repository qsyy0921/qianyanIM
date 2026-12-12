import 'fake-indexeddb/auto'
import { afterEach, expect, it, vi } from 'vitest'
import { ChatStore, newDraft } from './store'
import { submit } from './send'

afterEach(() => vi.unstubAllGlobals())
it('aborts before network if local storage fails', async () => {
  const store = new ChatStore('a','room')
  vi.spyOn(store,'save').mockRejectedValue(new DOMException('quota'))
  const network = vi.fn()
  vi.stubGlobal('fetch', network)
  await expect(submit(store, 'room', newDraft('a','hey'),vi.fn(),vi.fn(),vi.fn())).rejects.toThrow()
  expect(network).not.toHaveBeenCalled()
})

it('recovers the original intent after network loss, isolated from other accounts', async () => {
  const draft = newDraft('a','same')
  const network = vi.fn().mockRejectedValue(new TypeError())
  vi.stubGlobal('fetch', network)
  await submit(new ChatStore('a','one'), 'one', draft, vi.fn(), vi.fn(), vi.fn())
  const reopened = new ChatStore('a','one')
  const [item] = (await reopened.read()).pending
  expect(item.clientId).toBe(draft.clientId)
  expect((await new ChatStore('b','one').read()).pending).toHaveLength(0)
  expect(newDraft('a','same').clientId).not.toBe(item.clientId)
  await submit(reopened,'one',item,vi.fn(),vi.fn(),vi.fn())
  expect(network.mock.calls[1][0]).toBe(network.mock.calls[0][0])
  expect(network.mock.calls[1][1].body).toBe(network.mock.calls[0][1].body)
})

it('binds group sends and local history to one continuous membership', async()=>{
  const room='group'
  const old=new ChatStore('u',room,{generation:'1',joinedAfter:'0'})
  await old.save(newDraft('u','never replay','1'))
  await old.merge([{...newDraft('v','old'),conversationId:room,messageId:'m',seq:'1'}],'1')
  const fresh=new ChatStore('u',room,{generation:'2',joinedAfter:'4'})
  expect(await fresh.read()).toEqual({messages:[],pending:[],cursor:'4'})
  const network=vi.fn().mockRejectedValue(new TypeError())
  vi.stubGlobal('fetch',network)
  await submit(fresh,room,newDraft('u','current','2'),vi.fn(),vi.fn(),vi.fn(),false,()=>true,'2')
  expect(network.mock.calls[0][0]).toContain('/api/v4/groups/group/messages/')
  expect(JSON.parse(network.mock.calls[0][1].body)).toEqual({text:'current',generation:'2'})
})

it('never restores cleared content or resurrects a recalled body from an old response',async()=>{
  const message={...newDraft('v','private'),conversationId:'clear',messageId:'m',seq:'1'}
  const first=new ChatStore('a','clear')
  await first.merge([message],'1')
  const recall=new ChatStore('a','clear',undefined,{clearedThrough:'0',contentRevision:'1'})
  expect((await recall.read()).messages).toHaveLength(0)
  await recall.merge([{...message,recalled:true,text:''}],'1')
  await expect(first.merge([message],'1')).rejects.toThrow()
  expect((await recall.read()).messages[0].text).toBe('')
  const clear=new ChatStore('a','clear',undefined,{clearedThrough:'1',contentRevision:'1'})
  expect(await clear.read()).toEqual({messages:[],pending:[],cursor:'1'})
  await expect(recall.merge([message])).rejects.toThrow()
  await expect(clear.merge([message])).rejects.toThrow()
})

it('a newer clear boundary can reduce the count of visible recalls',async()=>{
  const old=new ChatStore('u','revision',undefined,{clearedThrough:'0',contentRevision:'1'})
  await old.read()
  const current=new ChatStore('u','revision',undefined,{clearedThrough:'2',contentRevision:'0'})
  expect((await current.read()).cursor).toBe('2')
  await expect(old.read()).rejects.toThrow()
})

it('keeps a tombstone even when the send acknowledgement arrives after it', async()=>{
  const store=new ChatStore('u','late')
  const m={...newDraft('u','before'),conversationId:'late',messageId:'m',seq:'1'}
  await store.merge([{...m,text:'',recalled:true}],'1')
  await store.merge([m])
  expect((await store.read()).messages).toEqual([{...m,text:'',recalled:true}])
})
