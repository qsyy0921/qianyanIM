import { createRequire } from 'node:module'
import { execFileSync } from 'node:child_process'
import { randomUUID, createHash } from 'node:crypto'
import { writeFileSync, mkdirSync, readFileSync } from 'node:fs'
import { join } from 'node:path'
import { fileURLToPath } from 'node:url'
import { setTimeout as sleep } from 'node:timers/promises'
import assert from 'node:assert/strict'
import { social } from './social.mjs'
import { duplicateLast, holdHistory, intercept } from './faults/network.mjs'

process.env.QY_SIX = '1' // Keep the controller on the same isolated release as this runner.
const { chromium } = createRequire(new URL('../../web/package.json',import.meta.url))('playwright')
const root = fileURLToPath(new URL('../../',import.meta.url))
const external = join(root,'../qianyanIM-runtime/evidence')
const tag = randomUUID().slice(0,8)
const folder = join(external,'006',tag)
mkdirSync(folder,{recursive:true})
const base = 'http://localhost:5174'
const path = '/api/v2/conversations/50000000-0000-4000-8000-000000000001/messages'
const start = performance.now()
const now = () => Math.round(performance.now()-start)
const report = { tag, version:'0.1.0', started: new Date(), results:{} }
let step = 'init'
function record(id,data) {
  report.results[id] = { at:now(), data }
  writeFileSync(join(folder,'report.json'),JSON.stringify(report,null,2))
  console.log(tag,id,now()+'ms')
}
function control(mode,ids=[],input=[]) {
  try {
    return JSON.parse(execFileSync('python',['-X','utf8','tests/e2e/control.py',mode,...ids],
      {cwd:root,input:JSON.stringify(input),encoding:'utf8',timeout:210000,stdio:['pipe','pipe','pipe']}))
  } catch (e) {
    throw new Error('Controller '+mode+' failed: '+e.status+' '+e.stderr?.trim().split('\n').at(-1)?.slice(0,80))
  }
}
const passwords = control('credentials')
const cookies = []
const browser = await chromium.launch({channel:'chrome'})
const contexts = await Promise.all([1,2,3].map(() => browser.newContext()))
const [a,b,c] = contexts
let alice, bob
const all = []
const shot = (page,id) => page.screenshot({path:join(folder,id+'.png')})
const selectDirect = async p => {
  await p.locator('[data-room="50000000-0000-4000-8000-000000000001"]').click({timeout:30000})
}
const online = async p => {
  if (!await p.locator('.thread').count()) await selectDirect(p)
  await p.locator('.online:visible').first().waitFor({timeout:30000})
}
const offline = async p => {
  await p.context().setOffline(true)
  await p.locator('.offline:visible').first().waitFor()
}
const check = async (p,items) => {
  for (const item of items) {
    const row = p.locator('article[data-client="'+item.client+'"][data-seq="'+item.seq+'"]')
    await row.waitFor({timeout:15000})
    assert.equal(await row.count(),1)
    assert.equal(await row.getAttribute('data-sender'),item.sender)
    assert.equal(await row.locator('.body').textContent(),item.text)
    if (await row.evaluate(e=>e.classList.contains('mine'))) assert.match(await row.innerText(),/已发送/)
  }
  const seqs=await p.locator('article[data-seq]').evaluateAll(nodes=>nodes.map(n=>n.dataset.seq))
  assert.deepEqual(seqs,Array.from(new Set(seqs)).sort((x,y)=>BigInt(x)<BigInt(y)?-1:1))
  return seqs.filter(seq=>items.some(i=>i.seq===seq))
}
async function page(ctx,login,wait=true) {
  const p = await ctx.newPage()
  p.setDefaultTimeout(11000)
  await p.goto(base)
  if (login) {
    await p.fill('[name=username]',login)
    await p.fill('[name=password]',passwords[login])
    await p.click('form button:first-of-type')
    await p.locator('aside').waitFor()
    cookies.push(...(await ctx.cookies()).map(x=>x.value))
  }
  if (wait) await online(p)
  return p
}
async function type(p,text) {
  await p.fill('textarea',text)
  await p.click('.tools button')
}
async function send(p,label) {
  const text=tag+' '+label
  const began=now()
  const accepted=p.waitForResponse(r=>r.request().method()==='PUT' && r.url().includes('/messages/'))
  await type(p,text)
  const response=await accepted
  assert.equal(response.status(),201)
  const {clientId:client,seq,messageId:id,senderId:sender}=await response.json()
  const item={client,seq,id,sender,text,began,ack:now()}
  await check(p,[item])
  all.push(item)
  return item
}
function verifyDB(items) {
  const rows=control('snapshot',items.map(i=>i.client))
  assert.equal(rows.length,items.length)
  for (const i of items) {
    const row=rows.find(r=>r.client===i.client)
    assert.equal(row.id,i.id)
    assert.equal(String(row.seq),i.seq)
    assert.equal(row.sender,i.sender)
    assert.equal(row.events,1)
    assert.equal(row.checksum,createHash('md5').update(i.text).digest('hex'))
  }
  return rows.map(({checksum,...row})=>row)
}
async function put(p,client,text,forge=false) {
  return p.evaluate(async ({path,client,text,forge})=>{
    const r=await fetch(path+'/'+client,{method:'PUT',headers:{'Content-Type':'application/json','X-QY-Request':'1','X-QY-Session':document.querySelector('main').dataset.session??''},
      body:JSON.stringify(forge?{text,senderId:'bob'}:{text,friendEpoch:'1'})})
    const {messageId,seq,code,senderId}=await r.json()
    return {status:r.status,messageId,seq,code,senderId}
  },{path,client,text,forge})
}
async function deny(p) {
  const result=await put(p,randomUUID(),tag+' hidden')
  const history=await p.evaluate(async path=>{
    const r=await fetch(path+'?after=0')
    return [r.status, !!(await r.json()).items]
  },path)
  const ws=await p.evaluate(path=>new Promise(resolve=>{
    const socket=new WebSocket('ws://'+location.host+'/ws/v2?room='+path.split('/')[4]+'&session='+document.querySelector('main').dataset.session)
    socket.onopen=()=>{socket.close();resolve('open')}
    socket.onerror=()=>resolve('rejected')
  }),path)
  return [result.status,...history,ws]
}
function observation() { return control('observe',all.map(i=>i.client),[tag,...cookies]) }
async function basics() {
  step='AC-01'
  const first=await send(alice,'你好，周远 👋\n第二行')
  await check(bob,[first])
  const reply=await send(bob,'你好，林夏 🌙')
  const pair=[first,reply]
  const aa=await check(alice,pair),bb=await check(bob,pair)
  assert.deepEqual(aa,bb)
  await shot(alice,'AC01a')
  await shot(bob,'AC01b')
  record(step,{aa,bb,acks:pair.map(i=>i.ack),rows:verifyDB(pair)})
  step='AC-09'
  await Promise.all([alice.reload(),bob.reload()])
  await Promise.all([online(alice),online(bob)])
  await check(alice,pair)
  await check(bob,pair)
  const logs=observation().traces
  for (const i of pair) assert(logs.some(l=>l.includes(i.client)&&l.includes('result=stored')))
  record(step,{logs,rows:verifyDB(pair)})
  step='AC-02'
  const before=control('snapshot')
  await type(alice,'　 \n')
  await alice.getByText('不能发送空白消息').waitFor()
  assert.equal((await put(alice,randomUUID(),' 　')).status,422)
  assert.equal(before,control('snapshot'))
  const twins=[await send(alice,'重复文本'),await send(alice,'重复文本')]
  assert.notEqual(twins[0].client,twins[1].client)
  await check(alice,twins)
  await check(bob,twins)
  record(step,{blank:422,rows:verifyDB(twins)})
  step='AC-05'
  const counts=control('snapshot')
  const conflict=await put(alice,first.client,'不同的正文')
  assert.equal(conflict.status,409)
  assert.equal(control('snapshot'),counts)
  record(step,{conflict,counts,rows:verifyDB([first])})
  step='AC-08'
  const anonymous=await page(c,null,false)
  await anonymous.locator('form').waitFor()
  const one=await deny(anonymous)
  await anonymous.close()
  const guest=await page(c,'charlie',false)
  const two=await deny(guest)
  await guest.close()
  assert.deepEqual(one,[401,401,false,'rejected'])
  assert.deepEqual(two,[403,403,false,'rejected'])
  assert.equal(control('snapshot'),counts)
  const forged=await put(alice,first.client,first.text,true)
  assert.equal(forged.status,400)
  const leaks=observation().leaks
  assert.equal(leaks,0)
  record(step,{one,two,counts,leaks,forged})
}

