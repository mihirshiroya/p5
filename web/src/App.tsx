import { Copilot } from "./Copilot"
import { Sparkles } from "lucide-react"
import { Simulation } from "./Simulation"
import { FlaskConical } from "lucide-react"
import { Costs } from "./Costs"
import { Wallet } from "lucide-react"
import { Anomalies } from "./Anomalies"
import { TriangleAlert } from "lucide-react"
import { Scaling } from "./Scaling"
import { SlidersHorizontal } from "lucide-react"
import { Predictions } from "./Predictions"
import { ChartSpline } from "lucide-react"
import { Models } from "./Predictions"
import { BrainCircuit } from "lucide-react"
import { Benchmark } from "./Benchmark"
import { Gauge } from "lucide-react"
import { Overview } from "./Overview"
import { LayoutDashboard } from "lucide-react"
import { Telemetry } from "./Telemetry"
import { Database } from "lucide-react"
import { Fleet } from "./Fleet"
import { Layers3 } from "lucide-react"
import { useEffect, useState, type ComponentType } from 'react'
import { Navigate, NavLink, Route, Routes, useLocation } from 'react-router-dom'
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { Activity, Building2, LogOut, Menu, Settings2, X, type LucideIcon } from 'lucide-react'
import { Brand } from './Access'
import { currentUser, send, type User } from './api'
import { Login } from './Login'
import { Settings, Audit } from './Settings'

type Page = { path: string; label: string; icon: LucideIcon; view: ComponentType<{ user: User }> }
const pages: Page[] = [
  {path: "/", label: "Overview", icon: LayoutDashboard, view: Overview},
  {path: "/infrastructure", label: "Infrastructure", icon: Layers3, view: Fleet},
  {path: "/telemetry", label: "Telemetry", icon: Database, view: Telemetry},
  {path: "/predictions", label: "Predictions", icon: ChartSpline, view: Predictions},
  {path: "/scaling", label: "Scaling", icon: SlidersHorizontal, view: Scaling},
  {path: "/anomalies", label: "Anomalies", icon: TriangleAlert, view: Anomalies},
  {path: "/cost", label: "Cost explorer", icon: Wallet, view: Costs},
  {path: "/simulation", label: "Simulation", icon: FlaskConical, view: Simulation},
  {path: "/backtesting", label: "Backtesting", icon: Gauge, view: Benchmark},
  {path: "/models", label: "Model centre", icon: BrainCircuit, view: Models},
  {path: "/copilot", label: "Copilot", icon: Sparkles, view: Copilot},
  {path: '/settings', label: 'Workspace', icon: Settings2, view: Settings},
  {path: '/audit', label: 'Audit log', icon: Activity, view: Audit},
]

function Workspace({ user }: { user: User }) {
  const cache = useQueryClient()
  const [open, setOpen] = useState(false)
  const { pathname } = useLocation()
  const available = pages.filter(p => {
    if (p.path === "/audit") return user.scope === "*" && ["ADMIN","SRE","AUDITOR"].includes(user.role)
    if (p.path === "/settings") return ["ADMIN","AUDITOR"].includes(user.role)
    return true
  })
  const page = available.find(p => p.path === pathname)
  const logout = useMutation({ mutationFn: () => send('/auth/logout'), onSuccess: () => {
    cache.clear()
    cache.setQueryData(['session'], null)
  } })
  const toggle = <button className="icon toggle" aria-label="Toggle navigation" aria-expanded={open} onClick={() => setOpen(!open)}>{open ? <X /> : <Menu />}</button>
  return <div className="workspace">
    {open && <button className="scrim" aria-label="Dismiss navigation" onClick={() => setOpen(false)} />}
    <aside className={'sidebar' + (open ? ' open' : '')}>
      <div className="row"><Brand />{toggle}</div>
      <nav>
        {available.map(({ path, icon: Icon, label }) => <NavLink key={path} to={path} end onClick={() => setOpen(false)}><Icon />{label}</NavLink>)}
      </nav>
      <div className="profile">
        <div className="avatar">{user.name.slice(0, 2).toUpperCase()}</div>
        <div><strong>{user.name}</strong><small>{user.role}</small></div>
        <button className="icon" aria-label="Sign out" title="Sign out" onClick={() => logout.mutate()}><LogOut /></button>
      </div>
    </aside>
    <div className="canvas">
      <header><div className="row">{toggle}<Building2 size={17} />{user.org}</div><span>{user.email}</span></header>
      <main className="content">
        {logout.error && <p role="alert">{logout.error.message}</p>}
        <h1>{page?.label}</h1>
        <Routes>
          {available.map(({ path, view: View }) => <Route key={path} path={path} element={<View user={user} />} />)}
          <Route path="*" element={<Navigate replace to={available[0].path} />} />
        </Routes>
      </main>
    </div>
  </div>
}

export function App() {
  const cache = useQueryClient()
  useEffect(() => {
    const expire = () => { cache.clear(); cache.setQueryData(['session'], null) }
    window.addEventListener('session-lost', expire)
    return () => window.removeEventListener('session-lost', expire)
  }, [cache])
  const session = useQuery({queryKey: ['session'], queryFn: currentUser})
  if (session.isPending) return <div className="centered" role="status">Loading workspace…</div>
  if (session.error) return <main className="centered"><p role="alert">{session.error.message}</p><button onClick={() => session.refetch()}>Try again</button></main>
  if (session.data) return <Workspace user={session.data} />
  return <Routes>
    <Route path="/login" element={<Login key="login" />} />
    <Route path="/signup" element={<Login signup key="signup" />} />
    <Route path="*" element={<Navigate replace to="/login" />} />
  </Routes>
}
