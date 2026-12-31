import { afterEach, expect, test, vi } from 'vitest'
import { send } from './api'

afterEach(() => vi.unstubAllGlobals())

test('mutations get fresh CSRF tokens and unique idempotency keys', async () => {
  const fetcher = vi
    .fn()
    .mockResolvedValueOnce(Response.json({ token: 'csrf-a' }))
    .mockResolvedValueOnce(new Response(null, { status: 204 }))
    .mockResolvedValueOnce(Response.json({ token: 'csrf-b' }))
    .mockResolvedValueOnce(Response.json({ saved: true }))
  vi.stubGlobal('fetch', fetcher)
  await send('/auth/login', { email: 'user@example.com' })
  expect(await send('/pricing', { budget: 25 }, 'PUT')).toEqual({ saved: true })
  expect(fetcher.mock.calls.map((c) => c[0])).toEqual([
    '/api/v1/csrf',
    '/api/v1/auth/login',
    '/api/v1/csrf',
    '/api/v1/pricing',
  ])
  const first = fetcher.mock.calls[1][1]
  const second = fetcher.mock.calls[3][1]
  expect(first.headers['X-CSRF-TOKEN']).toBe('csrf-a')
  expect(second.headers['X-CSRF-TOKEN']).toBe('csrf-b')
  expect(first.headers['Idempotency-Key']).not.toBe(second.headers['Idempotency-Key'])
  expect(second.method).toBe('PUT')
})

test('a failed CSRF request stops the mutation', async () => {
  const fetcher = vi.fn().mockResolvedValueOnce(Response.json({ detail: 'No session' }, { status: 403 }))
  vi.stubGlobal('fetch', fetcher)
  await expect(send('/recommendations/example/approve')).rejects.toThrow('No session')
  expect(fetcher).toHaveBeenCalledTimes(1)
})