async function failure(id,mode,change) {
  step=id
  const text=tag+' '+id
  const release=await holdHistory(alice)
  const action=await intercept(alice,mode)
  const began=now()
  await type(alice,text)
  const lost=await action.promise
  const {client}=lost
  assert.equal(lost.status,({rollback:503,unknown:503,before:0,lost:201})[mode])
  if (mode==='rollback') assert.equal(lost.code,'NOT_SAVED')
  if (mode==='unknown') assert.equal(lost.code,'OUTCOME_UNKNOWN')
  const locate=()=>alice.locator('article[data-client="'+client+'"]')
  const pending=mode==='rollback'?'未保存':'待确认'
  await locate().getByText(pending).waitFor()
  await locate().locator('button:enabled').waitFor()
  await shot(alice,id+'-first')
  const observed=control('snapshot',[client])
  const stored=mode==='unknown'||mode==='lost'
  assert.equal(observed.length,stored?1:0)
  if (!stored) assert.equal(await bob.locator('article[data-client="'+client+'"]').count(),0)
  const first=control('observe',[client],[tag,...cookies]).traces
  if (mode==='before') assert.equal(first.length,0)
  else assert(first.some(l=>l.includes('result='+(lost.code??'stored'))))
  let changeInfo,unblock
  if (change) {
    await alice.close()
    await release()
    changeInfo=control(change)
    if (change==='replace') assert.notEqual(changeInfo.before,changeInfo.after)
    alice=await a.newPage()
    unblock=await holdHistory(alice)
    await alice.goto(base)
    await selectDirect(alice)
    await locate().getByText('待确认').waitFor()
  }
  const retry=alice.waitForResponse(r=>r.request().method()==='PUT' && r.url().includes('/messages/'))
  await locate().locator('button').click()
  const response=await retry
  assert.equal(response.status(),stored?200:201)
  const {messageId:mid,seq,clientId}=await response.json()
  assert.equal(clientId,client)
  if (stored) {
    assert.equal(mid,observed[0].id)
    assert.equal(seq,String(observed[0].seq))
  }
  if (change) {
    assert.equal(lost.messageId,mid)
    assert.equal((await put(alice,client,text)).messageId,mid)
  }
  await (unblock??release)()
  const item={client,id:mid,seq,sender:'alice',text,began,ack:now()}
  all.push(item)
  await check(alice,[item])
  await check(bob,[item])
  await online(alice)
  assert.equal(await locate().count(),1)
  if (change==='replace') {
    const fresh=await send(alice,'实例接替')
    assert.equal(fresh.seq,String(BigInt(seq)+1n))
    await check(bob,[fresh])
    const attempts=control('observe',[client],[tag]).traces
    assert(attempts.some(l=>l.includes(changeInfo.before)&&l.includes('result=stored')))
    assert(attempts.some(l=>l.includes(changeInfo.after)&&l.includes('result=replayed')))
  }
  record(id,{began,lost,first,pending,observed,changeInfo,rows:verifyDB([item])})
}

