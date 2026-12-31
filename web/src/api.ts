import { useQuery } from '@tanstack/react-query'

import type { components } from './schema.generated'
export type Contract<K extends keyof components['schemas']> = Required<components['schemas'][K]>
export type User = Contract<'User'>
export class ApiError extends Error {
  constructor(
    message: string,
    public status: number,
  ) {
    super(message)
  }
}

const base = '/api/v1'
export async function get<T>(path: string, init?: RequestInit): Promise<T> {
  const response = await fetch(base + path, init)
  if (!response.ok) {
    const error = await response.json().catch(() => ({}))
    if (response.status === 401 && !path.startsWith('/auth/')) window.dispatchEvent(new Event('session-lost'))
    throw new ApiError(
      error.detail || error.message || error.title || 'Request failed (' + response.status + ')',
      response.status,
    )
  }
  const text = await response.text()
  return text ? JSON.parse(text) : (undefined as T)
}

export async function send<T>(path: string, body: unknown = {}, method = 'POST'): Promise<T> {
  const { token } = await get<{ token: string }>('/csrf')
  return get<T>(path, {
    method,
    headers: {
      'Content-Type': 'application/json',
      'X-CSRF-TOKEN': token,
      'Idempotency-Key': crypto.randomUUID(),
    },
    body: JSON.stringify(body),
  })
}

export function useData<T>(path: string, poll = false) {
  return useQuery({
    queryKey: [path],
    queryFn: () => get<T>(path),
    enabled: !!path,
    refetchInterval: poll ? 4000 : false,
  })
}

export async function currentUser() {
  try {
    return await get<User>('/auth/me')
  } catch (err) {
    if (err instanceof ApiError && err.status === 401) return null
    throw err
  }
}
