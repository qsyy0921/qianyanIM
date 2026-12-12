import { it,expect } from 'vitest'
import { draftKey, summary } from './ConversationList'

it('shows the saved preview and keeps drafts in the current relationship',()=>{
  expect(summary(null)).toBe('暂无消息')
  expect(summary({mine:true,preview:'你好'})).toBe('我：你好')
  expect(draftKey('room','1')).not.toBe(draftKey('room','2'))
})
