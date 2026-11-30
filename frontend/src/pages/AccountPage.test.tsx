import { act, fireEvent, render, screen, waitFor } from '@testing-library/react'
import { afterEach, expect, test, vi } from 'vitest'
import App from '../App'
import { createAuthQueryClient } from '../api/queryClient'
import { openGoogleLogin } from '../lib/authNavigation'

vi.mock('../api/queryClient', async (importOriginal) => {
  const actual = await importOriginal<typeof import('../api/queryClient')>()
  return { ...actual, createAuthQueryClient: vi.fn(actual.createAuthQueryClient) }
})

vi.mock('../lib/authNavigation', async (importOriginal) => ({
  ...await importOriginal<typeof import('../lib/authNavigation')>(),
  openGoogleLogin: vi.fn(),
}))

const homeResponses: Record<string, unknown> = {
  '/api/home/streak': { days: 0, filledToday: false }, '/api/home/reviews': { remainingCount: 0 },
  '/api/home/continue-learning': {}, '/api/home/todos': { items: [] }, '/api/home/jobs': { jobs: [] },
}
const identity = { name: '김민서', email: 'minseo@example.com' }
const response = (status: string) => new Response(JSON.stringify({ data: { status, ...identity } }))
const serverFailure = () => new Response(JSON.stringify({ code: 'INTERNAL_ERROR', message: '지금은 가입을 받지 못했어요. 잠시 뒤 다시 시도해 주세요.' }), { status: 500 })

function open(status = 'NOT_JOINED', path = '/join') {
  window.history.replaceState(null, '', path)
  vi.stubGlobal('fetch', vi.fn().mockImplementation((path) => Promise.resolve(path in homeResponses
    ? new Response(JSON.stringify({ data: homeResponses[path] })) : response(status))))
  return render(<App />)
}

afterEach(() => {
  vi.mocked(createAuthQueryClient).mock.results.forEach(({ value }) => value?.clear())
  vi.unstubAllGlobals()
  vi.clearAllMocks()
  sessionStorage.clear()
})

async function visit(path: string) {
  await act(async () => {
    window.history.pushState(null, '', path)
    window.dispatchEvent(new PopStateEvent('popstate'))
  })
}

test.each([
  ['약관 보기', '/terms', '이용약관'],
  ['처리방침 보기', '/privacy', '개인정보처리방침'],
].flatMap(([label, path, title]) => ['돌아가기', '브라우저 뒤로 가기'].map((back) => [label, path, title, back])))('%s에서 %s를 읽고 %s 화면의 %s로 오면 동의와 가입 가능 상태를 유지한다', async (label, path, title, back) => {
  open()
  fireEvent.click(await screen.findByRole('checkbox', { name: '이용약관에 동의해요' }))
  fireEvent.click(screen.getByRole('link', { name: label }))
  await waitFor(() => {
    expect(window.location.pathname).toBe(path)
    expect(screen.getByRole('heading', { name: title })).toHaveFocus()
    expect(screen.queryByRole('checkbox')).not.toBeInTheDocument()
  })
  if (back === '돌아가기') fireEvent.click(screen.getByRole('link', { name: back }))
  else await act(async () => window.history.back())
  await waitFor(() => {
    expect(window.location.pathname).toBe('/join')
    expect(screen.getByRole('heading', { name: '머금 가입' })).toHaveFocus()
    expect(screen.getByRole('checkbox', { name: '이용약관에 동의해요' })).toBeChecked()
    expect(screen.getByRole('button', { name: '가입' })).toBeEnabled()
  })
})

test('새 앱을 열면 이전 앱 메모리의 동의를 쓰지 않는다', async () => {
  const view = open()
  fireEvent.click(await screen.findByRole('checkbox', { name: '이용약관에 동의해요' }))
  view.unmount()
  open()
  await waitFor(() => {
    expect(screen.getByRole('checkbox', { name: '이용약관에 동의해요' })).not.toBeChecked()
    expect(screen.getByRole('button', { name: '가입' })).toBeDisabled()
  })
})