async function ten() {
  step='AC-11'
  await bob.bringToFront()
  assert.equal(await bob.evaluate(()=>document.visibilityState),'visible')
  await offline(bob)
  const items=[]
  for (let n=1;n<=10;n++) items.push(await send(alice,'离线 '+n))
  const began=performance.now()
  await b.setOffline(false)
  const [connected,complete]=await Promise.all([
    online(bob).then(()=>performance.now()-began),
    check(bob,items).then(()=>performance.now()-began)
  ])
  const elapsed=Math.max(connected,complete)
  assert(elapsed<=30000)
  const reply=await send(bob,'收到十条消息')
  await check(alice,[reply])
  await shot(bob,'AC11')
  record(step,{connected,complete,elapsed,rows:verifyDB([...items,reply])})
}

async function recover() {
  step='AC-06'
  await offline(bob)
  const items=[]
  for (const letter of ['A','B','C']) items.push(await send(alice,letter))
  const restart=control('restart')
  await online(alice)
  const duplicate=await duplicateLast(bob)
  await b.setOffline(false)
  const pageBoundary=await Promise.race([duplicate.received,sleep(10000).then(()=>null)])
  assert.equal(pageBoundary?.duplicate,items.at(-1).seq)
  items.push(await send(alice,'D'))
  duplicate.release()
  await online(bob)
  await check(bob,items)
  const cursor=await bob.locator('.feed').getAttribute('data-cursor')
  assert.equal(cursor,items.at(-1).seq)
  await Promise.all([alice.reload(),bob.reload()])
  await Promise.all([online(alice),online(bob)])
  assert.deepEqual(await check(alice,items),await check(bob,items))
  record(step,{restart,pageBoundary,cursor,rows:verifyDB(items)})
  step='AC-07'
  await offline(bob)
  const last=await send(alice,'最后一条')
  const recovery=control('restart')
  await bob.close()
  await b.clearCookies()
  await b.setOffline(false)
  bob=await page(b,'bob')
  await check(bob,[last])
  await alice.reload()
  await online(alice)
  await check(alice,[last])
  record(step,{recovery,ack:last.ack,rows:verifyDB([last])})
}

