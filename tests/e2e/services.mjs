import assert from 'node:assert/strict'
import { randomUUID } from 'node:crypto'
import { setTimeout as sleep } from 'node:timers/promises'
import { api, login, send, visible } from './social.mjs'

export async function services({browser,base,tag,record,control,now,passwords}) {
  assert.equal(process.env.QY_SIX,'1')
  const action=(mode,...args)=>control('six-'+mode,args)
  record('denied',{internal:action('deny')})
  const contexts=await Promise.all([1,2,3].map(()=>browser.newContext()))
  const frames=new Map()
  const [a,b,c]=await Promise.all(contexts.map(async ctx=>{
    await ctx.addInitScript(()=>{
      const interval=window.setInterval
      window.setInterval=(fn,ms,...args)=>ms===10000
        ? interval(()=>{ if(window.reconcile) fn(...args) },ms)
        : interval(fn,ms,...args)
      window.WebSocket=class TestSocket extends WebSocket {
        constructor(...args) {
          super(...args)
          window.testSocket=this
          this.addEventListener('message',event=>{
            if (window.suppressHints && event.data.startsWith('{')) {
              event.stopImmediatePropagation()
              window.dropped=(window.dropped??0)+1
            }
          })
        }
      }
    })
    const p=await ctx.newPage()
    frames.set(p,[])
    p.on('websocket',ws=>ws.on('framereceived',({payload})=>{
      if(String(payload).startsWith('{')) frames.get(p).push(JSON.parse(payload))
    }))
    p.setDefaultTimeout(14800)
    await p.goto(base)
    return p
  }))
  const direct='50000000-0000-4000-8000-000000000001'
  const path='conversations/'+direct+'/messages'
  const row=(p,id)=>p.locator('[data-room="'+id+'"]')
  const online=p=>p.locator('.online:visible').first().waitFor({timeout:29000})
  const open=async(p,id)=>{ await row(p,id).click(); await online(p) }
  const ws=async p=>{
    const r=await api(p,'/api/v5/workspace')
    assert.equal(r.status,200)
    return r.data
  }
  const transmit=async(p,q,id,label)=>{
    const start=now()
    const m=await send(p,tag+label)
    await visible(q,m.clientId)
    const elapsed=now()-start
    assert(elapsed<15000)
    assert(frames.get(q).some(f=>f.id===id && f.seq===m.seq))
    assert(frames.get(q).every(f=>Object.keys(f).sort().join()==='id,seq'))
    return {client:m.clientId,seq:m.seq,elapsed}
  }
  const [sidA,sidB,sidC]=await Promise.all([[a,'alice'],[b,'bob'],[c,'alice']].map(([p,u])=>login(p,u,passwords[u])))
  assert.equal(new Set([sidA,sidB,sidC]).size,3)
  await Promise.all([a,b,c].map(p=>open(p,direct)))
  const first=await transmit(a,b,direct,'one')
  const second=await transmit(b,c,direct,'two')
  await visible(a,second.client)
  action('hint',direct,second.seq,'1')
  action('hint',direct,first.seq,'1')
  await sleep(450)
  assert.equal(await c.locator('[data-client="'+second.client+'"]').count(),1)
  record('direct',{first,second,frames:frames.get(c).length})
  // Only C misses the last hint. The other device must continue receiving.
  await c.evaluate(()=>{window.suppressHints=true;window.reconcile=true})
  const miss=await transmit(a,b,direct,'missing')
  await visible(c,miss.client)
  assert((await c.evaluate(()=>window.dropped))>0)
  await c.evaluate(()=>{window.reconcile=false;window.previousSocket=window.testSocket;window.testSocket.close()})
  await c.waitForFunction(()=>window.previousSocket!==window.testSocket)
  await c.evaluate(()=>{window.suppressHints=false})
  await online(c)
  assert.equal(await c.locator('[data-client="'+miss.client+'"]').count(),1)
  record('lostHint',{oneCopy:true,otherMs:miss.elapsed})
  const command=async(p,action,fields)=>{
    const r=await api(p,'/api/v4/groups','POST',{action,operationId:randomUUID(),...fields})
    assert.equal(r.status,200)
    return r.data.result
  }
  const groupId=await command(a,'create',{name:'三端联调'})
  const join=async()=>{
    const invitationId=await command(a,'invite',{groupId,username:'bob'})
    await command(b,'accept',{groupId,invitationId})
  }
  await join()
  await Promise.all([a,b].map(p=>open(p,groupId)))
  const g1=await transmit(a,b,groupId,'G1')
  const g2=await transmit(b,a,groupId,'G2')
  record('group',{g1,g2})
  await Promise.all([a,b].map(p=>open(p,direct)))
  const gpath='/api/v4/groups/'+groupId+'/messages'
  const downC=action('down','groups')
  assert.equal((await api(a,gpath+'?generation=1')).status,503)
  assert.equal((await ws(a)).groupsUnavailable,true)
  await b.reload()
  await open(b,direct)
  const duringC=await transmit(a,b,direct,'duringC')
  assert((await api(b,path)).data.items.some(i=>i.clientId===duringC.client))
  const upC=action('up','groups')
  const startC=now()
  await row(b,groupId).waitFor()
  record('withoutGroups',{downC,duringC,upC,recovery:now()-startC})
  const downE=action('down','inbox')
  await a.getByText('会话列表暂不可用',{exact:false}).waitFor()
  const response=a.waitForResponse(r=>r.request().method()==='PUT' && r.url().includes('/messages/'))
  await a.fill('textarea',tag+'duringE')
  await a.click('.tools button')
  const saved=await response
  assert.equal(saved.status(),201)
  const m=await saved.json()
  assert((await api(b,path)).data.items.some(i=>i.clientId===m.clientId))
  const upE=action('up','inbox')
  const startE=now()
  await row(b,direct).waitFor()
  await visible(b,m.clientId)
  assert.equal(await row(b,direct).count(),1)
  assert.equal((await ws(b)).rooms.find(r=>r.id===direct).latest.messageId,m.messageId)
  record('withoutInbox',{downE,upE,recovery:now()-startE})
  await online(b)
  const downF=action('down','realtime')
  await b.locator('.thread .offline').waitFor()
  const clients=[]
  for(let i=0;i<10;i++) {
    const client=randomUUID()
    const r=await api(a,path+'/'+client,'PUT',{text:tag+'gap'+i,friendEpoch:'1'})
    assert.equal(r.status,201)
    clients.push(client)
  }
  const history=(await api(a,path)).data.items
  assert.equal(history.filter(m=>clients.includes(m.clientId)).length,10)
  assert.equal(await b.locator('[data-client="'+clients.at(-1)+'"]').count(),0)
  const upF=action('up','realtime')
  const startF=now()
  await online(b)
  for(const id of clients) {
    await visible(b,id)
    assert.equal(await b.locator('[data-client="'+id+'"]').count(),1)
  }
  assert(now()-startF<=30000)
  record('withoutRealtime',{downF,upF,delivered:clients.length,recovery:now()-startF})
  await open(b,groupId)
  await command(a,'remove',{groupId,username:'bob',generation:'1'})
  assert.equal((await api(b,gpath+'?generation=1')).status,403)
  const gap=await api(a,gpath+'/'+randomUUID(),'PUT',{text:tag+'outside',generation:'1'})
  assert.equal(gap.status,201)
  await join()
  await b.reload()
  await open(b,groupId)
  const prior=frames.get(b).length
  action('hint',groupId,gap.data.seq,'1')
  await sleep(400)
  assert(!frames.get(b).slice(prior).some(f=>f.id===groupId && f.seq===gap.data.seq))
  assert.equal((await api(b,gpath+'?generation=2')).data.items.length,0)
  assert.equal((await api(b,gpath+'/'+randomUUID(),'PUT',{text:tag+'stale',generation:'1'})).status,403)
  const oldId=control('snapshot',[g2.client])[0].id
  assert.equal((await api(b,'/api/v5/conversations/'+groupId+'/messages/'+oldId+'/recall?generation=1','PUT',{})).status,403)
  assert.equal((await api(b,'/api/v4/groups/'+groupId+'/read-position','PUT',
    {generation:'1',throughSeq:g2.seq,throughMessageId:oldId})).status,403)
  await command(a,'dissolve',{groupId})
  assert.equal((await api(b,gpath+'?generation=2')).status,403)
  record('staleMembership',{generation:2,rejected:true})
  await open(b,direct)
  await online(c)
  const beforeRevoke=frames.get(c).length
  assert.equal((await api(a,'sessions/'+sidC,'DELETE')).status,204)
  assert.equal((await api(c,path,'GET',undefined,sidC)).status,401)
  await transmit(a,b,direct,'postRevoke')
  assert.equal(frames.get(c).length,beforeRevoke)
  const downA=action('down','identity')
  assert.equal((await api(b,path,'GET',undefined,sidB)).status,503)
  await b.locator('.thread .offline').waitFor()
  const upA=action('up','identity')
  await online(b)
  assert.equal((await api(c,path,'GET',undefined,sidC)).status,401)
  record('authorization',{downA,upA,staleDenied:true})
  await c.reload()
  await login(c,'charlie',passwords.charlie)
  const application=await api(a,'friend-requests','POST',{operationId:randomUUID(),username:'charlie'})
  assert.equal(application.status,200)
  const decision='friend-requests/'+application.data.id+'/decision'
  const commandId={operationId:randomUUID(),action:'accept'}
  const initial=action('pairCut')
  try {
    const failed=await api(c,decision,'POST',commandId)
    assert(failed.status>=500)
  } finally { assert.equal(action('pairHeal'),initial) }
  const startPair=now()
  const accepted=await api(c,decision,'POST',commandId)
  assert.equal(accepted.status,200)
  assert.deepEqual((await api(c,decision,'POST',commandId)).data,accepted.data)
  const newRooms=(await ws(c)).rooms
  assert.equal(newRooms.length,1)
  const room=newRooms[0]
  const client=randomUUID()
  const firstPath='conversations/'+room.id+'/messages/'+client
  const body={text:tag+'first',friendEpoch:room.friendEpoch}
  assert.equal((await api(c,firstPath,'PUT',body)).status,201)
  assert.equal((await api(c,firstPath,'PUT',body)).status,200)
  assert.equal((await ws(a)).rooms.find(r=>r.id===room.id).unread,'1')
  assert.equal(control('snapshot',[client]).length,1)
  assert(now()-startPair<30000)
  record('pairRollback',{initial,recovery:now()-startPair})
  for(const phase of ['before','after']) {
    const client=randomUUID()
    const url=path+'/'+client
    const data={text:tag+phase,friendEpoch:'1'}
    await a.evaluate(({url,data,sidA,phase})=>{
      window.cut=fetch('/api/v2/'+url,{method:'PUT',headers:{'Content-Type':'application/json',
        'X-QY-Request':'1','X-QY-Session':sidA,'X-QY-Fault':'hold-'+phase},body:JSON.stringify(data)})
        .then(r=>r.status,()=>0)
    },{url,data,sidA,phase})
    const change=action('cutWrite','messaging',phase)
    const status=await a.evaluate(()=>window.cut)
    assert(status===0 || status>=500)
    const saved=control('snapshot',[client])
    assert.equal(saved.length,phase==='before'?0:1)
    const replay=await api(a,url,'PUT',data,sidA)
    assert.equal(replay.status,phase==='before'?201:200)
    if(saved.length) assert.equal(saved[0].id,replay.data.messageId)
    const result=control('snapshot',[client])
    assert.equal(result.length,1)
    assert.equal(result[0].events,1)
    assert.equal((await api(a,url,'PUT',{...data,text:tag+'conflict'},sidA)).status,409)
    record('cut-'+phase,{change,status,rows:result})
  }
  const leaks=control('observe',[first.client],[tag,...(await a.context().cookies()).map(k=>k.value)]).leaks
  assert.equal(leaks,0)
  record('safety',{leaks})
  await Promise.all(contexts.map(ctx=>ctx.close()))
}