test('약관을 기본 캐시 보관 시간보다 오래 읽어도 동의를 유지한다', async () => {
  open()
  const checkbox = await screen.findByRole('checkbox', { name: '이용약관에 동의해요' })
  vi.useFakeTimers()
  try {
    fireEvent.click(checkbox)
    fireEvent.click(screen.getByRole('link', { name: '약관 보기' }))
    await act(async () => { await vi.advanceTimersByTimeAsync(6 * 60 * 1000) })
  } finally {
    vi.useRealTimers()
  }
  fireEvent.click(screen.getByRole('link', { name: '돌아가기' }))
  await waitFor(() => {
    expect(screen.getByRole('checkbox', { name: '이용약관에 동의해요' })).toBeChecked()
    expect(screen.getByRole('button', { name: '가입' })).toBeEnabled()
  })
})

test('가입 성공 뒤 나 캐시를 지우고 가입 전으로 돌아오면 동의를 지운다', async () => {
  open()
  fireEvent.click(await screen.findByRole('checkbox', { name: '이용약관에 동의해요' }))
  vi.mocked(fetch).mockResolvedValue(response('BLOCKED'))
  fireEvent.click(screen.getByRole('button', { name: '가입' }))
  await screen.findByRole('heading', { name: '차단된 계정이에요' })
  const client = vi.mocked(createAuthQueryClient).mock.results[0].value
  await act(async () => client.removeQueries({ queryKey: ['me'], exact: true }))
  vi.mocked(fetch).mockImplementation(() => Promise.resolve(response('NOT_JOINED')))
  await visit('/join')
  await waitFor(() => {
    expect(screen.getByRole('checkbox', { name: '이용약관에 동의해요' })).not.toBeChecked()
    expect(screen.getByRole('button', { name: '가입' })).toBeDisabled()
  })
})

test('동의한 뒤 차단됨 상태에서 로그아웃하고 가입 전으로 돌아오면 동의를 지운다', async () => {
  open()
  fireEvent.click(await screen.findByRole('checkbox', { name: '이용약관에 동의해요' }))
  fireEvent.click(screen.getByRole('link', { name: '처리방침 보기' }))
  await screen.findByRole('heading', { name: '개인정보처리방침' })
  vi.mocked(fetch).mockImplementation(() => Promise.resolve(response('BLOCKED')))
  fireEvent.click(screen.getByRole('link', { name: '돌아가기' }))
  const logout = await screen.findByRole('button', { name: '로그아웃' })
  let finishLogout!: (value: Response) => void
  vi.mocked(fetch).mockImplementation(() => new Promise((resolve) => { finishLogout = resolve }))
  fireEvent.click(logout)
  const client = vi.mocked(createAuthQueryClient).mock.results[0].value
  await waitFor(() => {
    expect(logout).toBeDisabled()
    expect(client.getQueryData(['termsAgreed'])).toBe(true)
  })
  await act(async () => finishLogout(new Response(null, { status: 204 })))
  await screen.findByRole('link', { name: 'Google 계정으로 계속하기' })
  vi.mocked(fetch).mockImplementation(() => Promise.resolve(response('NOT_JOINED')))
  await visit('/join')
  await waitFor(() => {
    expect(screen.getByRole('checkbox', { name: '이용약관에 동의해요' })).not.toBeChecked()
    expect(screen.getByRole('button', { name: '가입' })).toBeDisabled()
  })
})

test('다른 계정으로 로그인을 누르면 로그아웃 실패에도 앞 계정의 동의를 지운다', async () => {
  open()
  fireEvent.click(await screen.findByRole('checkbox', { name: '이용약관에 동의해요' }))
  vi.mocked(fetch).mockResolvedValue(serverFailure())
  fireEvent.click(screen.getByRole('button', { name: '다른 계정으로 로그인' }))
  await screen.findByRole('alert')
  await waitFor(() => {
    expect(screen.getByRole('checkbox', { name: '이용약관에 동의해요' })).not.toBeChecked()
    expect(screen.getByRole('button', { name: '가입' })).toBeDisabled()
  })
  vi.mocked(fetch).mockResolvedValue(new Response(null, { status: 204 }))
  fireEvent.click(screen.getByRole('button', { name: '다시 시도' }))
  await waitFor(() => expect(openGoogleLogin).toHaveBeenCalledOnce())
  vi.mocked(fetch).mockImplementation(() => Promise.resolve(response('NOT_JOINED')))
  await visit('/join')
  await waitFor(() => {
    expect(screen.getByRole('checkbox', { name: '이용약관에 동의해요' })).not.toBeChecked()
    expect(screen.getByRole('button', { name: '가입' })).toBeDisabled()
  })
})

