import 'fake-indexeddb/auto'
import { expect, it } from 'vitest'
import { ChatStore, newDraft } from '../chat/store'

it.each([true,false])('merges repeated history and ack (history first = %s)', async historyFirst => {
  const room = crypto.randomUUID()
  const store = new ChatStore('alice',room)
  const draft = newDraft('alice','text')
  await store.save(draft)
  const ack = { ...draft, seq: '2', messageId: 'b', conversationId: room }
  const first = { ...ack, senderId: 'bob', seq: '1', messageId: 'a' }
  if (!historyFirst) expect((await store.merge([ack])).cursor).toBe('0')
  await store.merge([first,ack],'2')
  await store.merge([first],'1')
  await store.merge([ack])
  const result = await store.save({ ...draft, failure: 'NOT_SAVED' })
  expect(result.cursor).toBe('2')
  expect(result.messages).toEqual([first,ack])
  expect(result.pending).toEqual([])
})

it('rolls back the entire page including cursor on index failure', async () => {
  const store = new ChatStore('b','two')
  const pending = newDraft('b','text')
  await store.save(pending)
  const msg = { ...pending, seq: '1', messageId: 'a', conversationId: 'two' }
  await expect(store.merge([msg,{ ...msg, messageId: 'b' }],'2')).rejects.toThrow()
  expect(await store.read()).toEqual({ pending: [pending], messages: [], cursor: '0' })
})
import { completeTail, contiguous } from './channel'
it('accepts replayed items but rejects any missing sequence',()=>{
  const a={ ...newDraft('b','text'),seq:'4',messageId:'id',conversationId:'r' }
  const b={...a,seq:'5',messageId:'next'}
  expect(contiguous([b,a,b],'3','5')).toEqual([a,b])
  expect(()=>contiguous([b],'3','5')).toThrow()
  expect(()=>contiguous([b,{...b,messageId:'new'}],'4','5')).toThrow()
})
it('separates partial pages and send acknowledgments from complete sync',()=>{
  const message={ ...newDraft('b','text'),seq:'4',messageId:'id',conversationId:'r' }
  const local={messages:[message],cursor:'4',pending:[]}
  expect(completeTail(local,'4')).toBe(message)
  expect(completeTail(local,'5')).toBeUndefined()
  expect(completeTail({...local,cursor:'3'},'4')).toBeUndefined()
  expect(completeTail({...local,messages:[]},'4')).toBeUndefined()
})