async function metrics() {
  step='AC-14'
  let result
  for (let i=0;i<10;i++) {
    result=observation()
    if (result.metrics.ready_services===6 && result.metrics.im_stored_messages===result.stored && result.metrics.im_connections===2 && result.metrics.im_browser_recovery_seconds_count) break
    await sleep(900)
  }
  const {metrics:m,stored,leaks,traces}=result
  assert.equal(leaks,0)
  assert.equal(m.ready_services,6)
  assert.equal(m.im_connections,2)
  assert.equal(m.im_stored_messages,stored)
  for (const k of ['im_attempts_totalstored','im_attempts_totalreplayed','im_attempts_totalNOT_SAVED',
    'im_attempts_totalOUTCOME_UNKNOWN','im_browser_confirmation_seconds_count','im_browser_recovery_seconds_count'])
    assert(m[k]>0,k)
  for (const i of all) {
    assert(traces.some(l=>l.includes(i.client)&&l.includes('attempt=')))
    assert(traces.some(l=>l.includes(i.client)&&l.includes('notified')))
  }
  record(step,{...result,rows:verifyDB(all),client:all.map(({text,...i})=>i)})
}

try {
  record('baseline',control('baseline'))
  record('prepare',control('prepare'))
  if (process.env.QY_ONLY==='services') {
    step='services'
    record('fault',control('fault'))
    const {services}=await import('./services.mjs')
    await services({browser,base,tag,record,control,now,passwords})
  } else {
  if (!['social','boundary','reading','groups','personal'].includes(process.env.QY_ONLY)) {
  record('fault',control('fault'))
  alice=await page(a,'alice')
  bob=await page(b,'bob')
  await basics()
  await failure('AC-04','before')
  await failure('AC-12','rollback')
  await failure('AC-13','unknown')
  await ten()
  await metrics()
  await failure('AC-03','lost','restart')
  await failure('AC-15','lost','replace')
  await recover()
  step='B-07'
  const old=all.at(-1)
  const rollback=control('rollback')
  await alice.reload()
  await online(alice)
  await check(alice,[old])
  const fresh=await send(alice,'回退验证')
  await check(bob,[fresh])
  record(step,{rollback,rows:verifyDB([old,fresh])})
  const audit=observation()
  assert.equal(audit.leaks,0)
  record('final',{leaks:audit.leaks,rows:verifyDB(all),traces:audit.traces})
  } else record('isolated',control('replace'))
  await Promise.all(contexts.map(ctx=>ctx.close()))
  if (!['reading','groups','personal'].includes(process.env.QY_ONLY)) {
  step='002'
  if (process.env.QY_ONLY!=='boundary') await social({browser,base,tag,record,control,now})
  step='boundaries'
  const { boundaries }=await import('./boundaries.mjs')
  await boundaries({browser,base,tag,record,control,now,passwords})
  }
  if(!process.env.QY_ONLY || process.env.QY_ONLY==='reading') {
    step='reading'
    const {reading}=await import('./reading.mjs')
    await reading({browser,base,tag,record,control,now})
  }
  if(!process.env.QY_ONLY || process.env.QY_ONLY==='groups') {
    step='groups'
    const {groups}=await import('./groups.mjs')
    await groups({browser,base,tag,record,control,now})
  }
  if(!process.env.QY_ONLY || process.env.QY_ONLY==='personal') {
    step='personal'
    const {personal}=await import('./personal.mjs')
    await personal({browser,base,tag,record,control,now})
  }
  }
} catch (err) {
  const where=err.stack?.split('\n').filter(l=>l.includes('run.mjs')||l.includes('services.mjs')||l.includes('social.mjs')||l.includes('boundaries.mjs')||l.includes('reading.mjs')||l.includes('groups.mjs')||l.includes('personal.mjs')).slice(0,3)
  record('failure',{step,where,reason:err.name,detail:err.name==='AssertionError' ? err.message.slice(0,120) : err.message.split('\n')[0].slice(0,100)})
  console.error(step,err.name,where)
  process.exitCode=1
} finally {
  await browser.close()
  record('restored',control('restore'))
  if (!process.exitCode) record('cleanup',control('cleanup'))
  const after=control('baseline')
  record('after',after)
  for (const key of ['app','data']) assert.equal(after[key].fingerprint,report.results.baseline.data[key].fingerprint)
}
