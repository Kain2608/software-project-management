import test from 'node:test'
import assert from 'node:assert/strict'
import { createEmployeeOidc } from './employeeOidc.js'
import { createEmployeeRequestScope } from './employeeRequestScope.js'
import axios from 'axios'

const issuer = 'https://employees.example.test/realms/employee'
const base = 'https://sasms.example.test'
const config = {
  mode: 'production', issuer, clientId: 'employee-test',
  redirectUri: base + '/auth/employee/callback', logoutUri: base + '/',
}

function browser() {
  const storage = new Map()
  return {
    storage,
    location: { origin: base, href: base + '/', assign(url) { this.href = url } },
    history: { replaceState(_state, _title, path) { this.current = path } },
    sessionStorage: {
      setItem(key, value) { storage.set(key, value) },
      getItem(key) { return storage.get(key) ?? null },
      removeItem(key) { storage.delete(key) },
    },
  }
}

function protocol() {
  const state = 's'.repeat(40)
  const nonce = 'n'.repeat(40)
  const verifier = 'v'.repeat(40)
  const examined = []
  return {
    state, nonce, verifier, examined, subject: 'subject-1',
    async discoveryRequest() { return {} },
    async processDiscoveryResponse() {
      return {
        authorization_endpoint: issuer + '/auth', token_endpoint: issuer + '/token',
        jwks_uri: issuer + '/keys', end_session_endpoint: issuer + '/logout',
      }
    },
    generateRandomState: () => state,
    generateRandomNonce: () => nonce,
    generateRandomCodeVerifier: () => verifier,
    async calculatePKCECodeChallenge(value) { assert.equal(value, verifier); return 's256-challenge' },
    validateAuthResponse(_as, _client, url, expected) {
      if (url.searchParams.get('state') !== expected || url.searchParams.has('error')) throw new Error('Rejected')
      return url.searchParams
    },
    None() { return 'public' },
    async authorizationCodeGrantRequest(_as, _client, auth, params, redirect, codeVerifier) {
      assert.equal(auth, 'public')
      assert.equal(params.get('code'), 'single-use-code')
      assert.equal(redirect, config.redirectUri)
      assert.equal(codeVerifier, verifier)
      examined.push('exchange')
      return {}
    },
    async processAuthorizationCodeResponse(_as, _client, _response, checks) {
      assert.equal(checks.expectedNonce, nonce)
      return { token_type: 'bearer', access_token: 'test-access', expires_in: 60, refresh_token: 'test-refresh' }
    },
    async validateApplicationLevelSignature() { examined.push('id-signature') },
    getValidatedIdTokenClaims() { return { sub: this.subject } },
    async refreshTokenGrantRequest(_as, _client, _auth, refresh) {
      assert.equal(refresh, 'test-refresh')
      return {}
    },
    async processRefreshTokenResponse() {
      return { token_type: 'bearer', access_token: 'new-access', expires_in: 60, id_token: 'fixture' }
    },
  }
}

async function start() {
  const view = browser()
  const stub = protocol()
  const flow = createEmployeeOidc(config, view, stub)
  await flow.begin()
  return { view, stub, flow }
}

test('employee flow exchanges only callback code and consumes transaction before verification', async () => {
  const { view, stub, flow } = await start()
  const params = new URL(view.location.href).searchParams
  assert.equal(params.get('scope'), 'openid')
  assert.equal(params.get('response_type'), 'code')
  assert.equal(params.get('code_challenge_method'), 'S256')
  assert.equal(params.get('nonce'), stub.nonce)
  assert.deepEqual(Object.keys(JSON.parse([...view.storage.values()][0])).sort(),
    ['clientId', 'expires', 'issuer', 'nonce', 'redirectUri', 'state', 'verifier'])
  view.location.href = config.redirectUri + '?code=single-use-code&state=' + stub.state
  const callback = flow.takeCallback()
  assert.equal(view.history.current, '/')
  assert.equal(view.storage.size, 0)
  const tokens = await flow.complete(callback)
  assert.equal(tokens.accessToken, 'test-access')
  assert.equal(tokens.refreshToken, undefined)
  assert.deepEqual(stub.examined, ['exchange', 'id-signature'])
  assert.throws(() => flow.takeCallback())
  flow.end()
  assert.equal(new URL(view.location.href).searchParams.get('client_id'), config.clientId)
  assert.equal(new URL(view.location.href).searchParams.has('id_token_hint'), false)
})

