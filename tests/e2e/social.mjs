import assert from 'node:assert/strict'
import { randomUUID } from 'node:crypto'

export const button = (p,name) => p.getByRole('button',{name,exact:true})
export async function api(p,path,method='GET',body,sid) {
  return p.evaluate(async ({path,method,body,sid})=>{
    const session=sid??document.querySelector('main')?.dataset.session
    const r=await fetch(path.startsWith('/')?path:'/api/v2/'+path,{method,headers:{
      'Content-Type':'application/json','X-QY-Request':'1',...(session?{'X-QY-Session':session}:{})
    },body:body && JSON.stringify(body)})
    const data=await r.text()
    return {status:r.status,data:data?JSON.parse(data):null,id:r.headers.get('X-Request-Id'),wait:r.headers.get('Retry-After')}
  },{path,method,body,sid})
}
async function socket(p,id,sid,legacy=false) {
  return p.evaluate(({id,sid,legacy})=>new Promise(resolve=>{
    const ws=new WebSocket('ws://'+location.host+'/ws/'+(legacy?'v1':'v2')+'?room='+id+'&session='+sid)
    ws.onopen=()=>{ws.close();resolve(true)}
    ws.onerror=()=>resolve(false)
  }),{id,sid,legacy})
}
export async function login(p,user,password) {
  await p.fill('[name=username]',user)
  await p.fill('[name=password]',password)
  await button(p,'登录').click()
  await p.locator('aside').waitFor()
  return p.locator('main').getAttribute('data-session')
}
async function register(p,user,password) {
  await button(p,'注册新账号').click()
  await p.fill('[name=username]',' '+user.toUpperCase()+' ')
  await p.fill('[name=displayName]','小千')
  await p.fill('[name=password]',password)
  await button(p,'注册').click()
  await p.getByText('注册成功',{exact:false}).waitFor()
}
async function apply(a,b,name) {
  await button(a,'联系人').or(a.locator('nav button').first()).first().click()
  await a.getByPlaceholder('输入完整千言号').fill(' '+name.toUpperCase()+' ')
  await button(a,'查找').click()
  await button(a,'申请好友').click()
  await button(a,'撤回').waitFor()
  await b.locator('nav button').first().click()
  await button(b,'同意').click()
  await button(a,'返回消息').click()
  await Promise.all([a,b].map(async p=>{
    await p.locator('[data-room]').first().click()
    await p.locator('.online').waitFor()
  }))
}
export const visible=(p,id)=>p.locator('article[data-client="'+id+'"][data-seq]').waitFor()
export async function send(p,text) {
  const result=p.waitForResponse(r=>r.request().method()==='PUT' && r.url().includes('/messages/'))
  await p.fill('textarea',text)
  await p.click('.tools button')
  const r=await result
  assert.equal(r.status(),201)
  const {clientId,seq,conversationId}=await r.json()
  assert.equal(typeof seq,'string')
  await visible(p,clientId)
  return {clientId,seq,conversationId}
}
const command=(p,path,method,fields={})=>api(p,path,method,{operationId:randomUUID(),...fields})
const ws=async p=>(await api(p,'workspace')).data
const decision=(p,id,action)=>command(p,'friend-requests/'+id+'/decision','POST',{action})
const request=(p,username)=>command(p,'friend-requests','POST',{username})
const messages=id=>'conversations/'+id+'/messages'

