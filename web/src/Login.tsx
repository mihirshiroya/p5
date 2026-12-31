import { useForm } from 'react-hook-form'
import { useMutation, useQueryClient } from '@tanstack/react-query'
import { Link, useNavigate } from 'react-router-dom'
import { ArrowRight, Eye, EyeOff } from 'lucide-react'
import { useState } from 'react'
import { Access } from './Access'
import { send } from './api'

import type { components } from './schema.generated'
type Credentials = components['schemas']['Credentials']

export function Login({ signup = false }) {
  const { register, handleSubmit } = useForm<Credentials>()
  const [show, setShow] = useState(false)
  const [invite, setInvite] = useState(false)
  const cache = useQueryClient()
  const navigate = useNavigate()
  const action = useMutation({
    mutationFn: (data: Credentials) => send(signup ? '/auth/signup' : '/auth/login', data),
    onSuccess: async () => {
      await cache.invalidateQueries({ queryKey: ['session'] })
      navigate('/', { replace: true })
    },
  })
  const demo = useMutation({
    mutationFn: async () => {
      const suffix = crypto.randomUUID()
      await send('/auth/signup', {
        name: 'Demo Explorer',
        email: 'demo-' + suffix + '@example.invalid',
        password: crypto.randomUUID(),
        org: 'Sandbox ' + suffix.slice(0, 6),
      })
      await send('/demo')
    },
    onSettled: () => cache.invalidateQueries({ queryKey: ['session'] }),
  })
  const title = signup ? 'Create account' : 'Sign in'
  return (
    <Access>
      <h1>{title}</h1>
      <p className="sub">
        {signup ? 'Create a workspace or join your team.' : 'Welcome back to your CloudScale workspace.'}
      </p>
      <form className="login" onSubmit={handleSubmit((data) => action.mutate(data))}>
        {signup && (
          <>
            <label>
              Full name
              <input autoComplete="name" required placeholder="Your name" {...register('name')} />
            </label>
            {invite ? (
              <label>
                Invitation token
                <input required {...register('invitation', { shouldUnregister: true })} />
              </label>
            ) : (
              <label>
                Organisation
                <input
                  required
                  placeholder="Organisation name"
                  {...register('org', { shouldUnregister: true })}
                />
              </label>
            )}
            <button type="button" className="link" onClick={() => setInvite(!invite)}>
              {invite ? 'Create organisation' : 'Use an invitation token'}
            </button>
          </>
        )}
        <label>
          Email address
          <input
            required
            type="email"
            autoComplete="email"
            placeholder="you@company.com"
            {...register('email')}
          />
        </label>
        <label>
          Password
          <div className="password">
            <input
              required
              minLength={signup ? 12 : 1}
              autoComplete={signup ? 'new-password' : 'current-password'}
              placeholder={signup ? 'At least 12 characters' : 'Enter your password'}
              type={show ? 'text' : 'password'}
              {...register('password')}
            />
            <button
              className="icon"
              type="button"
              onClick={() => setShow(!show)}
              aria-label={show ? 'Hide password' : 'Show password'}
            >
              {show ? <EyeOff /> : <Eye />}
            </button>
          </div>
        </label>
        {action.error && <p role="alert">{action.error.message}</p>}
        <button disabled={action.isPending || demo.isPending}>
          {action.isPending ? 'Please wait…' : title}
          <ArrowRight />
        </button>
      </form>
      {!signup && (
        <div className="stack mb-6">
          <button
            className="secondary w-full"
            disabled={action.isPending || demo.isPending}
            onClick={() => demo.mutate()}
          >
            {demo.isPending ? 'Creating demo workspace…' : 'Explore demo'} <ArrowRight />
          </button>
          {demo.error && <p role="alert">{demo.error.message}</p>}
        </div>
      )}
      <p className="switch">
        {signup ? 'Already have an account?' : 'New to CloudScale?'}{' '}
        <Link className="link" to={signup ? '/login' : '/signup'}>
          {signup ? 'Sign in' : 'Create account'}
        </Link>
      </p>
    </Access>
  )
}
