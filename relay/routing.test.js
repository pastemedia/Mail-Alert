const {test}=require('node:test')
const assert=require('node:assert/strict')
const {key,registration,signal}=require('./routing')
const token='a'.repeat(120)
test('verified email owns route',()=>{
  const r=registration({email_verified:true,email:'A@example.org'},token,0)
  assert.equal(r.id,key('a@example.org'))
  assert.notEqual(r.id,key('b@example.org'))
  assert.ok(!JSON.stringify(r).includes('@'))
})
test('invalid claims or tokens are denied',()=>{
  assert.throws(()=>registration({email_verified:false,email:'x@y'},token,0))
  assert.throws(()=>registration({email_verified:true,email:'x@y'},'',0))
})
test('only a wake-up is sent before expiry',()=>{
  const r={token,expires:{toMillis:()=>100}}
  assert.deepEqual(signal(r,1).data,{event:'mail'})
  assert.equal(signal(r,100),null)
  assert.equal(signal(null,10),null)
})
