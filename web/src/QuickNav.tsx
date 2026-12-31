import { useEffect, useRef, useState } from 'react'
import { Search, X, Moon, Sun, type LucideIcon } from 'lucide-react'
import { useNavigate } from 'react-router-dom'

type Destination = { path: string; label: string; icon: LucideIcon }

export function QuickNav({ items }: { items: Destination[] }) {
  const [dark, setDark] = useState(() => localStorage.getItem('theme') === 'dark')
  const [term, setTerm] = useState('')
  const dialog = useRef<HTMLDialogElement>(null)
  const input = useRef<HTMLInputElement>(null)
  const navigate = useNavigate()
  const results = items.filter((i) => i.label.toLowerCase().includes(term.trim().toLowerCase()))

  function open() {
    setTerm('')
    dialog.current?.showModal()
    input.current?.focus()
  }
  function go(path: string) {
    dialog.current?.close()
    navigate(path)
  }
  useEffect(() => {
    const shortcut = (e: KeyboardEvent) => {
      if ((e.ctrlKey || e.metaKey) && e.key.toLowerCase() === 'k') {
        e.preventDefault()
        open()
      }
    }
    window.addEventListener('keydown', shortcut)
    return () => window.removeEventListener('keydown', shortcut)
  }, [])

  useEffect(() => {
    localStorage.setItem('theme', dark ? 'dark' : 'light')
    document.documentElement.classList.toggle('dark', dark)
    return () => document.documentElement.classList.remove('dark')
  }, [dark])

  return (
    <div className="row">
      <button className="icon" onClick={open} aria-label="Search pages" title="Search pages (Ctrl or ⌘ + K)">
        <Search />
        <span>Search pages</span>
      </button>
      <button
        className="icon"
        aria-label={dark ? 'Use light theme' : 'Use dark theme'}
        onClick={() => setDark(!dark)}
      >
        {dark ? <Sun /> : <Moon />}
      </button>
      <dialog ref={dialog} aria-label="Search pages">
        <form
          className="row"
          onSubmit={(e) => {
            e.preventDefault()
            if (results[0]) go(results[0].path)
          }}
        >
          <input
            ref={input}
            placeholder="Go to a page…"
            type="search"
            aria-label="Find a page"
            value={term}
            onChange={(e) => setTerm(e.target.value)}
          />
          <button
            type="button"
            className="icon"
            aria-label="Close search"
            onClick={() => dialog.current?.close()}
          >
            <X />
          </button>
        </form>
        <nav>
          {results.map(({ path, label, icon: Icon }) => (
            <button key={path} className="icon" onClick={() => go(path)}>
              <Icon />
              {label}
            </button>
          ))}
          {!results.length && <p className="sub">No matching pages</p>}
        </nav>
      </dialog>
    </div>
  )
}