export async function social({browser,base,tag,record,control,now}) {
  const [one,two,three]=await Promise.all([1,2,3].map(()=>browser.newContext()))
  const [a,b,c]=await Promise.all([one,two,three].map(async ctx=>{
    const p=await ctx.newPage()
    p.setDefaultTimeout(14500)
    await p.goto(base)
    await p.locator('form').waitFor()
    return p
  }))
  control('resetWindow')
  const [A,B,C]=['a','b','c'].map(s=>'qy'+tag+s)
  const pw=randomUUID()
  const demo='50000000-0000-4000-8000-000000000001'
  assert.equal((await api(c,'directory/lookup','POST',{username:'alice'})).status,401)
  assert.equal((await api(c,'/api/v1/session','POST',{})).status,426)
  assert.equal(await socket(c,demo,'',true),false)
  const duplicate={username:C,displayName:'甲',password:pw}
  const alternate={username:C.toUpperCase(),displayName:'乙',password:randomUUID()}
  const race=await Promise.all([api(c,'registrations','POST',duplicate),api(b,'registrations','POST',alternate)])
  assert.deepEqual(race.map(r=>r.status).sort(),[201,409])
  const [winner,loser]=race[0].status===201?[duplicate,alternate]:[alternate,duplicate]
  const bad=await api(c,'session','POST',loser)
  assert.equal(bad.status,400)
  const invalid=await api(c,'session','POST',{username:C,password:loser.password})
  const unknown=await api(c,'session','POST',{username:C+'x',password:pw})
  assert.equal(invalid.status,401)
  assert.equal(unknown.data.code,invalid.data.code)
  assert.equal(control('account',[C]),'1|0')
  assert.equal((await api(c,'registrations','POST',loser)).status,409)
  await register(a,A,pw)
  await register(b,B,pw)
  assert.equal(control('account',[A]),'1|0')
  const limit=await api(c,'registrations','POST',duplicate)
  assert.equal(limit.status,429)
  assert(Number(limit.wait)>0)
  const [sa,sb,sc]=await Promise.all([login(a,A,pw),login(b,B,pw),login(c,C,winner.password)])
  assert.equal((await ws(c)).user.name,winner.displayName)
  assert.equal((await ws(a)).rooms.length,0)
  assert.equal((await api(a,messages(demo))).status,403)
  for (const value of [A.slice(0,-1),'小千']) {
    const found=await api(a,'directory/lookup','POST',{username:value})
    assert(!found.data.username)
  }
  assert.equal((await api(a,'directory/lookup','POST',{username:A})).data.allowed,false)
  assert.equal((await request(a,A)).status,403)
  record('registration',{race:race.map(r=>[r.id,r.status]),retryAfter:limit.wait,beforeLogin:'1|0',thirdParty:403})
  await apply(a,b,B)
  const room=(await ws(a)).rooms[0].id
  assert.equal((await ws(b)).rooms[0].id,room)
  const path=messages(room)
  const first=await send(a,tag+' first')
  await visible(b,first.clientId)
  const reply=await send(b,tag+' reply')
  await visible(a,reply.clientId)
  const stranger=await Promise.all([api(c,path),api(c,path+'?after=1'),api(c,path+'/'+randomUUID(),'PUT',{text:'x',friendEpoch:'1'}),
    api(c,path+'/'+first.clientId+'/verify','POST',{text:tag+' first'})])
  assert(stranger.every(r=>r.status===403 && !r.data.items))
  assert.equal(await socket(c,room,sc),false)
  await b.bringToFront()
  await two.setOffline(true)
  await b.locator('.offline:visible').first().waitFor()
  const batch=[]
  for(let i=0;i<10;i++) batch.push(await send(a,tag+' sequence '+i))
  const began=now()
  await two.setOffline(false)
  const [online,complete]=await Promise.all([
    b.locator('.online').waitFor().then(()=>now()-began),
    Promise.all(batch.map(m=>visible(b,m.clientId))).then(()=>now()-began)
  ])
  assert(Math.max(online,complete)<=30000)
  for(const p of [a,b]) assert.deepEqual(await p.locator('article[data-seq]').evaluateAll(nodes=>nodes.map(n=>n.dataset.seq)),
    [first,reply,...batch].map(m=>m.seq))
  await visible(a,(await send(b,tag+' received')).clientId)
  const rows=control('snapshot',batch.map(m=>m.clientId))
  assert.equal(rows.length,10)
  assert(rows.every(r=>r.events===1))
  record('E-01',{room,online,complete,rows,denied:stranger.map(r=>r.status),pair:control('pair',[room])})
  await multi({a,b,c,A,B,C,room,tag,record,control,now})
  await button(c,'退出登录').click()
  const notifications=[]
  c.on('websocket',s=>s.on('framereceived',e=>{
    if(s.url().includes('session='+sa2) && String(e.payload).includes('seq')) notifications.push(now())
  }))
  const sa2=await login(c,A,pw)
  await c.locator('[data-room="'+room+'"]').click()
  await c.locator('.online').waitFor()
  const extra=await three.newPage()
  await extra.goto(base)
  await extra.locator('aside').waitFor()
  assert.equal(await extra.locator('main').getAttribute('data-session'),sa2)
  const list=(await api(a,'sessions')).data
  assert.equal(list.length,2)
  assert.equal(list.filter(d=>d.current).length,1)
  for(const device of list) {
    assert.equal(device.expiresAt-device.issuedAt,43200000)
    assert.deepEqual(Object.keys(device).sort(),['browser','current','expiresAt','id','issuedAt','platform'])
  }
  assert.equal((await api(b,'sessions/'+sa2,'DELETE')).status,204)
  assert.equal((await api(b,'sessions/'+randomUUID(),'DELETE')).status,204)
  assert.equal((await api(a,'sessions/'+sa2,'DELETE',null,sb)).status,401)
  await button(a,'设备').click()
  const revoke=button(a,'退出设备')
  a.once('dialog',dialog=>dialog.dismiss())
  await revoke.click()
  assert.equal((await api(a,'sessions')).data.length,2)
  await c.bringToFront()
  const visibility=await Promise.all([c,extra].map(p=>p.evaluate(()=>document.visibilityState)))
  assert.deepEqual(visibility,['visible','visible'])
  a.once('dialog',dialog=>dialog.accept())
  const ack=a.waitForResponse(r=>r.request().method()==='DELETE')
  await revoke.click()
  assert.equal((await ack).status(),204)
  const revoked=now()
  const cleanup=[c,extra].map(p=>p.locator('form').waitFor().then(()=>now()-revoked))
  const denied=await api(c,path,'GET',null,sa2)
  assert.equal(denied.status,401)
  assert.equal(await socket(c,room,sa2),false)
  const late=await send(b,tag+' after revoke')
  const delays=await Promise.all(cleanup)
  assert(Math.max(...delays)<=15000)
  await extra.close()
  await button(a,'返回消息').click()
  await visible(a,late.clientId)
  const again=await login(c,A,pw)
  await c.locator('[data-room="'+room+'"]').click()
  assert.notEqual(again,sa2)
  await visible(c,late.clientId)
  assert.equal(await c.locator('article[data-client="'+late.clientId+'"]').count(),1)
  assert.equal((await api(a,'sessions/'+sa2,'DELETE')).status,204)
  assert.equal((await api(c,'session')).status,200)
  assert(!notifications.some(t=>t>revoked))
  await api(a,'timing','POST',{phase:'cleanup',millis:Math.max(...delays)})
  record('E-02',{revoked,visibility,delays,denied:denied.status,notifications:[...notifications],seq:late.seq})
  await relations({a,b,c,A,B,sa,sb,path,room,tag,record,control,now,two})
  await sessions({a,b,c,A,pw,room,path,again,tag,record,control,now,three})
  const audit=control('observe',[first.clientId],[pw,alternate.password,A,B,C,tag])
  assert.equal(audit.leaks,0)
  record('socialAudit',{leaks:audit.leaks,metrics:audit.metrics})
  await Promise.all([one,two,three].map(ctx=>ctx.close()))
}