test('가입한 계정의 홈은 앱 틀 안에 스트릭과 오늘 복습·새로 배우기를 보인다', async () => {
  open('ACTIVE', '/')
  const heading = await screen.findByRole('heading', { name: '머금' })
  await screen.findByText('오늘 복습할 카드가 없어요')
  await waitFor(() => {
    expect(screen.getByRole('main')).toContainElement(heading)
    expect(screen.getAllByRole('navigation')).toHaveLength(2)
    expect(screen.getByText('오늘 복습 1장이나 강의 하나로 시작해요')).toBeVisible()
    expect(screen.getByRole('link', { name: '새로 배우기' })).toHaveAttribute('href', '/new')
    expect(screen.queryByText(identity.email)).not.toBeInTheDocument()
    expect(screen.queryByRole('button', { name: '로그아웃' })).not.toBeInTheDocument()
    expect(heading).toHaveFocus()
    expect(document.title).toBe('홈 · 머금')
  })
})

test('약관 체크 전에는 요청하지 않고 체크를 풀면 다시 가입을 막는다', async () => {
  open()
  const button = await screen.findByRole('button', { name: '가입' })
  const checkbox = screen.getByRole('checkbox', { name: '이용약관에 동의해요' })
  fireEvent.click(button)
  expect(fetch).toHaveBeenCalledTimes(1)
  fireEvent.click(checkbox)
  expect(button).toBeEnabled()
  fireEvent.click(checkbox)
  expect(button).toBeDisabled()
  fireEvent.click(button)
  expect(fetch).toHaveBeenCalledTimes(1)
  const ordered = [screen.getByRole('heading', { level: 1 }), screen.getByRole('region', { name: '가입 계정' }),
    screen.getByText('가입하면 구글 이메일 · 이름을 저장해요'), screen.getByRole('link', { name: '처리방침 보기' }),
    checkbox, screen.getByRole('link', { name: '약관 보기' }), button, screen.getByRole('button', { name: '다른 계정으로 로그인' })]
  ordered.slice(1).forEach((element, index) => {
    expect(ordered[index].compareDocumentPosition(element) & Node.DOCUMENT_POSITION_FOLLOWING).toBeTruthy()
  })
})

test.each([
  ['NOT_JOINED', '/blocked', '/join', '머금 가입'],
  ['BLOCKED', '/join', '/blocked', '차단된 계정이에요'],
  ['ACTIVE', '/join', '/', '머금'],
  ['ACTIVE', '/blocked', '/', '머금'],
])('%s는 다른 상태 주소 %s에서 현재 주소 %s로 간다', async (status, entry, path, title) => {
  open(status, entry)
  await screen.findByRole('heading', { level: 1, name: title })
  await waitFor(() => {
    expect(window.location.pathname).toBe(path)
    expect(screen.getByRole('heading', { level: 1, name: title })).toHaveFocus()
  })
})

test.each(['/apply', '/waiting-approval', '/rejected', '/unknown'])('옛 주소 또는 모르는 주소 %s는 계정 화면을 열지 않는다', (path) => {
  open('NOT_JOINED', path)
  expect(fetch).not.toHaveBeenCalled()
  expect(window.location.pathname).toBe(path)
  expect(screen.queryByRole('main')).not.toBeInTheDocument()
})

test.each(['NOT_APPLIED', 'APPLIED', 'APPROVED', 'REJECTED'])('옛 상태 %s는 불러오기 실패로 처리하고 다시 읽는다', async (status) => {
  open(status)
  expect(await screen.findByText('불러오지 못했어요.')).toBeVisible()
  expect(screen.queryByText(status)).not.toBeInTheDocument()
  vi.mocked(fetch).mockImplementation(() => Promise.resolve(response('NOT_JOINED')))
  fireEvent.click(screen.getByRole('button', { name: '다시 시도' }))
  expect(await screen.findByRole('heading', { name: '머금 가입' })).toBeVisible()
})

