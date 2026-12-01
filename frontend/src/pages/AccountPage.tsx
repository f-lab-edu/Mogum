import { useMutation, useQueryClient } from '@tanstack/react-query'
import { useCallback, useEffect, useRef, useSyncExternalStore } from 'react'
import { Link, Navigate, useLocation, useNavigate, useOutletContext } from 'react-router-dom'
import { ApiError, apiFetch, CONNECTION_ERROR_MESSAGE } from '../api/client'
import type { Me } from '../api/useMe'
import AccountIdentity from '../components/AccountIdentity'
import AccountLayout from '../components/AccountLayout'
import AppLayout from '../components/AppLayout'
import Button from '../components/Button'
import CheckboxField from '../components/CheckboxField'
import FailureNotice from '../components/FailureNotice'
import Mogumi from '../components/Mogumi'
import { openGoogleLogin } from '../lib/authNavigation'
import HomePage from './HomePage'

const screens: Record<string, { path: string; title: string }> = {
  NOT_JOINED: { path: '/join', title: '머금 가입' },
  BLOCKED: { path: '/blocked', title: '차단된 계정이에요' },
  ACTIVE: { path: '/', title: '머금' },
}

type Action = 'join' | 'switch' | 'logout'

export default function AccountPage() {
  const me = useOutletContext<Me>()
  const { pathname } = useLocation()
  const navigate = useNavigate()
  const client = useQueryClient()
  const heading = useRef<HTMLHeadingElement>(null)
  // 화면을 떠나도 남기고, 새 앱의 QueryClient에서는 다시 미동의로 시작한다.
  const termsAgreed = useSyncExternalStore(
    useCallback((onChange) => client.getQueryCache().subscribe(onChange), [client]),
    () => client.getQueryData<boolean>(['termsAgreed']) ?? false,
  )
  const setTermsAgreed = (value: boolean) => {
    client.setQueryDefaults(['termsAgreed'], { gcTime: Infinity })
    client.setQueryData(['termsAgreed'], value)
  }
  const submitting = useRef(false)
  const screen = screens[me.status]
  const joining = me.status === 'NOT_JOINED'
  const mutation = useMutation({
    mutationFn: async (action: Action) => action === 'join'
      ? apiFetch<Me>('/account/join', {
        method: 'POST', headers: { 'Content-Type': 'application/json' }, body: JSON.stringify({ termsAgreed: true }),
      })
      : apiFetch<void>('/auth/logout', { method: 'POST' }),
    onSuccess: async (result, action) => {
      setTermsAgreed(false)
      await client.cancelQueries({ queryKey: ['me'], exact: true })
      if (action === 'join') {
        client.setQueryData(['me'], result)
      } else {
        client.removeQueries({ queryKey: ['me'], exact: true })
        if (action === 'switch') openGoogleLogin()
        else void navigate('/login', { replace: true })
      }
    },
    onSettled: () => { submitting.current = false },
  })

  useEffect(() => {
    if (me.status === 'ACTIVE') return
    document.title = `${screen.title} · 머금`
    heading.current?.focus()
  }, [me.status, screen.title, pathname])

  if (pathname !== screen.path) return <Navigate to={screen.path} replace />
  if (me.status === 'ACTIVE') return <AppLayout><HomePage /></AppLayout>

  const submit = (action: Action) => {
    if (submitting.current || (action === 'join' && !termsAgreed)) return
    if (action === 'switch') setTermsAgreed(false)
    submitting.current = true
    mutation.mutate(action)
  }

  return (
    <AccountLayout>
      <div className="text-center">
        <Mogumi />
        <h1 ref={heading} tabIndex={-1} className="mt-6 text-title font-extrabold text-balance">{screen.title}</h1>
      </div>
      <div className="mt-6"><AccountIdentity name={me.name} email={me.email} /></div>
      <div className="mt-4 rounded-control bg-surface-soft p-4 text-small text-text-secondary">
        {joining ? <p>가입하면 구글 이메일 · 이름을 저장해요</p>
          : <p>기록이 남아 있어요. 지우려면 처리방침에 적힌 방법으로 운영자에게 요청해 주세요.</p>}
        <Link to="/privacy" className="mt-3 inline-flex min-h-11 items-center rounded-google font-bold text-primary underline underline-offset-4 focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-primary">처리방침 보기</Link>
      </div>
      {joining && <div className="mt-4">
        <CheckboxField label="이용약관에 동의해요" checked={termsAgreed} onChange={setTermsAgreed} disabled={mutation.isPending}
          description={<Link to="/terms" className="inline-flex min-h-11 items-center rounded-google font-bold text-primary underline underline-offset-4 focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-primary">약관 보기</Link>} />
      </div>}
      <div className="mt-6 flex flex-col gap-4">
        {joining && <Button disabled={mutation.isPending || !termsAgreed} onClick={() => submit('join')}>가입</Button>}
        <Button variant="secondary" disabled={mutation.isPending} onClick={() => submit(joining ? 'switch' : 'logout')}>
          {joining ? '다른 계정으로 로그인' : '로그아웃'}
        </Button>
      </div>
      {mutation.isError && (
        <div className="mt-6 space-y-3">
          <FailureNotice title={mutation.variables === 'join' ? '가입하지 못했어요.' : '로그아웃하지 못했어요.'}
            message={mutation.error instanceof ApiError ? mutation.error.message : CONNECTION_ERROR_MESSAGE}>
            <Button className="w-full" disabled={mutation.isPending || (mutation.variables === 'join' && !termsAgreed)}
              onClick={() => { if (mutation.variables) submit(mutation.variables) }}>다시 시도</Button>
          </FailureNotice>
        </div>
      )}
    </AccountLayout>
  )
}
