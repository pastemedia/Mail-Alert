const {onRequest}=require('firebase-functions/v2/https')
const {onMessagePublished}=require('firebase-functions/v2/pubsub')
const {defineString}=require('firebase-functions/params')
const {initializeApp}=require('firebase-admin/app')
const {getMessaging}=require('firebase-admin/messaging')
const {getFirestore}=require('firebase-admin/firestore')
const {OAuth2Client}=require('google-auth-library')
const {key,registration,signal}=require('./routing')
initializeApp()
const devices=getFirestore().collection('mailalertDevices')
const audience=defineString('WEB_CLIENT')
const auth=new OAuth2Client()

exports.register=onRequest({region:'asia-south1',maxInstances:3},async(req,res)=>{
  if(req.method!=='POST') return res.sendStatus(405)
  let route
  try {
    const bearer=/^Bearer (\S+)$/.exec(req.get('authorization')||'')
    if(!bearer || !audience.value()) throw Error('Denied')
    const ticket=await auth.verifyIdToken({idToken:bearer[1],audience:audience.value()})
    route=registration(ticket.getPayload(),req.body.token,Date.now())
  } catch { return res.sendStatus(401) }
  const doc=devices.doc(route.id)
  if(req.body.remove===true){
    const prior=await doc.get()
    if(prior.data()?.token===route.data.token) await doc.delete({lastUpdateTime:prior.updateTime})
    return res.sendStatus(204)
  }
  await doc.set(route.data)
  res.sendStatus(204)
})
exports.notify=onMessagePublished({topic:'mailalert',region:'asia-south1',retry:true},async event=>{
  if(Date.now()-Date.parse(event.time)>120000) return
  let id
  try { id=key(event.data.message.json.emailAddress) } catch { return }
  const doc=devices.doc(id)
  const snap=await doc.get()
  const message=signal(snap.data(),Date.now())
  if(!message) return
  try { await getMessaging().send(message) }
  catch(e) {
    if(e.code==='messaging/registration-token-not-registered')
      await doc.delete({lastUpdateTime:snap.updateTime})
    else throw Error('Temporary delivery failure')
  }
})


// Optional single-merchant deployment. No payment creation, capture or refund operations.
const {matches,eligible}=require('./payment')
exports.verifyPayment=onRequest({region:'asia-south1',maxInstances:2,
    secrets:['MERCHANT_EMAIL','RAZORPAY_ID','RAZORPAY_SECRET']},async(req,res)=>{
  res.set('Cache-Control','no-store')
  if(req.method!=='POST'||!eligible(req.body)) return res.sendStatus(400)
  try{
    const bearer=/^Bearer (\S+)$/.exec(req.get('authorization')||'')
    if(!bearer || !audience.value()) return res.sendStatus(401)
    const ticket=await auth.verifyIdToken({idToken:bearer[1],audience:audience.value()})
    const claims=ticket.getPayload()
    if(!claims.email_verified || !claims.email || claims.email.toLowerCase()!==process.env.MERCHANT_EMAIL?.toLowerCase())
      return res.sendStatus(403)
    if(!process.env.RAZORPAY_ID?.startsWith('rzp_live_') || !process.env.RAZORPAY_SECRET) return res.sendStatus(503)
    const token=Buffer.from(process.env.RAZORPAY_ID+':'+process.env.RAZORPAY_SECRET).toString('base64')
    const response=await fetch('https://api.razorpay.com/v1/payments/'+req.body.id,
      {headers:{Authorization:'Basic '+token},redirect:'error',signal:AbortSignal.timeout(6500)})
    if(!response.ok || !matches(req.body,await response.json(),Date.now())) return res.sendStatus(409)
    const claim=getFirestore().collection('mailalertCaptures').doc(req.body.id)
    await claim.create({expires:new Date(Date.now()+86400000)})
    return res.sendStatus(204)
  } catch { return res.sendStatus(403) }
})
