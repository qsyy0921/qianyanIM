import { ApiError, request, timing } from '../session/api'
import type { ChatStore, Draft, Message, Timeline } from './store'

export async function submit(store: ChatStore, room: string, item: Draft,
  update: (state: Timeline) => void, expire: () => void, persisted: () => void, verifyOnly = !item.friendEpoch, active = () => true, generation?:string) {
  const start = performance.now()
  const saved = await store.save({ ...item, failure: undefined })
  if (!active()) return
  update(saved)
  persisted()
  if (!saved.pending.some(d => d.clientId === item.clientId)) return
  let message: Message
  try {
    message = generation
      ? await request<Message>('groups/'+room+'/messages/'+item.clientId,'PUT',{text:item.text,generation},undefined,'v4')
      : await request<Message>('conversations/' + room + '/messages/' + item.clientId + (verifyOnly ? '/verify' : ''),
      verifyOnly ? 'POST' : 'PUT', { text: item.text, friendEpoch: item.friendEpoch })
  } catch (error) {
    if (error instanceof ApiError) {
      if (!active()) return
      if (error.status === 401) return expire()
      if (error.status === 403 || error.code === 'STALE_EPOCH' || error.code === 'NOT_FOUND')
        update(await store.save({ ...item, failure: 'VERIFY_ONLY' }))
      if (['NOT_SAVED', 'IDENTITY_CONFLICT', 'INVALID_TEXT'].includes(error.code))
        update(await store.save({ ...item, failure: error.code }))
    }
    return
  }
  update(await store.merge([message]))
  if (!active()) return
  timing('confirmation', start, item.clientId)
}
