import * as oauth from 'oauth4webapi'
import { rejectUrlSuppliedCredentials } from './authContext.js'

const TRANSACTION = 'sasms.employee.oidc.transaction'
const MAX_TRANSACTION_AGE = 5 * 60_000
const CALLBACK_PATH = '/auth/employee/callback'

function validateEndpoint(value, origin, allowLoopback) {
  const url = new URL(value)
  if (url.username || url.password || url.hash || url.search || (origin && url.origin !== origin)) {
    throw new Error('OIDC endpoint not allowed')
  }
  if (url.protocol !== 'https:' && !(allowLoopback && url.protocol === 'http:' &&
      ['127.0.0.1', 'localhost', '[::1]'].includes(url.hostname))) {
    throw new Error('OIDC requires HTTPS')
  }
  return url
}

export function createEmployeeOidc(configuration, browser = window, protocol = oauth) {
  const isCustomer = configuration.domain === 'customer'
  const transaction = isCustomer ? 'sasms.customer.oidc.transaction' : TRANSACTION
  const allowLoopback = ['storefront-lab','returns-lab'].includes(configuration.mode) ||
    (!isCustomer && configuration.mode === 'employee-oidc-lab')
  const issuer = validateEndpoint(configuration.issuer, null, allowLoopback)
  const redirect = validateEndpoint(configuration.redirectUri, browser.location.origin, allowLoopback)
  const logout = validateEndpoint(configuration.logoutUri, browser.location.origin, allowLoopback)
  if (!configuration.clientId || redirect.pathname !== (isCustomer ? '/shop/auth/callback' : CALLBACK_PATH) ||
      logout.pathname !== (isCustomer ? '/shop' : '/')) {
    throw new Error('OIDC client configuration is incomplete')
  }
  const client = { client_id: configuration.clientId, id_token_signed_response_alg: 'RS256' }
  const options = allowLoopback ? { [protocol.allowInsecureRequests]: true } : {}
  let metadata
  const requestOptions = (signal) => ({
    ...options, signal: signal
      ? AbortSignal.any([signal, AbortSignal.timeout(15_000)])
      : AbortSignal.timeout(15_000),
  })

  async function discover(signal) {
    if (metadata) return metadata
    const response = await protocol.discoveryRequest(issuer, requestOptions(signal))
    const result = await protocol.processDiscoveryResponse(issuer, response)
    for (const field of ['authorization_endpoint', 'token_endpoint', 'jwks_uri', 'end_session_endpoint']) {
      if (result[field] || field !== 'end_session_endpoint') {
        validateEndpoint(result[field], issuer.origin, allowLoopback)
      }
    }
    metadata = result
    return metadata
  }

  function forgetTransaction() {
    browser.sessionStorage.removeItem(transaction)
  }

  async function begin(signal) {
    const as = await discover(signal)
    const state = protocol.generateRandomState()
    const nonce = protocol.generateRandomNonce()
    const verifier = protocol.generateRandomCodeVerifier()
    const challenge = await protocol.calculatePKCECodeChallenge(verifier)
    signal?.throwIfAborted()
    const url = new URL(as.authorization_endpoint)
    url.search = new URLSearchParams({
      client_id: client.client_id, redirect_uri: redirect.href, response_type: 'code',
      scope: 'openid', code_challenge_method: 'S256', code_challenge: challenge,
      state, nonce, prompt: 'login',
    })
    browser.sessionStorage.setItem(transaction, JSON.stringify({
      state, nonce, verifier, expires: Date.now() + MAX_TRANSACTION_AGE,
      issuer: issuer.href, clientId: client.client_id, redirectUri: redirect.href,
    }))
    browser.location.assign(url.href)
  }

  function takeCallback() {
    const url = new URL(browser.location.href)
    const hasCredential = rejectUrlSuppliedCredentials(url.search).rejected ||
          rejectUrlSuppliedCredentials(url.hash.slice(1)).rejected
    if (url.pathname !== redirect.pathname && !hasCredential) return null
    browser.history.replaceState(null, '', logout.pathname)
    const serialized = browser.sessionStorage.getItem(transaction)
    forgetTransaction()
    let tx
    try { tx = JSON.parse(serialized) } catch { /* invalid transaction fails below */ }
    if (hasCredential || url.origin !== redirect.origin || url.pathname !== redirect.pathname || url.hash ||
        !tx || !Number.isFinite(tx.expires) || tx.expires <= Date.now() || tx.issuer !== issuer.href ||
        tx.clientId !== client.client_id || tx.redirectUri !== redirect.href ||
        !['state', 'nonce', 'verifier'].every((key) => typeof tx[key] === 'string' && tx[key].length >= 32) ||
        url.searchParams.getAll('state').length !== 1 ||
        url.searchParams.getAll('code').length > 1 || url.searchParams.getAll('iss').length > 1) {
      throw new Error('OIDC callback not allowed')
    }
    return { url, tx }
  }

  function sessionTokens(tokens, subject) {
    if (!subject || !Number.isFinite(tokens.expires_in) || tokens.expires_in <= 0 ||
        tokens.token_type.toLowerCase() !== 'bearer') throw new Error('Invalid OIDC session')
    return {
      accessToken: tokens.access_token,
      expiresAt: Date.now() + tokens.expires_in * 1000,
      refreshToken: configuration.refresh ? tokens.refresh_token : undefined,
      subject,
    }
  }

  async function complete(callback, signal) {
    const { url, tx } = callback
    const as = await discover(signal)
    const parameters = protocol.validateAuthResponse(as, client, url, tx.state)
    const response = await protocol.authorizationCodeGrantRequest(
      as, client, protocol.None(), parameters, redirect.href, tx.verifier, requestOptions(signal),
    )
    const tokens = await protocol.processAuthorizationCodeResponse(as, client, response, { expectedNonce: tx.nonce })
    await protocol.validateApplicationLevelSignature(as, response, requestOptions(signal))
    return sessionTokens(tokens, protocol.getValidatedIdTokenClaims(tokens)?.sub)
  }

  async function refresh(previous, signal) {
    const as = await discover(signal)
    const response = await protocol.refreshTokenGrantRequest(
      as, client, protocol.None(), previous.refreshToken, requestOptions(signal),
    )
    const tokens = await protocol.processRefreshTokenResponse(as, client, response)
    if (tokens.id_token) {
      await protocol.validateApplicationLevelSignature(as, response, requestOptions(signal))
      if (protocol.getValidatedIdTokenClaims(tokens)?.sub !== previous.subject) {
        throw new Error('OIDC subject changed during refresh')
      }
    }
    return sessionTokens(tokens, previous.subject)
  }

  function end() {
    forgetTransaction()
    if (!metadata?.end_session_endpoint) return
    const url = new URL(metadata.end_session_endpoint)
    // RP-initiated logout without ID-token hint. Some providers ask for confirmation.
    url.search = new URLSearchParams({ client_id: client.client_id, post_logout_redirect_uri: logout.href })
    browser.location.assign(url.href)
  }

  return { begin, takeCallback, complete, refresh, end }
}
