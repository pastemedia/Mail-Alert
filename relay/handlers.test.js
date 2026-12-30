const test=require('node:test')
const assert=require('node:assert/strict')
const {key}=require('./routing')
const sent=[]
const registry=new Map()
let invalid=false
// Load the entry points against memory-only dependencies. No credentials or network.
function stub(name, exports){
  const path=require.resolve(name)
  require.cache[path]={id:path,filename:path,loaded:true,exports}
}
stub('firebase-functions/v2/https',{onRequest:(_,fn)=>fn})
stub('firebase-functions/v2/pubsub',{onMessagePublished:(_,fn)=>fn})
stub('firebase-functions/params',{defineString:()=>({value:()=> 'test-audience'})})
stub('firebase-admin/app',{initializeApp:()=>{}})
stub('firebase-admin/firestore',{getFirestore:()=>({collection:()=>({doc:id=>({
  get:async()=>({data:()=>registry.get(id),updateTime:1}),
  create:async data=>{if(registry.has(id)) throw Error(); registry.set(id,data)},
  set:async data=>registry.set(id,{...data,expires:{toMillis:()=>data.expires.getTime()}}),
  delete:async()=>registry.delete(id)
})})})})
stub('firebase-admin/messaging',{getMessaging:()=>({send:async msg=>{
  if(invalid) throw {code:'messaging/registration-token-not-registered'}
  sent.push(msg)
}})})
stub('google-auth-library',{OAuth2Client:class {
  async verifyIdToken({idToken,audience}){
    if(idToken!=='sample'||audience!=='test-audience') throw Error()
    return {getPayload:()=>({email:'owner@example.org',email_verified:true})}
  }
}})
const {register,notify}=require('./index')
const registerWith=async (value,remove=false)=>{let status; await register({method:'POST',get:()=>value,body:{remove,token:'x'.repeat(120),email:'wrong@example.org'}},{sendStatus:i=>{status=i}}); return status}
const event=(emailAddress,age=0)=>({time:new Date(Date.now()-age).toISOString(),data:{message:{json:{emailAddress}}}})
test('registration rejects invalid identity and ignores user supplied email',async()=>{
  assert.equal(await registerWith('Bearer wrong'),401)
  assert.equal(registry.size,0)
  assert.equal(await registerWith('Bearer sample'),204)
  assert.deepEqual([...registry.keys()],[key('owner@example.org')])
})
test('authenticated removal unregisters this phone',async()=>{
  await registerWith('Bearer sample')
  assert.equal(await registerWith('Bearer sample',true),204)
  assert.equal(registry.size,0)
})
test('routes only fresh matching events and removes dead tokens',async()=>{
  await registerWith('Bearer sample')
  await notify(event('wrong@example.org'))
  await notify(event('owner@example.org',130000))
  assert.equal(sent.length,0)
  await notify(event('owner@example.org'))
  assert.equal(sent.length,1)
  assert.deepEqual(sent[0].data,{event:'mail'})
  invalid=true
  await notify(event('owner@example.org'))
  assert.equal(registry.size,0)
})
test('merchant endpoint requires owner and only confirms once', async()=>{
  const {verifyPayment}=require('./index')
  const body={amount:20000,ref:'000001112222',id:'pay_12345678901234'}
  const call=async()=>{
    let status
    await verifyPayment({method:'POST',body,get:()=> 'Bearer sample'},{set:()=>{},sendStatus:s=>{status=s}})
    return status
  }
  let fetched=0
  const fetchBefore=global.fetch
  global.fetch=async()=>{ fetched++;return {ok:true,json:async()=>({
    id:body.id,entity:'payment',currency:'INR',method:'upi',created_at:Math.floor(Date.now()/1000),
    amount:body.amount,captured:true,status:'captured',amount_refunded:0,acquirer_data:{rrn:body.ref}
  })}}
  try{
    process.env.MERCHANT_EMAIL='someone@example.org'
    assert.equal(await call(),403)
    assert.equal(fetched,0)
    process.env.MERCHANT_EMAIL='owner@example.org'
    process.env.RAZORPAY_ID='rzp_live_mock'
    process.env.RAZORPAY_SECRET='mock'
    assert.equal(await call(),204)
    assert.notEqual(await call(),204)
  }finally{global.fetch=fetchBefore}
})