test.each([
  ['NOT_JOINED', '머금 가입'],
  ['BLOCKED', '차단된 계정이에요'],
])('%s 화면은 계정과 처리방침 입구를 보여 주고 입력·상세 이유·추가 메뉴를 두지 않는다', async (status, heading) => {
  open(status, '/')
  const title = await screen.findByRole('heading', { level: 1, name: heading })
  await waitFor(() => {
    expect(title).toHaveFocus()
    expect(document.title).toBe(`${heading} · 머금`)
  })
  expect(screen.getByText(identity.email)).toBeVisible()
  expect(screen.getByText(identity.name)).toBeVisible()
  expect(screen.getByRole('img', { name: '보라색 머그컵 안에서 책을 읽는 모구미' })).toBeVisible()
  expect(screen.getByRole('link', { name: '처리방침 보기' })).toHaveAttribute('href', '/privacy')
  expect(screen.queryByRole('textbox')).not.toBeInTheDocument()
  expect(screen.queryByRole('navigation')).not.toBeInTheDocument()
  expect(screen.queryByRole('banner')).not.toBeInTheDocument()
  expect(screen.queryByRole('button', { name: /새로고침|다시 가입|문의하기|탈퇴/ })).not.toBeInTheDocument()
  expect(screen.queryByText(/거절 이유|가입 일시|프로필 이미지|정원이 가득|토큰|크레딧/)).not.toBeInTheDocument()
  if (status === 'NOT_JOINED') {
    expect(screen.getByText('가입하면 구글 이메일 · 이름을 저장해요')).toBeVisible()
    expect(screen.getAllByRole('checkbox')).toHaveLength(1)
    expect(screen.getByRole('checkbox', { name: '이용약관에 동의해요' })).not.toBeChecked()
    expect(screen.getByRole('link', { name: '약관 보기' })).toHaveAttribute('href', '/terms')
    expect(screen.getByRole('button', { name: '가입' })).toBeDisabled()
    expect(screen.getByRole('button', { name: '다른 계정으로 로그인' })).toBeEnabled()
    expect(screen.queryByRole('button', { name: '로그아웃' })).not.toBeInTheDocument()
  } else {
    expect(screen.getByText(/처리방침에 적힌 방법으로 운영자에게 요청해 주세요/)).toBeVisible()
    expect(screen.getByRole('button', { name: '로그아웃' })).toBeEnabled()
    expect(screen.queryByRole('button', { name: '가입' })).not.toBeInTheDocument()
    expect(screen.queryByRole('button', { name: '다른 계정으로 로그인' })).not.toBeInTheDocument()
    expect(screen.queryByRole('checkbox')).not.toBeInTheDocument()
    expect(screen.queryByRole('link', { name: '약관 보기' })).not.toBeInTheDocument()
    expect(screen.getByText(/기록이 남아 있어요/)).toBeVisible()
    expect(screen.queryByText(/정원제|때문|사유|남용|이유/)).not.toBeInTheDocument()
  }
})

test('가입은 약관 동의를 한 번만 보내고 요청 중 버튼과 체크·계정 전환을 막으며 성공 응답으로 홈에 간다', async () => {
  open()
  const button = await screen.findByRole('button', { name: '가입' })
  fireEvent.click(screen.getByRole('checkbox', { name: '이용약관에 동의해요' }))
  let resolve!: (value: Response) => void
  vi.mocked(fetch).mockImplementation(() => new Promise((done) => { resolve = done }))
  fireEvent.click(button)
  await waitFor(() => expect(button).toBeDisabled())
  expect(screen.getByRole('button', { name: '다른 계정으로 로그인' })).toBeDisabled()
  expect(screen.getByRole('checkbox', { name: '이용약관에 동의해요' })).toBeDisabled()
  fireEvent.click(button)
  expect(fetch).toHaveBeenCalledTimes(2)
  expect(fetch).toHaveBeenLastCalledWith('/api/account/join', expect.objectContaining({ method: 'POST', credentials: 'include' }))
  expect(vi.mocked(fetch).mock.calls[1][1]?.body).toBe(JSON.stringify({ termsAgreed: true }))
  expect(new Headers(vi.mocked(fetch).mock.calls[1][1]?.headers).get('Content-Type')).toBe('application/json')
  vi.mocked(fetch).mockImplementation((path) => Promise.resolve(new Response(JSON.stringify({ data: homeResponses[String(path)] }))))
  await act(async () => resolve(response('ACTIVE')))
  expect(await screen.findByRole('heading', { name: '머금' })).toBeVisible()
  expect(window.location.pathname).toBe('/')
  expect(vi.mocked(fetch).mock.calls.filter(([path]) => path === '/api/me')).toHaveLength(1)
})

