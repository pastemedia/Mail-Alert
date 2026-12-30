const test = require('node:test')
const assert = require('node:assert/strict')
const Module = require('node:module')
const { key } = require('./routing')

const sent = []
const collections = new Map()
let invalidToken = false

function collectionMap(name) {
  if (!collections.has(name)) collections.set(name, new Map())
  return collections.get(name)
}

// Stub Firebase and Google Auth dependencies in memory without requiring credentials or network.
const stubs = {
  'firebase-functions/v2/https': { onRequest: (_, fn) => fn },
  'firebase-functions/v2/pubsub': { onMessagePublished: (_, fn) => fn },
  'firebase-functions/params': { defineString: () => ({ value: () => 'test-audience' }) },
  'firebase-admin/app': { initializeApp: () => {} },
  'firebase-admin/firestore': {
    getFirestore: () => ({
      collection: (name) => ({
        doc: (id) => ({
          get: async () => ({ data: () => collectionMap(name).get(id), updateTime: 1 }),
          create: async (data) => {
            const store = collectionMap(name)
            if (store.has(id)) {
              const err = new Error('Already exists')
              err.code = 6
              throw err
            }
            store.set(id, data)
          },
          set: async (data) => {
            collectionMap(name).set(id, {
              ...data,
              expires: { toMillis: () => data.expires.getTime() }
            })
          },
          delete: async () => collectionMap(name).delete(id)
        })
      })
    })
  },
  'firebase-admin/messaging': {
    getMessaging: () => ({
      send: async (msg) => {
        if (invalidToken) throw { code: 'messaging/registration-token-not-registered' }
        sent.push(msg)
      }
    })
  },
  'google-auth-library': {
    OAuth2Client: class {
      async verifyIdToken({ idToken, audience }) {
        if (idToken === 'unverified' && audience === 'test-audience') {
          return { getPayload: () => ({ email: 'owner@example.org', email_verified: false }) }
        }
        if (idToken !== 'sample' || audience !== 'test-audience') {
          throw new Error('Unauthorized')
        }
        return { getPayload: () => ({ email: 'owner@example.org', email_verified: true }) }
      }
    }
  }
}

const originalLoad = Module._load
Module._load = function (request, parent, isMain) {
  if (Object.prototype.hasOwnProperty.call(stubs, request)) {
    return stubs[request]
  }
  return originalLoad.call(this, request, parent, isMain)
}

const { register, notify, verifyPayment } = require('./index')
Module._load = originalLoad

function resetState() {
  sent.length = 0
  collections.clear()
  invalidToken = false
}

async function callRegister({ method = 'POST', auth = 'Bearer sample', body } = {}) {
  let status
  const headers = {}
  await register(
    { method, get: () => auth, body },
    {
      set: (k, v) => { headers[k] = v },
      sendStatus: (code) => { status = code }
    }
  )
  return { status, headers }
}

const event = (emailAddress, age = 0) => ({
  time: new Date(Date.now() - age).toISOString(),
  data: { message: { json: { emailAddress } } }
})

test('registration validates method, body, identity, security headers, and ignores user supplied email', async () => {
  resetState()
  assert.equal((await callRegister({ method: 'GET', body: {} })).status, 405)
  assert.equal((await callRegister({ body: null })).status, 400)
  assert.equal((await callRegister({ body: ['bad'] })).status, 400)
  assert.equal((await callRegister({ auth: 'Bearer wrong', body: { token: 'x'.repeat(120) } })).status, 401)
  assert.equal((await callRegister({ auth: 'Bearer unverified', body: { token: 'x'.repeat(120) } })).status, 401)
  assert.equal((await callRegister({ body: { token: 'short' } })).status, 400)
  assert.equal(
    (await callRegister({ body: { token: 'x'.repeat(120), a: 1, b: 2, c: 3, d: 4, e: 5, f: 6, g: 7, h: 8 } })).status,
    400
  )
  assert.equal(collectionMap('mailalertDevices').size, 0)

  const ok = await callRegister({
    body: { remove: false, token: 'x'.repeat(120), email: 'wrong@example.org' }
  })
  assert.equal(ok.status, 204)
  assert.equal(ok.headers['Cache-Control'], 'no-store')
  assert.equal(ok.headers['X-Content-Type-Options'], 'nosniff')
  assert.deepEqual([...collectionMap('mailalertDevices').keys()], [key('owner@example.org')])
})

