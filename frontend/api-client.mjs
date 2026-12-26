// Crie uma instância por aplicação e compartilhe-a entre os componentes.
export class ApiError extends Error {
  constructor(response) {
    super(`A API respondeu com HTTP ${response.status}`)
    this.status = response.status
    this.response = response
  }
}

export function createApiClient(baseUrl) {
  const base = new URL(baseUrl.replace(/\/?$/, "/"), globalThis.location?.href)
  let csrf
  let tokens
  let refreshPending
  let sessionVersion = 0
  let refreshVersion = 0
  let signedOut = false
  let sessionOperations = Promise.resolve()

  function url(path) {
    const target = new URL(path, base)
    if (target.origin !== base.origin || !target.pathname.startsWith(base.pathname)) {
      throw new TypeError("O caminho deve pertencer à API")
    }
    return target
  }

  function serialize(operation) {
    const locks = globalThis.navigator?.locks
    const result = sessionOperations.then(() => locks
      ? locks.request(`auth:${base.href}`, operation)
      : operation())
    sessionOperations = result.catch(() => {})
    return result
  }

  async function send(path, options = {}, session) {
    const target = url(path)
    const headers = new Headers(options.headers)
    const method = (options.method ?? "GET").toUpperCase()
    if (!["GET", "HEAD", "OPTIONS"].includes(method)) {
      csrf ??= send("auth/csrf").then(r => r.json()).catch(error => {
        csrf = undefined
        throw error
      })
      const { headerName, token } = await csrf
      headers.set(headerName, token)
    }
    if (session !== undefined) {
      checkSession(session)
      if (tokens) headers.set("Authorization", `Bearer ${tokens.accessToken}`)
    }
    const response = await fetch(target, {
      ...options, method, headers, credentials: "include", redirect: "error"
    })
    if (!response.ok) {
      if (response.status === 403) csrf = undefined
      throw new ApiError(response)
    }
    return response
  }

  function checkSession(version) {
    if (signedOut || version !== sessionVersion) {
      throw new ApiError(new Response(null, { status: 401 }))
    }
  }

  function refresh(version) {
    refreshPending ??= serialize(async () => {
      checkSession(version)
      try {
        const response = await send("auth/refresh", { method: "POST" })
        const next = await response.json()
        checkSession(version)
        if (tokens && tokens.sessionId !== next.sessionId) {
          // Outra aba trocou de conta. Uma escrita pendente pertence à sessão original.
          throw new ApiError(new Response(null, { status: 401 }))
        }
        tokens = next
        refreshVersion++
      } catch (error) {
        if (error.status === 401 && version === sessionVersion) {
          tokens = undefined
          signedOut = true
        }
        throw error
      }
    }).finally(() => { refreshPending = undefined })
    return refreshPending
  }

  async function request(path, options) {
    const session = sessionVersion
    checkSession(session)
    if (!tokens || refreshPending) await refresh(session)
    checkSession(session)
    const generation = refreshVersion
    try {
      return await send(path, options, session)
    } catch (error) {
      if (error.status !== 401) throw error
      checkSession(session)
      // Um 401 atrasado pode pertencer à geração anterior de cookies.
      if (generation === refreshVersion) await refresh(session)
      checkSession(session)
      return send(path, options, session)
    }
  }

  function changeSession(path, options) {
    const version = ++sessionVersion
    const headers = new Headers(options?.headers)
    if (path === "auth/logout" && tokens) headers.set("Authorization", `Bearer ${tokens.accessToken}`)
    signedOut = true
    tokens = undefined
    return serialize(async () => {
      const response = await send(path, { ...options, headers, method: "POST" })
      if (path === "auth/login") {
        const next = await response.json()
        if (version === sessionVersion) {
          tokens = next
          signedOut = false
        }
      }
    })
  }

  return {
    request,
    register: (name, email, password) => send("auth/register", {
      method: "POST", headers: { "Content-Type": "application/json" },
      body: JSON.stringify({ name, email, password })
    }),
    login: (email, password) => changeSession("auth/login", {
      headers: { "Content-Type": "application/json" },
      body: JSON.stringify({ email, password })
    }),
    logout: () => changeSession("auth/logout")
  }
}