async function multi({a,b,c,A,C,room,tag,record,control,now}) {
  const start=now()
  const both=await Promise.all([request(a,C),request(c,A)])
  assert.equal(both[0].data.id,both[1].data.id)
  const incoming=(await ws(a)).requests[0].incoming?a:c
  const from=incoming===a?c:a
  const id=both[0].data.id
  assert.equal((await decision(from,id,'accept')).status,403)
  assert.equal((await decision(incoming,id,'withdraw')).status,403)
  const op={operationId:randomUUID(),action:'accept'}
  const accept='friend-requests/'+id+'/decision'
  const r=await api(incoming,accept,'POST',op)
  const other=r.data.result
  assert.equal((await api(incoming,accept,'POST',op)).data.result,other)
  assert.equal((await api(incoming,accept,'POST',{...op,action:'reject'})).status,409)
  const tab=p=>a.locator('[data-room="'+p+'"]')
  await tab(other).waitFor()
  await c.locator('[data-room="'+other+'"]').click()
  const elapsed=now()-start
  assert(elapsed<15000)
  const gate=Promise.withResolvers(),ready=Promise.withResolvers()
  await a.route('**/messages/*',async route=>{
    const response=await route.fetch()
    ready.resolve(await response.json())
    await gate.promise
    await route.fulfill({response}).catch(()=>{})
  },{times:1})
  await a.fill('textarea',tag+' delayed')
  await a.click('.tools button')
  const old=await ready.promise
  await tab(other).click()
  await a.locator('.online').waitFor()
  const newer=await send(a,tag+' new chat')
  await visible(c,newer.clientId)
  await a.fill('textarea','draft')
  const late=await send(b,tag+' late')
  gate.resolve()
  assert.equal(await a.locator('textarea').inputValue(),'draft')
  await tab(room).click()
  await visible(a,late.clientId)
  await visible(a,old.clientId)
  assert.equal(await a.locator('article[data-client="'+newer.clientId+'"]').count(),0)
  await tab(other).click()
  assert.equal(await a.locator('textarea').inputValue(),'draft')
  await tab(room).click()
  await a.locator('.online').waitFor()
  record('multi',{elapsed,pair:control('pair',[other]),rows:control('snapshot',[old.clientId,newer.clientId,late.clientId])})
}

