import type { ReactNode } from 'react'

export function Brand() {
  return (
    <div className="brand">
      <img src="/cloud.svg" width={36} height={36} alt="" />
      CloudScale <span>AI</span>
    </div>
  )
}

export function Access({ children }: { children: ReactNode }) {
  return (
    <main className="access">
      <div className="entry">
        <Brand />
        <section>{children}</section>
      </div>
      <aside>
        <img src="/fleet.svg" alt="" />
        <div>
          <h2>Stay ahead of demand.</h2>
          <p>Monitor Kubernetes workloads, forecast traffic, and review scaling decisions in one place.</p>
        </div>
      </aside>
    </main>
  )
}
