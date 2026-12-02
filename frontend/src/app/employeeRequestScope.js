// Active only while the Employee OIDC root is mounted. Local Demo uses a separate root.
export function createEmployeeRequestScope(client, origin) {
  let current
  const id = client.interceptors.request.use((config) => {
    const authorization = config.headers?.get?.('Authorization') ?? config.headers?.Authorization
    if (!authorization) return config
    const destination = new URL((config.baseURL ?? '') + '/', origin)
    const target = new URL(config.url ?? '', destination)
    if (target.origin !== origin || /^([a-z][a-z0-9+.-]*:|\/\/)/i.test(config.url ?? '') ||
        !current || authorization !== 'Bearer ' + current.token) {
      throw new Error('Employee API request outside the active session')
    }
    const sessionSignal = current.controller.signal
    config.signal = config.signal ? AbortSignal.any([config.signal, sessionSignal]) : sessionSignal
    return config
  })

  function clear() {
    current?.controller.abort()
    current = undefined
  }

  return {
    setToken(token) {
      clear()
      current = { token, controller: new AbortController() }
    },
    clear,
    dispose() {
      clear()
      client.interceptors.request.eject(id)
    },
  }
}