async function relations({a,b,A,B,sa,sb,path,room,tag,record,control,now,two}) {
  let epoch='1'
  const block=async (p,target,on)=>{
    const view=await ws(p)
    const item=[...view.rooms,...view.requests,...view.blocks].find(r=>r.username===target)
    const result=await command(p,'blocks/'+target,on?'PUT':'DELETE',{blockVersion:item.blockVersion})
    assert.equal(result.status,200)
  }
  async function restore() {
    const r=await request(b,A)
    assert.equal(r.status,200)
    assert.equal((await decision(a,r.data.id,'accept')).data.result,room)
    epoch=String(BigInt(epoch)+1n)
    assert.equal((await ws(a)).rooms.find(r=>r.id===room).friendEpoch,epoch)
    await Promise.all([a,b].map(p=>p.locator('textarea').waitFor()))
  }
  for(const kind of ['delete','block']) {
    const k1=randomUUID(),k2=randomUUID(),k3=randomUUID()
    const body={text:tag+kind,friendEpoch:epoch}
    const put=(k,data=body)=>api(a,path+'/'+k,'PUT',data)
    if(kind==='block'){
      await b.bringToFront()
      await two.setOffline(true)
      await b.locator('.offline:visible').first().waitFor()
    }
    const lost=await put(k1)
    assert.equal(lost.status,201)
    const before=control('snapshot',[k1,k2])
    assert.equal(before.length,1)
    const remove={operationId:randomUUID(),friendEpoch:epoch}
    if(kind==='delete') assert.equal((await api(a,'friends/'+B,'DELETE',remove)).status,200)
    else await block(a,B,true)
    const closed=now()
    assert.equal((await put(k2)).status,403)
    assert.equal((await put(k1)).data.messageId,lost.data.messageId)
    assert.equal((await put(k1,{...body,text:'different'})).status,409)
    assert.equal((await api(a,path+'/'+k1+'/verify','POST',{text:body.text})).data.seq,lost.data.seq)
    assert.equal((await api(a,path+'/'+k2+'/verify','POST',{text:body.text})).status,404)
    assert.equal(await socket(a,room,sa),false)
    if(kind==='block') await two.setOffline(false)
    await Promise.all([a,b].map(p=>p.locator('.readonly').waitFor()))
    const elapsed=now()-closed
    assert(elapsed<=15000)
    await visible(b,k1)
    assert.equal(await socket(b,room,sb),false)
    assert.equal((await api(b,path)).status,200)
    if(kind==='block'){
      const lookup=username=>api(b,'directory/lookup','POST',{username})
      assert.deepEqual((await lookup(A)).data,(await lookup(A+'unknown')).data)
      assert.equal((await request(b,A)).status,403)
      await block(b,A,true)
      await block(a,B,false)
      assert.equal((await request(a,B)).status,403)
      await block(b,A,false)
      assert.equal((await put(k2)).status,403)
    }
    const stopped=control('pair',[room])
    await restore()
    if(kind==='delete') assert.equal((await api(a,'friends/'+B,'DELETE',remove)).status,200)
    assert.equal((await put(k2)).status,409)
    assert.equal((await put(k1)).status,200)
    const fresh=await put(k3,{text:tag+' fresh',friendEpoch:epoch})
    assert.equal(fresh.status,201)
    assert.equal(BigInt(fresh.data.seq),BigInt(lost.data.seq)+1n)
    await visible(b,k3)
    const frames=[]
    b.on('websocket',s=>s.on('framereceived',e=>{if(String(e.payload).includes('seq')) frames.push(JSON.parse(e.payload).seq)}))
    await b.reload()
    await b.locator('[data-room="'+room+'"]').click()
    await b.locator('.online').waitFor()
    assert(Number(control('replay',[k1]))>0)
    await visible(b,k3)
    const rows=control('snapshot',[k1,k2,k3])
    assert(!frames.includes(lost.data.seq))
    assert.deepEqual(rows.map(r=>r.client),[k1,k3])
    assert(rows.every(r=>r.events===1))
    record('E-03-'+kind,{elapsed,stopped,epoch,before,rows,pair:control('pair',[room])})
  }
}

