import assert from 'node:assert/strict'
import { basename, join } from 'node:path'
import { fileURLToPath } from 'node:url'
import { randomUUID } from 'node:crypto'
import { setTimeout as sleep } from 'node:timers/promises'
import { api, login, button, send, visible } from './social.mjs'

const row=(p,id)=>p.locator('[data-room="'+id+'"]')
const item=(p,m)=>p.locator('article[data-client="'+m.clientId+'"]')
const room=async(p,id)=>{
  const result=await api(p,'/api/v5/workspace')
  assert.equal(result.status,200)
  return result.data.rooms.find(r=>r.id===id)
}
const select=async(p,id)=>{
  await row(p,id).click()
  await p.locator('.online:visible').waitFor()
}
async function until(test,limit=15000) {
  const start=performance.now()
  while(!await test()){
    if(performance.now()-start>limit) throw Error('View timeout '+String(test).slice(0,60))
    await sleep(90)
  }
}
async function view(p,label,confirm=false){
  const details=p.locator('details')
  if(!await details.evaluate(d=>d.open)) await details.locator('summary').click()
  if(confirm) p.once('dialog',d=>d.accept())
  const change=p.waitForResponse(r=>r.url().endsWith('/view'))
  await button(p,label).click()
  assert.equal((await change).status(),200)
  if(await details.count() && await details.evaluate(d=>d.open).catch(()=>false))
    await details.locator('summary').click({timeout:1200}).catch(()=>{})
}

async function retract(p,m) {
  const result=p.waitForResponse(r=>r.url().includes('/recall?'))
  p.once('dialog',d=>d.accept())
  await item(p,m).getByText('撤回',{exact:true}).click()
  assert.equal((await result).status(),200)
  await item(p,m).locator('.retracted').waitFor()
}