test.each(['ACTIVE', 'BLOCKED'])('가입 성공이 기존 회원의 %s 상태를 반환하면 그 상태를 따른다', async (status) => {
  open()
  const button = await screen.findByRole('button', { name: '가입' })
  fireEvent.click(screen.getByRole('checkbox', { name: '이용약관에 동의해요' }))
  vi.mocked(fetch).mockImplementation((path) => Promise.resolve(String(path) in homeResponses
    ? new Response(JSON.stringify({ data: homeResponses[String(path)] })) : response(status)))
  fireEvent.click(button)
  expect(await screen.findByRole('heading', { name: status === 'ACTIVE' ? '머금' : '차단된 계정이에요' })).toBeVisible()
  expect(window.location.pathname).toBe(status === 'ACTIVE' ? '/' : '/blocked')
})

test.each(['서버', '연결'])('%s 가입 실패 뒤 서버 문구 또는 연결 안내와 다시 시도를 보인다', async (failure) => {
  open()
  const button = await screen.findByRole('button', { name: '가입' })
  fireEvent.click(screen.getByRole('checkbox', { name: '이용약관에 동의해요' }))
  if (failure === '서버') vi.mocked(fetch).mockImplementation(() => Promise.resolve(serverFailure()))
  else vi.mocked(fetch).mockRejectedValue(new TypeError('PRIVATE_NETWORK_DETAILS'))
  fireEvent.click(button)
  const retry = await screen.findByRole('button', { name: '다시 시도' })
  expect(screen.getByRole('alert')).toHaveTextContent('가입하지 못했어요.')
  expect(screen.getByRole('alert')).toHaveTextContent(failure === '서버'
    ? '지금은 가입을 받지 못했어요. 잠시 뒤 다시 시도해 주세요.' : '연결하지 못했어요. 다시 시도해 주세요.')
  expect(screen.queryByText(/INTERNAL_ERROR|PRIVATE_NETWORK_DETAILS/)).not.toBeInTheDocument()
  expect(fetch).toHaveBeenCalledTimes(2)
  expect(screen.getByRole('checkbox', { name: '이용약관에 동의해요' })).toBeChecked()
  fireEvent.click(screen.getByRole('checkbox', { name: '이용약관에 동의해요' }))
  expect(retry).toBeDisabled()
  fireEvent.click(retry)
  expect(fetch).toHaveBeenCalledTimes(2)
  fireEvent.click(screen.getByRole('checkbox', { name: '이용약관에 동의해요' }))
  vi.mocked(fetch).mockImplementation(() => Promise.resolve(response('BLOCKED')))
  fireEvent.click(retry)
  expect(await screen.findByRole('heading', { name: '차단된 계정이에요' })).toBeVisible()
})

test('가입이 JSON이 아닌 오류 본문으로 실패하면 영어·기술 상세 대신 공통 연결 안내를 보인다', async () => {
  open()
  const button = await screen.findByRole('button', { name: '가입' })
  fireEvent.click(screen.getByRole('checkbox', { name: '이용약관에 동의해요' }))
  vi.mocked(fetch).mockResolvedValue(new Response('<html>PRIVATE_PROXY_DETAILS</html>', {
    status: 502, headers: { 'Content-Type': 'text/html' },
  }))
  fireEvent.click(button)
  const alert = await screen.findByRole('alert')
  expect(alert).toHaveTextContent('가입하지 못했어요.')
  expect(alert).toHaveTextContent('연결하지 못했어요. 다시 시도해 주세요.')
  expect(screen.queryByText(/Request failed|Invalid API response|PRIVATE_PROXY_DETAILS|INTERNAL_ERROR/)).not.toBeInTheDocument()
  expect(screen.getByRole('button', { name: '다시 시도' })).toBeEnabled()
})