test('authenticated removal only deletes matching device token', async () => {
  resetState()
  const token = 'x'.repeat(120)
  const otherToken = 'y'.repeat(120)
  await callRegister({ body: { token } })
  assert.equal((await callRegister({ body: { token: otherToken, remove: true } })).status, 204)
  assert.equal(collectionMap('mailalertDevices').size, 1)
  assert.equal((await callRegister({ body: { token, remove: true } })).status, 204)
  assert.equal(collectionMap('mailalertDevices').size, 0)
})

test('routes only fresh matching events, ignores malformed events, and removes dead tokens', async () => {
  resetState()
  await callRegister({ body: { token: 'x'.repeat(120) } })
  await notify({})
  await notify({ time: 'not-a-date', data: { message: { json: { emailAddress: 'owner@example.org' } } } })
  await notify(event('wrong@example.org'))
  await notify(event('owner@example.org', 130000))
  assert.equal(sent.length, 0)

  await notify(event('owner@example.org'))
  assert.equal(sent.length, 1)
  assert.deepEqual(sent[0].data, { event: 'mail' })

  invalidToken = true
  await notify(event('owner@example.org'))
  assert.equal(collectionMap('mailalertDevices').size, 0)
})

test('merchant endpoint enforces headers, method, auth, owner, upstream errors, and single capture', async () => {
  resetState()
  const body = { amount: 20000, ref: '000001112222', id: 'pay_12345678901234' }
  const call = async ({ method = 'POST', auth = 'Bearer sample', payload = body } = {}) => {
    let status
    const headers = {}
    await verifyPayment(
      { method, body: payload, get: () => auth },
      {
        set: (k, v) => { headers[k] = v },
        sendStatus: (code) => { status = code }
      }
    )
    return { status, headers }
  }

  let fetched = 0
  const fetchBefore = global.fetch
  global.fetch = async () => {
    fetched++
    return {
      ok: true,
      json: async () => ({
        id: body.id,
        entity: 'payment',
        currency: 'INR',
        method: 'upi',
        created_at: Math.floor(Date.now() / 1000),
        amount: body.amount,
        captured: true,
        status: 'captured',
        amount_refunded: 0,
        acquirer_data: { rrn: body.ref }
      })
    }
  }

  try {
    const getRes = await call({ method: 'GET' })
    assert.equal(getRes.status, 405)
    assert.equal(getRes.headers['Cache-Control'], 'no-store')
    assert.equal(getRes.headers['X-Content-Type-Options'], 'nosniff')
    assert.equal((await call({ payload: { id: 'bad' } })).status, 400)
    assert.equal((await call({ auth: 'Bearer wrong' })).status, 401)
    assert.equal((await call({ auth: 'Bearer unverified' })).status, 403)

    process.env.MERCHANT_EMAIL = 'someone@example.org'
    assert.equal((await call()).status, 403)
    assert.equal(fetched, 0)

    process.env.MERCHANT_EMAIL = 'owner@example.org'
    delete process.env.RAZORPAY_ID
    delete process.env.RAZORPAY_SECRET
    assert.equal((await call()).status, 503)

    process.env.RAZORPAY_ID = 'rzp_live_mock'
    process.env.RAZORPAY_SECRET = 'mock'
    assert.equal((await call()).status, 204)
    assert.equal((await call()).status, 409)

    global.fetch = async () => ({ ok: false, status: 401 })
    assert.equal((await call({ payload: { ...body, id: 'pay_77777777777777' } })).status, 503)

    global.fetch = async () => ({ ok: false, status: 502 })
    assert.equal((await call({ payload: { ...body, id: 'pay_66666666666666' } })).status, 502)

    global.fetch = async () => ({ ok: false, status: 404 })
    assert.equal((await call({ payload: { ...body, id: 'pay_55555555555555' } })).status, 409)

    global.fetch = async () => {
      const err = new Error('Timed out')
      err.name = 'TimeoutError'
      throw err
    }
    assert.equal((await call({ payload: { ...body, id: 'pay_99999999999999' } })).status, 504)

    global.fetch = async () => {
      throw new Error('ECONNRESET')
    }
    assert.equal((await call({ payload: { ...body, id: 'pay_88888888888888' } })).status, 502)
  } finally {
    global.fetch = fetchBefore
  }
})
