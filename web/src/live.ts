import { useEffect } from 'react'
import { useQueryClient } from '@tanstack/react-query'
import { Client } from '@stomp/stompjs'

export function useLive() {
  const cache = useQueryClient()
  useEffect(() => {
    const url = new URL('/api/v1/live', window.location.href)
    url.protocol = url.protocol === 'https:' ? 'wss:' : 'ws:'
    const client = new Client({ brokerURL: url.href, reconnectDelay: 10000 })
    client.onConnect = () => {
      client.subscribe('/user/queue/telemetry', (message) => {
        void cache.invalidateQueries(
          {
            predicate: (query) =>
              String(query.queryKey[0]).startsWith('/metrics/query?workloadId=' + message.body + '&'),
          },
          { cancelRefetch: false },
        )
      })
    }
    client.activate()
    return () => {
      void client.deactivate()
    }
  }, [cache])
}
