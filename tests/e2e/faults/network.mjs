// Hold the sender's history to prevent an authoritative read winning the race with retry.
export async function holdHistory(page) {
  const pattern = '**/messages?*'
  const gate = Promise.withResolvers()
  const handler = async route => {
    await gate.promise
    await route.continue().catch(() => {})
  }
  await page.route(pattern, handler)
  return async () => {
    gate.resolve()
    if (!page.isClosed()) await page.unroute(pattern, handler)
  }
}

export async function intercept(page, mode) {
  const result = Promise.withResolvers()
  await page.route('**/messages/*', async route => {
    const request = route.request()
    const client = request.url().split('/').at(-1)
    try {
      if (mode === 'before') {
        await route.abort()
        result.resolve({client, status: 0})
      } else if (mode === 'lost') {
        const response = await route.fetch()
        const {messageId,seq} = await response.json()
        await route.abort()
        result.resolve({client, status: response.status(), messageId, seq})
      } else {
        const response = await route.fetch({ headers: { ...request.headers(), 'X-QY-Fault': mode } })
        const { code } = await response.json()
        await route.fulfill({response})
        result.resolve({client, status: response.status(), code})
      }
    } catch (e) { result.reject(e) }
  }, {times: 1})
  return result
}

export async function duplicateLast(page) {
  const received = Promise.withResolvers()
  const release = Promise.withResolvers()
  await page.route('**/messages?*', async route => {
    const response = await route.fetch()
    const json = await response.json()
    const last = json.items.at(-1)
    received.resolve({high: json.highWatermark, duplicate: last?.seq})
    await release.promise
    if (last) json.items.push(last)
    await route.fulfill({ response, json })
  }, {times: 1})
  return { received: received.promise, release: release.resolve }
}
