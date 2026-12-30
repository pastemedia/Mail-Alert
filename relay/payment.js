function eligible(input) {
  return (
    typeof input?.id === 'string' &&
    /^pay_[A-Za-z0-9]{10,30}$/.test(input.id) &&
    typeof input.ref === 'string' &&
    /^[0-9]{12}$/.test(input.ref) &&
    Number.isSafeInteger(input.amount) &&
    input.amount > 0
  )
}

function matches(input, payment, now) {
  const age = now - payment?.created_at * 1000
  return (
    eligible(input) &&
    payment?.id === input.id &&
    payment.entity === 'payment' &&
    payment.method === 'upi' &&
    payment.currency === 'INR' &&
    payment.amount === input.amount &&
    payment.acquirer_data?.rrn === input.ref &&
    payment.captured === true &&
    payment.status === 'captured' &&
    payment.amount_refunded === 0 &&
    age >= 0 &&
    age <= 120000
  )
}

module.exports = { eligible, matches }