test('다른 계정 로그인은 로그아웃 완료를 기다린 뒤 Google 로그인을 연다', async () => {
  open()
  const button = await screen.findByRole('button', { name: '다른 계정으로 로그인' })
  let resolve!: (value: Response) => void
  vi.mocked(fetch).mockImplementation(() => new Promise((done) => { resolve = done }))
  fireEvent.click(button)
  await waitFor(() => expect(button).toBeDisabled())
  expect(fetch).toHaveBeenLastCalledWith('/api/auth/logout', expect.objectContaining({ method: 'POST' }))
  expect(openGoogleLogin).not.toHaveBeenCalled()
  await act(async () => resolve(new Response(null, { status: 204 })))
  await waitFor(() => expect(openGoogleLogin).toHaveBeenCalledOnce())
})

test.each(['BLOCKED'])('%s에서 로그아웃하면 로그인으로 가고 돌아와도 이전 나 캐시를 쓰지 않는다', async (status) => {
  open(status, '/')
  const button = await screen.findByRole('button', { name: '로그아웃' })
  vi.mocked(fetch).mockResolvedValue(new Response(null, { status: 204 }))
  fireEvent.click(button)
  expect(await screen.findByRole('link', { name: 'Google 계정으로 계속하기' })).toBeVisible()
  expect(window.location.pathname).toBe('/login')
  expect(screen.getByRole('status')).toBeEmptyDOMElement()
  expect(fetch).toHaveBeenCalledTimes(2)
  vi.mocked(fetch).mockImplementation(() => Promise.resolve(response('NOT_JOINED')))
  await act(async () => {
    window.history.pushState(null, '', '/')
    window.dispatchEvent(new PopStateEvent('popstate'))
  })
  expect(await screen.findByRole('button', { name: '가입' })).toBeVisible()
  expect(fetch).toHaveBeenCalledTimes(3)
})

test.each(['NOT_JOINED', 'BLOCKED'])('%s 로그아웃 실패는 화면에 남아 서버 문구와 재시도를 보인다', async (status) => {
  open(status, '/')
  const label = status === 'NOT_JOINED' ? '다른 계정으로 로그인' : '로그아웃'
  const button = await screen.findByRole('button', { name: label })
  vi.mocked(fetch).mockImplementation(() => Promise.resolve(new Response(JSON.stringify({ code: 'FUTURE_ERROR', message: '잠시 뒤 다시 로그아웃해 주세요.' }), { status: 503 })))
  fireEvent.click(button)
  expect(await screen.findByRole('alert')).toHaveTextContent('로그아웃하지 못했어요.')
  expect(screen.getByRole('alert')).toHaveTextContent('잠시 뒤 다시 로그아웃해 주세요.')
  expect(openGoogleLogin).not.toHaveBeenCalled()
  vi.mocked(fetch).mockResolvedValue(new Response(null, { status: 204 }))
  fireEvent.click(screen.getByRole('button', { name: '다시 시도' }))
  if (status === 'NOT_JOINED') await waitFor(() => expect(openGoogleLogin).toHaveBeenCalledOnce())
  else expect(await screen.findByRole('link', { name: 'Google 계정으로 계속하기' })).toBeVisible()
})

test('가입 중 401도 공통 로그인 만료 경로로 간다', async () => {
  open()
  const button = await screen.findByRole('button', { name: '가입' })
  fireEvent.click(screen.getByRole('checkbox', { name: '이용약관에 동의해요' }))
  vi.mocked(fetch).mockResolvedValue(new Response(JSON.stringify({ code: 'UNAUTHORIZED', message: '다시 로그인해 주세요.' }), { status: 401 }))
  fireEvent.click(button)
  expect(await screen.findByRole('link', { name: 'Google 계정으로 계속하기' })).toBeVisible()
  expect(screen.getByRole('status')).toHaveTextContent('다시 로그인해 주세요.')
})
