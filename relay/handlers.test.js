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
  await register(
    { method, get: () => auth, body },
    { sendStatus: (code) => { status = code } }
  )
  return status
}

const event = (emailAddress, age = 0) => ({
  time: new Date(Date.now() - age).toISOString(),
  data: { message: { json: { emailAddress } } }
})

test('registration validates method, body, identity, and ignores user supplied email', async () => {
  resetState()
  assert.equal(await callRegister({ method: 'GET', body: {} }), 405)
  assert.equal(await callRegister({ body: null }), 400)
  assert.equal(await callRegister({ body: ['bad'] }), 400)
  assert.equal(await callRegister({ auth: 'Bearer wrong', body: { token: 'x'.repeat(120) } }), 401)
  assert.equal(await callRegister({ body: { token: 'short' } }), 400)
  assert.equal(collectionMap('mailalertDevices').size, 0)

  assert.equal(
    await callRegister({
      body: { remove: false, token: 'x'.repeat(120), email: 'wrong@example.org' }
    }),
    204
  )
  assert.deepEqual([...collectionMap('mailalertDevices').keys()], [key('owner@example.org')])
})

test('authenticated removal unregisters this phone', async () => {
  resetState()
  const token = 'x'.repeat(120)
  await callRegister({ body: { token } })
  assert.equal(await callRegister({ body: { token, remove: true } }), 204)
  assert.equal(collectionMap('mailalertDevices').size, 0)
})

test('routes only fresh matching events and removes dead tokens', async () => {
  resetState()
  await callRegister({ body: { token: 'x'.repeat(120) } })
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

test('merchant endpoint enforces method, auth, owner, upstream errors, and single capture', async () => {
  resetState()
  const body = { amount: 20000, ref: '000001112222', id: 'pay_12345678901234' }
  const call = async ({ method = 'POST', auth = 'Bearer sample', payload = body } = {}) => {
    let status
    await verifyPayment(
      { method, body: payload, get: () => auth },
      { set: () => {}, sendStatus: (code) => { status = code } }
    )
    return status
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
    assert.equal(await call({ method: 'GET' }), 405)
    assert.equal(await call({ payload: { id: 'bad' } }), 400)
    assert.equal(await call({ auth: 'Bearer wrong' }), 401)

    process.env.MERCHANT_EMAIL = 'someone@example.org'
    assert.equal(await call(), 403)
    assert.equal(fetched, 0)

    process.env.MERCHANT_EMAIL = 'owner@example.org'
    delete process.env.RAZORPAY_ID
    delete process.env.RAZORPAY_SECRET
    assert.equal(await call(), 503)

    process.env.RAZORPAY_ID = 'rzp_live_mock'
    process.env.RAZORPAY_SECRET = 'mock'
    assert.equal(await call(), 204)
    assert.equal(await call(), 409)

    // Upstream timeout -> 504
    global.fetch = async () => {
      const err = new Error('Timed out')
      err.name = 'TimeoutError'
      throw err
    }
    assert.equal(await call({ payload: { ...body, id: 'pay_99999999999999' } }), 504)

    // Upstream network error -> 502
    global.fetch = async () => {
      throw new Error('ECONNRESET')
    }
    assert.equal(await call({ payload: { ...body, id: 'pay_88888888888888' } }), 502)
  } finally {
    global.fetch = fetchBefore
  }
})