async function sessions({a,b,c,A,pw,room,path,again,tag,record,control,now,three}) {
  await three.setOffline(true)
  await c.locator('.offline:visible').first().waitFor()
  await api(a,'sessions/'+again,'DELETE')
  const offline=await send(b,tag+' offline revoke')
  const calls=[]
  c.on('request',r=>{if(r.url().includes('/api/')) calls.push(new URL(r.url()).pathname.split('/')[3])})
  await three.setOffline(false)
  await c.locator('form').waitFor()
  assert(['session','workspace'].includes(calls[0]))
  for(const [route,method,body] of [[path,'GET'],[path+'/'+randomUUID(),'PUT',{friendEpoch:'3',text:'old'}],
     ['friend-requests','POST',{operationId:randomUUID(),username:A}]]){
    assert.equal((await api(c,route,method,body,again)).status,401)
  }
  assert.equal(await socket(c,room,again),false)
  const next=await login(c,A,pw)
  await c.locator('[data-room="'+room+'"]').click()
  await visible(c,offline.clientId)
  assert.equal(control('expire',[next]),'43200')
  const start=now()
  const before=await api(c,'session')
  assert.equal(before.status,200)
  await c.locator('form').waitFor({timeout:15000})
  const elapsed=now()-start
  assert.equal((await api(c,'session')).status,401)
  assert.equal((await api(a,'session')).status,200)
  record('sessions',{first:calls[0],offline:offline.seq,elapsed})
}
