// @vitest-environment jsdom
import { cleanup, render, screen } from '@testing-library/react'
import { MemoryRouter } from 'react-router-dom'
import { afterEach, expect, test, vi } from 'vitest'
import { QueryClient, QueryClientProvider } from '@tanstack/react-query'
import { App } from './App'

afterEach(() => {
  cleanup()
  vi.unstubAllGlobals()
})

function visit(path: string) {
  const client = new QueryClient({ defaultOptions: { queries: { retry: false } } })
  render(
    <QueryClientProvider client={client}>
      <MemoryRouter initialEntries={[path]}>
        <App />
      </MemoryRouter>
    </QueryClientProvider>,
  )
}

test('signed out visits to the dashboard lead to sign in', async () => {
  vi.stubGlobal('fetch', async () => new Response(null, { status: 401 }))
  visit('/')
  expect(await screen.findByRole('heading', { name: 'Sign in' })).toBeDefined()
})

test('server failure offers a retry', async () => {
  vi.stubGlobal('fetch', async () => new Response(null, { status: 500 }))
  visit('/audit')
  expect(await screen.findByRole('button', { name: 'Try again' })).toBeDefined()
})
