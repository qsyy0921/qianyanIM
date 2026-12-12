import { it,expect } from 'vitest'
import { canRead } from './useReadPosition'

it('requires a focused complete view of the saved tail',()=>{
  const state={online:true,focused:true,visible:true,uncovered:true,complete:true,atBottom:true}
  expect(canRead(state)).toBe(true)
  for(const key of Object.keys(state)) expect(canRead({...state,[key]:false})).toBe(false)
})
