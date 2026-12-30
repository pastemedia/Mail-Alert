const { onRequest } = require('firebase-functions/v2/https')
const { onMessagePublished } = require('firebase-functions/v2/pubsub')
const { defineString } = require('firebase-functions/params')
const { initializeApp } = require('firebase-admin/app')
const { getMessaging } = require('firebase-admin/messaging')
const { getFirestore } = require('firebase-admin/firestore')
const { OAuth2Client } = require('google-auth-library')
const { key, registration, signal } = require('./routing')
const { matches, eligible } = require('./payment')

initializeApp()

const devices = getFirestore().collection('mailalertDevices')
const audience = defineString('WEB_CLIENT')
const auth = new OAuth2Client()

function applySecurityHeaders(res) {
  if (typeof res.set === 'function') {
    res.set('Cache-Control', 'no-store')
    res.set('X-Content-Type-Options', 'nosniff')
  }
}

async function verifyBearerClaims(req) {
  const bearer = /^Bearer (\S+)$/.exec(req.get('authorization') || '')
  const expectedAudience = audience.value()
  if (!bearer || !expectedAudience) {
    return null
  }
  try {
    const ticket = await auth.verifyIdToken({
      idToken: bearer[1],
      audience: expectedAudience
    })
    return ticket.getPayload() || null
  } catch {
    return null
  }
}

function isAlreadyExistsError(err) {
  return (
    err?.code === 6 ||
    err?.code === 'already-exists' ||
    err?.code === 'ALREADY_EXISTS'
  )
}

exports.register = onRequest(
  { region: 'asia-south1', maxInstances: 3 },
  async (req, res) => {
    applySecurityHeaders(res)
    if (req.method !== 'POST') return res.sendStatus(405)
    if (!req.body || typeof req.body !== 'object' || Array.isArray(req.body)) {
      return res.sendStatus(400)
    }
    if (Object.keys(req.body).length > 8) {
      return res.sendStatus(400)
    }

    const claims = await verifyBearerClaims(req)
    if (!claims) return res.sendStatus(401)

    let route
    try {
      route = registration(claims, req.body.token, Date.now())
    } catch (err) {
      return res.sendStatus(err?.code === 'INVALID_TOKEN' ? 400 : 401)
    }

    try {
      const doc = devices.doc(route.id)
      if (req.body.remove === true) {
        const prior = await doc.get()
        if (prior.data()?.token === route.data.token) {
          await doc.delete({ lastUpdateTime: prior.updateTime })
        }
        return res.sendStatus(204)
      }
      await doc.set(route.data)
      return res.sendStatus(204)
    } catch {
      return res.sendStatus(503)
    }
  }
)

exports.notify = onMessagePublished(
  { topic: 'mailalert', region: 'asia-south1', retry: true },
  async (event) => {
    const eventTime = Date.parse(event?.time)
    if (!Number.isFinite(eventTime) || Date.now() - eventTime > 120000) return

    let id
    try {
      id = key(event?.data?.message?.json?.emailAddress)
    } catch {
      return
    }

    const doc = devices.doc(id)
    const snap = await doc.get()
    const message = signal(snap.data(), Date.now())
    if (!message) return

    try {
      await getMessaging().send(message)
    } catch (err) {
      if (err?.code === 'messaging/registration-token-not-registered') {
        await doc.delete({ lastUpdateTime: snap.updateTime })
      } else {
        throw new Error('Temporary delivery failure')
      }
    }
  }
)

// Optional single-merchant deployment. No payment creation, capture or refund operations.
exports.verifyPayment = onRequest(
  {
    region: 'asia-south1',
    maxInstances: 2,
    secrets: ['MERCHANT_EMAIL', 'RAZORPAY_ID', 'RAZORPAY_SECRET']
  },
  async (req, res) => {
    applySecurityHeaders(res)
    if (req.method !== 'POST') return res.sendStatus(405)
    if (!eligible(req.body)) return res.sendStatus(400)

    const claims = await verifyBearerClaims(req)
    if (!claims) return res.sendStatus(401)

    const merchantEmail = process.env.MERCHANT_EMAIL
    if (
      claims.email_verified !== true ||
      !claims.email ||
      !merchantEmail ||
      claims.email.toLowerCase() !== merchantEmail.toLowerCase()
    ) {
      return res.sendStatus(403)
    }

    const razorpayId = process.env.RAZORPAY_ID
    const razorpaySecret = process.env.RAZORPAY_SECRET
    if (!razorpayId?.startsWith('rzp_live_') || !razorpaySecret) {
      return res.sendStatus(503)
    }

    let payment
    try {
      const token = Buffer.from(`${razorpayId}:${razorpaySecret}`).toString('base64')
      const response = await fetch(
        `https://api.razorpay.com/v1/payments/${encodeURIComponent(req.body.id)}`,
        {
          headers: { Authorization: `Basic ${token}` },
          redirect: 'error',
          signal: AbortSignal.timeout(6500)
        }
      )
      if (!response.ok) {
        if (response.status === 401 || response.status === 403) return res.sendStatus(503)
        if (response.status >= 500 || response.status === 429) return res.sendStatus(502)
        return res.sendStatus(409)
      }
      payment = await response.json()
    } catch (err) {
      const isTimeout = err?.name === 'TimeoutError' || err?.name === 'AbortError'
      return res.sendStatus(isTimeout ? 504 : 502)
    }

    if (!matches(req.body, payment, Date.now())) {
      return res.sendStatus(409)
    }

    try {
      const claim = getFirestore().collection('mailalertCaptures').doc(req.body.id)
      await claim.create({ expires: new Date(Date.now() + 86400000) })
      return res.sendStatus(204)
    } catch (err) {
      return res.sendStatus(isAlreadyExistsError(err) ? 409 : 503)
    }
  }
)
