import { expect, it, vi, afterEach } from 'vitest'
import { bind, request, validate } from './api'
import contract from '../../../tests/reading-contract.json'
import * as api from './api'

it('preserves signed 64 bit non-negative sequence strings exactly', () => {
  for(const s of contract.valid) expect(api.sequence(s)).toBe(BigInt(s))
  for(const s of [...contract.invalid,1,null]) expect(()=>api.sequence(s)).toThrow()
})

afterEach(() => {vi.unstubAllGlobals();bind('')})
it('binds v3 reads without changing v2 session calls', async () => {
  bind('active')
  const fetch=vi.fn().mockImplementation(async () => new Response('{}'))
  vi.stubGlobal('fetch',fetch)
  await request('workspace','GET',undefined,undefined,'v3')
  await request('session')
  expect(fetch.mock.calls.map(c=>c[0])).toEqual(['/api/v3/workspace','/api/v2/session'])
  expect(fetch.mock.calls[0][1].headers['X-QY-Session']).toBe('active')
})
it('uses codepoints and bytes independently', () => {
  for(const size of [4,5,24,25]) expect(!validate('a'.repeat(size),'云','a'.repeat(15))).toBe(size===5||size===24)
  for(const name of ['1abcd','a.aaa']) expect(validate(name,'云','a'.repeat(15))).toBeTruthy()
  for(const name of [' ','a\u0080','🌸'.repeat(25)]) expect(validate('abcde',name,'a'.repeat(15))).toBeTruthy()
  for(const password of [' '.repeat(15),'a'.repeat(14),'云'.repeat(24)+'a']) expect(validate('abcde','名',password)).toBeTruthy()
  expect(validate(' ABCde ', '🌸'.repeat(24),'云'.repeat(24))).toBe('')
})
it('binds the original session without retry on timeout', async () => {
  bind('old')
  const fetch=vi.fn().mockRejectedValue(new DOMException('timeout'))
  vi.stubGlobal('fetch',fetch)
  await expect(request('session','DELETE')).rejects.toThrow()
  expect(fetch).toHaveBeenCalledTimes(1)
  expect(fetch.mock.calls[0][1].headers['X-QY-Session']).toBe('old')
})

it('cancels outstanding calls on identity change', async () => {
  bind('original')
  const fetch=vi.fn().mockImplementation((_url,init)=>new Promise((_,reject)=>{
    init.signal.addEventListener('abort',()=>reject(new Error('cancelled')))
  }))
  vi.stubGlobal('fetch',fetch)
  const page=request('workspace')
  bind('new')
  await expect(page).rejects.toThrow('cancelled')
  expect(fetch).toHaveBeenCalledTimes(1)
})