test('wrong state, provider rejection and URL token fail without token exchange', async () => {
  for (const query of ['code=single-use-code&state=bad', 'error=access_denied', 'access_token=never']) {
    const { view, stub, flow } = await start()
    view.location.href = config.redirectUri + '?' + query +
        (query.startsWith('error') ? '&state=' + stub.state : '')
    await assert.rejects(async () => flow.complete(flow.takeCallback()))
    assert.equal(view.storage.size, 0)
    assert.deepEqual(stub.examined, [])
  }
})

test('rejects non-HTTPS production and wrong origin or callback path', () => {
  assert.throws(() => createEmployeeOidc({ ...config, issuer: 'http://127.0.0.1:8186/realm' }, browser()))
  assert.throws(() => createEmployeeOidc({ ...config, redirectUri: 'https://other.test/auth/employee/callback' }, browser()))
  assert.throws(() => createEmployeeOidc({ ...config, redirectUri: base + '/unregistered' }, browser()))
})

test('customer OIDC transaction, callback and logout are separate from employee OIDC', async () => {
  const view = browser()
  const stub = protocol()
  const customer = { ...config, domain: 'customer', clientId: 'customer-test',
    redirectUri: base + '/shop/auth/callback', logoutUri: base + '/shop' }
  const flow = createEmployeeOidc(customer, view, stub)
  view.storage.set('sasms.employee.oidc.transaction', 'employee-fixture')
  await flow.begin()
  assert.ok(view.storage.has('sasms.customer.oidc.transaction'))
  assert.equal(new URL(view.location.href).searchParams.get('redirect_uri'), customer.redirectUri)
  view.location.href = customer.redirectUri + '?code=code&state=' + stub.state
  assert.ok(flow.takeCallback())
  assert.equal(view.history.current, '/shop')
  assert.deepEqual([...view.storage], [['sasms.employee.oidc.transaction', 'employee-fixture']])
  flow.end()
  const params = new URL(view.location.href).searchParams
  assert.equal(params.get('post_logout_redirect_uri'), customer.logoutUri)
  assert.equal(params.has('id_token_hint'), false)
  assert.throws(() => createEmployeeOidc({ ...customer, redirectUri: config.redirectUri }, browser()))
})

test('refresh verifies returned ID token and rejects changed subject', async () => {
  const stub = protocol()
  const flow = createEmployeeOidc({ ...config, refresh: true }, browser(), stub)
  assert.equal((await flow.refresh({ subject: 'subject-1', refreshToken: 'test-refresh' })).accessToken, 'new-access')
  stub.subject = 'other'
  await assert.rejects(() => flow.refresh({ subject: 'subject-1', refreshToken: 'test-refresh' }))
})

test('employee transport aborts old requests and denies stale token and other origins', async () => {
  const client = axios.create({ baseURL: '/api' })
  const scope = createEmployeeRequestScope(client, base)
  scope.setToken('previous')
  let signal
  await client.get('/route', {
    headers: { Authorization: 'Bearer previous' },
    adapter(config) { signal = config.signal; return Promise.resolve({ config, data: {} }) },
  })
  scope.setToken('current')
  assert.equal(signal.aborted, true)
  const adapter = () => assert.fail('Stale or cross-origin request sent')
  await assert.rejects(() => client.get('/route', { headers: { Authorization: 'Bearer previous' }, adapter }))
  await assert.rejects(() => client.get('https://other.test/route', { headers: { Authorization: 'Bearer current' }, adapter }))
  scope.clear()
  await assert.rejects(() => client.get('/route', { headers: { Authorization: 'Bearer current' }, adapter }))
  scope.dispose()
})
