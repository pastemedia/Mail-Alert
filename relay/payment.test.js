const test=require('node:test')
const assert=require('node:assert/strict')
const {eligible,matches}=require('./payment')
const query={id:'pay_00112233445566',ref:'123456789012',amount:10000}
const good={entity:'payment',method:'upi',currency:'INR',status:'captured',captured:true,amount_refunded:0,
  created_at:100,acquirer_data:{rrn:query.ref},amount:query.amount,id:query.id}
test('matching recent INR UPI capture',()=>assert.ok(matches(query,good,170000)))
test('rejects invalid input and nonmatching, stale or refunded payments',()=>{
  assert.ok(!eligible({...query,id:'wrong'}))
  assert.ok(!matches(query,good,220001))
  for(const change of [{amount:300},{currency:'USD'},{id:'wrong'},{status:'authorized'},{captured:false},
    {amount_refunded:1},{acquirer_data:{}},{created_at:201},{method:'card'}])
    assert.ok(!matches(query,{...good,...change},200000))
})