export async function personal({browser,base,tag,record,control,now}){
  const contexts=await Promise.all([1,2,3].map(()=>browser.newContext()))
  const [a,b,c]=await Promise.all(contexts.map(async ctx=>{
    const p=await ctx.newPage()
    p.setDefaultTimeout(14900)
    await p.goto(base)
    return p
  }))
  const [A,B,C]=['x','y','z'].map(ch=>'qy'+tag+ch)
  const pw=randomUUID()
  control('resetWindow')
  control('ageWindow')
  for(const [p,username] of [[a,A],[b,B],[c,C]]){
    assert.equal((await api(p,'registrations','POST',{username,displayName:username,password:pw})).status,201)
    await login(p,username,pw)
  }
  const createPair=async(p,username)=>{
    const r=await api(a,'friend-requests','POST',{username,operationId:randomUUID()})
    const answer=await api(p,'friend-requests/'+r.data.id+'/decision','POST',{action:'accept',operationId:randomUUID()})
    assert.equal(answer.status,200)
    return answer.data.result
  }
  const ab=await createPair(b,B),ac=await createPair(c,C)
  await select(a,ab)
  await select(b,ab)
  await select(c,ac)
  const original=await send(a,'mine before clear')
  await visible(b,original.clientId)
  await send(c,'newer elsewhere')
  await until(async()=>await a.locator('.contact').first().getAttribute('data-room')===ac)
  await button(c,'退出登录').click()
  await login(c,A,pw)
  // Reuse the previous release in a shared tab, including its actual upgrade handler.
  const prior=fileURLToPath(new URL('../../../qianyanIM-runtime/evidence/004/baseline/dist004/',import.meta.url))
  const old=await contexts[0].newPage()
  old.setDefaultTimeout(14900)
  await old.route(base+'/',r=>r.fulfill({path:join(prior,'index.html')}))
  await old.route(base+'/assets/*',r=>r.fulfill({path:join(prior,'assets',basename(new URL(r.request().url()).pathname))}))
  const legacyReady=old.waitForResponse(r=>r.url().includes('/api/v4/workspace') && r.status()===200)
  await old.goto(base)
  await legacyReady
  await row(old,ab).waitFor()
  await a.bringToFront()
  const t0=now()
  await view(a,'置顶会话')
  await view(a,'消息免打扰')
  await row(c,ab).locator('[aria-label="免打扰"]').waitFor()
  assert.equal(await c.locator('.contact').first().getAttribute('data-room'),ab)
  assert.equal(await row(c,ab).locator('[aria-label="已置顶"]').count(),1)
  const pref=now()-t0
  assert(pref<=15000)
  assert(!(await room(b,ab)).view.pinned)
  await button(a,'设备').click()
  await send(b,'quiet')
  await row(c,ab).locator('.badge').waitFor()
  assert.equal(await c.locator('aside h3 .badge').textContent(),'1')
  const apiBase='/api/v5/conversations/'+ab
  const messages='conversations/'+ab+'/messages'
  const stale=await api(c,apiBase+'/view','PUT',{action:'mute',enabled:false,version:'0',generation:'0',through:'0'})
  assert.equal(stale.status,409)
  assert.equal((await api(a,'/api/v4/workspace')).status,426)
  await old.bringToFront()
  await old.getByText('服务版本已变更，请刷新页面升级').waitFor()
  await old.unrouteAll()
  await old.reload()
  await row(old,ab).locator('[aria-label="已置顶"]').waitFor()
  await old.close()
  await a.bringToFront()
  record('005-AC-01',{pref,stale:409,total:1,priorReleaseRefresh:true})
  await button(a,'返回消息').click()
  await a.locator('.online').waitFor()
  await view(a,'关闭免打扰')
  await view(a,'收起会话')
  await row(a,ab).waitFor({state:'detached'})
  await a.reload()
  await button(a,'已收起 1').click()
  await select(a,ab)
  await view(a,'移回消息列表')
  await until(async()=>!(await room(a,ab)).view.archived)
  await view(a,'收起会话')
  await row(a,ab).waitFor({state:'detached'})
  const start=now()
  const restored=await send(b,'return')
  await row(a,ab).waitFor()
  assert.equal(await row(a,ab).count(),1)
  assert(now()-start<=15000)
  record('005-AC-02',{elapsed:now()-start,restored:1})
  await select(a,ab)
  await select(c,ab)
  await visible(c,restored.clientId)
  await contexts[2].setOffline(true)
  await c.locator('.shield').waitFor()
  const held=Promise.withResolvers(),release=Promise.withResolvers()
  await a.route('**/view',async route=>{
    held.resolve()
    await release.promise
    await route.continue()
  },{times:1})
  const clear=view(a,'清空聊天记录',true)
  await held.promise
  let kept,clearing
  try {
    kept=await send(b,'after clear')
    // A push can arrive before the held clear request even reaches the server.
    await visible(a,kept.clientId)
    assert.equal(await item(a,original).count(),1)
  } finally {
    clearing=now()
    release.resolve()
  }
  await clear
  assert.equal((await room(a,ab)).view.clearedThrough,restored.seq)
  const legacy=await api(a,messages+'?after=0')
  assert.deepEqual(legacy.data.items.map(m=>m.clientId),[kept.clientId])
  await item(a,original).waitFor({state:'detached'})
  await visible(a,kept.clientId)
  assert.equal(await item(a,original).count(),0)
  assert.equal(await a.locator('article').count(),1)
  const foreground=now()-clearing
  assert(foreground<=15000)
  const retry={text:'mine before clear',friendEpoch:'1'}
  assert.equal((await api(a,messages+'/'+original.clientId,'PUT',retry)).status,403)
  assert.equal((await api(a,messages+'/'+original.clientId+'/verify','POST',retry)).status,403)
  assert.equal((await api(b,messages+'?after=0')).data.items.length,4)
  assert.equal(await item(b,original).count(),1)
  const rejoin=now()
  await contexts[2].setOffline(false)
  await c.locator('.online:visible').waitFor({timeout:30000})
  await visible(c,kept.clientId)
  await until(async()=>await item(c,original).count()===0)
  assert.equal(await c.locator('article').count(),1)
  assert(now()-rejoin<=30000)
  record('005-AC-03-04',{foreground,elapsed:now()-rejoin,peer:4,visible:1,denial:403})

  await button(a,'设备').click()
  await contexts[2].setOffline(true)
  await c.locator('.shield').waitFor()
  const sent=await send(b,'private recall')
  await row(a,ab).locator('.badge').waitFor()
  const message=(await room(b,ab)).latest
  const recall=apiBase+'/messages/'+message.messageId+'/recall?generation=0'
  assert.equal((await api(a,recall,'PUT',{})).status,403)
  const since=now()
  await retract(b,sent)
  await until(async()=>await row(a,ab).getByTestId('preview').textContent()==='消息已撤回')
  assert.equal(await row(a,ab).locator('.badge').count(),0)
  assert.equal((await api(b,recall,'PUT',{})).status,200)
  const replay=await api(b,messages+'/'+sent.clientId,'PUT',{text:'private recall',friendEpoch:'1'})
  assert.equal(replay.status,200)
  assert.equal(replay.data.messageId,message.messageId)
  assert.equal(replay.data.text,'')
  assert.equal(replay.data.recalled,true)
  const online=now()-since
  assert(online<=15000)
  await button(a,'返回消息').click()
  await item(a,sent).locator('.retracted').waitFor()
  const recover=now()
  await contexts[2].setOffline(false)
  await item(c,sent).locator('.retracted').waitFor({timeout:30000})
  assert.equal(await item(c,sent).locator('.body').count(),0)
  assert(now()-recover<=30000)
  record('005-AC-05',{online,offline:now()-recover,replay:200})
  const group=async(p,action,fields={})=>{
    const r=await api(p,'/api/v4/groups','POST',{operationId:randomUUID(),action,...fields})
    assert.equal(r.status,200)
    return r.data.result
  }
  const g=await group(a,'create',{name:'共同会话'})
  const invitation=await group(a,'invite',{groupId:g,username:B})
  await group(b,'accept',{groupId:g,invitationId:invitation})
  await Promise.all([a,b,c].map(p=>select(p,g)))
  const groupText=await send(b,'group recall')
  await visible(a,groupText.clientId)
  await visible(c,groupText.clientId)
  await contexts[2].setOffline(true)
  await c.locator('.shield').waitFor()
  await retract(b,groupText)
  await item(a,groupText).locator('.retracted').waitFor()
  const restart=control('replace')
  assert.notEqual(restart.before,restart.after)
  await contexts[2].setOffline(false)
  await c.locator('.online:visible').waitFor({timeout:30000})
  await item(c,groupText).locator('.retracted').waitFor()
  assert.equal(await item(c,groupText).locator('.body').count(),0)
  await view(a,'清空聊天记录',true)
  await item(c,groupText).waitFor({state:'detached'})
  assert.equal(await item(b,groupText).count(),1)
  const rows=control('snapshot',[original.clientId,sent.clientId,groupText.clientId])
  assert.equal(rows.length,3)
  assert(rows.every(r=>r.events===1))
  assert.equal(control('observe',[],[pw,A,B,C,'private recall','group recall']).leaks,0)
  record('005-AC-06',{events:3,restart:true,leaks:0})
  await Promise.all(contexts.map(ctx=>ctx.close()))
}
