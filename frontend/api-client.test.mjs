import assert from "node:assert/strict"
import { test } from "node:test"
import { createApiClient } from "./api-client.mjs"

const grant = () => Response.json({ accessToken: "jwt", tokenType: "Bearer", sessionId: "sessao" })
const base = "https://api.example.test/api/v1"
const csrf = { headerName: "X-XSRF-TOKEN", token: "csrf-de-teste" }

function deferred() {
  let resolve
  const promise = new Promise(done => { resolve = done })
  return { promise, resolve }
}

function client(t, handle) {
  t.mock.method(globalThis, "fetch", async (url, init) => {
    const path = url.pathname.slice("/api/v1/".length)
    assert.equal(init.credentials, "include")
    if (path === "auth/csrf") return Response.json(csrf)
    if (init.method !== "GET") assert.equal(init.headers.get(csrf.headerName), csrf.token)
    return handle(path, init)
  })
  return createApiClient(base)
}

test("agrupa 401, aguarda o refresh e repete escrita com o mesmo corpo", async t => {
  const started = deferred()
  const release = deferred()
  const delayed = deferred()
  let rotations = 0
  const attempts = new Map()
  const api = client(t, async (path, init) => {
    if (path === "auth/login") return grant()
    if (path === "auth/refresh") {
      rotations++
      started.resolve()
      await release.promise
      return grant()
    }
    const count = (attempts.get(path) ?? 0) + 1
    attempts.set(path, count)
    if (count === 2 || path === "queued") assert.equal(init.headers.get("Authorization"), "Bearer jwt")
    if (path === "tasks") assert.equal(init.body, '{"title":"Nova"}')
    if (path === "slow" && count === 1) await delayed.promise
    const unauthorized = count === 1 && path !== "queued"
    return new Response(null, { status: unauthorized ? 401 : 200 })
  })

  await api.login("teste@example.org", "senha")
  const late = api.request("slow")
  const first = api.request("tasks", { method: "POST", body: '{"title":"Nova"}' })
  const second = api.request("users/profile")
  await started.promise
  const queued = api.request("queued")
  assert.equal(attempts.has("queued"), false)
  release.resolve()
  await Promise.all([first, second, queued])
  delayed.resolve()
  await late
  assert.equal(rotations, 1)
  assert.deepEqual(Object.fromEntries(attempts), { slow: 2, tasks: 2, "users/profile": 2, queued: 1 })
})

test("um refresh recusado libera a fila com 401 e um novo login recupera o cliente", async t => {
  let rotations = 0
  let authenticated = false
  const api = client(t, path => {
    if (path === "auth/refresh") rotations++
    if (path === "auth/login") {
      authenticated = true
      return grant()
    }
    return new Response(null, { status: authenticated ? 200 : 401 })
  })
  const results = await Promise.allSettled([api.request("tasks"), api.request("users/profile")])
  for (const result of results) assert.equal(result.reason.status, 401)
  await assert.rejects(api.request("tasks"), { status: 401 })
  assert.equal(rotations, 1)
  await api.login("teste@example.org", "senha")
  assert.equal((await api.request("tasks")).status, 200)
  await api.logout()
  await assert.rejects(api.request("tasks"), { status: 401 })
})

test("403 não inicia refresh e um segundo 401 encerra a tentativa", async t => {
  let rotations = 0
  const api = client(t, path => {
    if (path === "auth/login") return grant()
    if (path === "auth/refresh") {
      rotations++
      return grant()
    }
    return new Response(null, { status: path === "forbidden" ? 403 : 401 })
  })
  await api.login("teste@example.org", "senha")
  await assert.rejects(api.request("forbidden"), { status: 403 })
  assert.equal(rotations, 0)
  await assert.rejects(api.request("tasks"), { status: 401 })
  assert.equal(rotations, 1)
})

test("uma escrita pendente não é repetida na sessão iniciada por outra aba", async t => {
  let attempts = 0
  const api = client(t, path => {
    if (path === "auth/login") return grant()
    if (path === "auth/refresh") return Response.json({ accessToken: "outro", sessionId: "outra" })
    attempts++
    return new Response(null, { status: 401 })
  })
  await api.login("teste@example.org", "senha")
  await assert.rejects(api.request("tasks", { method: "POST", body: "{}" }), { status: 401 })
  assert.equal(attempts, 1)
})
