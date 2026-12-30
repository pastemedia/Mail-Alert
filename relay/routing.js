const {createHash}=require('node:crypto')
function key(email) {
  if(typeof email!=='string'||!/^\S+@\S+$/.test(email)) throw Error('Invalid email')
  return createHash('sha256').update(email.trim().toLowerCase()).digest('hex')
}
function registration(claims,token,now) {
  if(claims?.email_verified!==true || typeof token!=='string'|| !/^[\w:-]{32,4096}$/.test(token))
    throw Error('Invalid registration')
  return {id:key(claims.email), data:{token,expires:new Date(now+8*86400000)}}
}
function signal(record,now) {
  if(!record || record.expires.toMillis()<=now) return null
  return {token:record.token,data:{event:'mail'},android:{priority:'high',ttl:120000,collapseKey:'mail'}}
}
module.exports={key,registration,signal}

