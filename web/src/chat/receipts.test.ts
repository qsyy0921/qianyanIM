import { it,expect } from 'vitest'
import { acknowledged } from './MessageStatus'

it('honours both inclusive edges without rounding',()=>{
  const range={firstOwnSeq:'9007199254740993',lastOwnSeq:'9007199254740994'}
  expect(acknowledged('9007199254740992',range)).toBe(false)
  expect(acknowledged('9007199254740993',range)).toBe(true)
  expect(acknowledged('9007199254740994',range)).toBe(true)
  expect(acknowledged('9007199254740995',range)).toBe(false)
  expect(acknowledged('9007199254740993',null)).toBe(false)
})
