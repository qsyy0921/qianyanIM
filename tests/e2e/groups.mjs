import assert from 'node:assert/strict'
import { randomUUID } from 'node:crypto'
import { setTimeout as sleep } from 'node:timers/promises'
import { api, login, button, send, visible } from './social.mjs'
import { holdHistory, intercept } from './faults/network.mjs'

const row=(p,id)=>p.locator('[data-room="'+id+'"]')
const work=async p=>{
  const r=await api(p,'/api/v4/workspace')
  assert.equal(r.status,200)
  return r.data
}
const open=async(p,id)=>{
  await row(p,id).click()
  await p.locator('.online:visible').waitFor()
}
async function until(check,ms=15000){
  const start=performance.now()
  while(!await check()){
    if(performance.now()-start>ms) throw Error('Group timeout '+String(check).slice(0,50))
    await sleep(100)
  }
}
const confirm=async(p,label)=>{
  p.once('dialog',d=>d.accept())
  await button(p,label).click()
}

export async function groups({browser,base,tag,record,control,now}){
  const contexts=await Promise.all([1,2,3].map(()=>browser.newContext()))
  const [a,b,c]=await Promise.all(contexts.map(async ctx=>{
    const page=await ctx.newPage()
    page.setDefaultTimeout(14900)
    await page.goto(base)
    return page
  }))
  control('resetWindow')
  control('ageWindow')
  const [A,B,C]=['g','h','j'].map(ch=>'qy'+tag+ch)
  const password=randomUUID()
  for(const [page,username] of [[a,A],[b,B],[c,C]]){
    assert.equal((await api(page,'registrations','POST',{username,displayName:username,password})).status,201)
    await login(page,username,password)
  }
  for(const [page,username] of [[b,B],[c,C]]){
    const request=await api(a,'friend-requests','POST',{operationId:randomUUID(),username})
    assert.equal(request.status,200)
    assert.equal((await api(page,'friend-requests/'+request.data.id+'/decision','POST',
      {operationId:randomUUID(),action:'accept'})).status,200)
  }
  await button(a,'群聊').click()
  await a.getByPlaceholder('群名称').fill('读书会')
  await button(a,'创建群聊').click()
  await a.locator('.online:visible').waitFor()
  const g=(await work(a)).rooms.find(r=>r.group).id
  const path='/api/v4/groups/'+g+'/messages'
  const denied=async p=>assert.equal((await api(p,path+'?generation=1')).status,403)
  const before=await send(a,'before join')
  await button(a,'群管理').click()
  const invite=async(p,name)=>{
    await a.locator('.row').filter({hasText:'@'+name}).getByText('邀请',{exact:true}).click()
    await a.getByText('邀请已发送').waitFor()
    await button(p,'群聊').click()
    await button(p,'加入').waitFor()
    await denied(p)
    await button(p,'加入').click()
    await p.locator('.online:visible').waitFor()
    assert.equal(await p.locator('article[data-client="'+before.clientId+'"]').count(),0)
    await a.locator('.row').filter({hasText:'@'+name}).getByText('移除',{exact:true}).waitFor()
  }
  await invite(b,B)
  await invite(c,C)
  await a.getByPlaceholder('群名称').fill('周末读书会')
  const rename=now()
  await button(a,'修改群名').click()
  await row(b,g).getByText('周末读书会').waitFor()
  assert(now()-rename<=15000)
  await button(a,'返回消息').click()
  await a.locator('.online').waitFor()
  record('004-AC-01-02',{members:3,rename:now()-rename,denied:403})
  const first=await send(b,'hello')
  await visible(a,first.clientId)
  await visible(c,first.clientId)
  await button(c,'设备').click()
  const release=await holdHistory(a)
  const lost=await intercept(a,'lost')
  await a.fill('textarea','one copy')
  await a.click('.tools button')
  const stored=await lost.promise
  assert.equal(stored.status,201)
  const ack=a.waitForResponse(r=>r.url().endsWith('/messages/'+stored.client))
  await button(a,'重试').click()
  const reply=await ack
  assert.equal(reply.status(),200)
  assert.equal((await reply.json()).messageId,stored.messageId)
  await release()
  await visible(b,stored.client)
  await row(c,g).locator('.badge').waitFor()
  const third=await api(c,path+'/'+randomUUID(),'PUT',{text:'third',generation:'1'})
  assert.equal(third.status,201)
  for(const p of [a,b]){
    await visible(p,third.data.clientId)
    assert.equal(await p.locator('article[data-client="'+stored.client+'"]').count(),1)
    assert.equal(await p.locator('.read').count(),0)
  }
  const changed=control('replace')
  assert.notEqual(changed.before,changed.after)
  await a.locator('.online:visible').waitFor({timeout:30000})
  const history=await api(a,path+'?generation=1')
  assert.equal(history.data.items.find(m=>m.clientId===stored.client).messageId,stored.messageId)
  const sql=control('snapshot',[stored.client])
  assert.equal(sql.length,1)
  assert.equal(sql[0].events,1)
  record('004-AC-06',{unique:1,events:1,switched:true})
  await button(a,'群管理').click()
  const start=now()
  a.once('dialog',d=>d.accept())
  await a.locator('.row').filter({hasText:'@'+B}).getByText('移除',{exact:true}).click()
  await a.locator('.row').filter({hasText:'@'+B}).getByText('邀请',{exact:true}).waitFor()
  await denied(b)
  await row(b,g).waitFor({state:'detached'})
  assert.equal(await b.locator('.thread').count(),0)
  const removal=now()-start
  assert(removal<=15000)
  await button(a,'返回消息').click()
  await a.locator('.online:visible').waitFor()
  const missed=await send(a,'hidden from returning member')
  await button(a,'群管理').click()
  await invite(b,B)
  assert.equal(await b.locator('article').count(),0)
  assert.equal((await api(b,path+'/'+randomUUID(),'PUT',{text:'old send',generation:'1'})).status,403)
  const rejoined=(await work(b)).rooms.find(r=>r.id===g)
  assert.equal(rejoined.group.generation,'2')
  assert.equal(rejoined.group.joinedAfter,missed.seq)
  assert.equal(rejoined.unread,'0')
  assert.equal(rejoined.latest,null)
  await button(a,'返回消息').click()
  await a.locator('.online').waitFor()
  await open(c,g)
  await button(c,'群管理').click()
  await confirm(c,'退出群聊')
  await row(c,g).waitFor({state:'detached'})
  await denied(c)
  await button(c,'退出登录').click()
  control('ageWindow')
  await login(c,B,password)
  await open(c,g)
  await contexts[2].setOffline(true)
  await c.locator('.shield').waitFor()
  record('004-AC-04-05',{removal,generation:2,oldSend:403})
  const batch=[]
  for(let i=0;i<10;i++) batch.push(await send(a,'group '+i))
  await visible(b,batch.at(-1).clientId)
  if(await button(b,'回到最新 ↓').isVisible()) await button(b,'回到最新 ↓').click()
  await until(async()=> (await work(b)).rooms.find(r=>r.id===g).unread==='0')
  const recovery=now()
  await contexts[2].setOffline(false)
  await c.locator('.online:visible').waitFor({timeout:30000})
  await visible(c,batch.at(-1).clientId)
  const ids=await c.locator('article[data-seq]').evaluateAll(nodes=>nodes.map(n=>n.dataset.client))
  assert.deepEqual(ids,batch.map(m=>m.clientId))
  assert.equal(await row(c,g).locator('.badge').count(),0)
  assert.equal(await a.locator('.read').count(),0)
  const elapsed=now()-recovery
  assert(elapsed<=30000)
  record('004-AC-07',{elapsed,count:ids.length})
  await button(a,'群管理').click()
  await confirm(a,'解散群聊')
  await Promise.all([a,b,c].map(async p=>{
    await row(p,g).waitFor({state:'detached'})
    await denied(p)
  }))
  const audit=control('observe',[],[password,A,B,C,'周末读书会'])
  assert.equal(audit.leaks,0)
  record('004-AC-03',{dissolved:true,leaks:0})
  await Promise.all(contexts.map(ctx=>ctx.close()))
}
