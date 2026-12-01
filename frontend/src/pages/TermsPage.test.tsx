import { fireEvent, render, screen, waitFor } from '@testing-library/react'
import { afterEach, expect, test, vi } from 'vitest'
import App from '../App'

afterEach(() => {
  vi.unstubAllGlobals()
  sessionStorage.clear()
})

test('약관 자리는 로그인이나 서버 읽기 없이 제목·준비 중·돌아가기만 표시한다', async () => {
  window.history.replaceState(null, '', '/terms')
  vi.stubGlobal('fetch', vi.fn())
  render(<App />)
  await waitFor(() => expect(screen.getByRole('heading', { level: 1, name: '이용약관' })).toHaveFocus())
  expect(screen.getByText('준비 중이에요.')).toBeVisible()
  expect(screen.getByRole('link', { name: '돌아가기' })).toHaveAttribute('href', '/')
  expect(document.title).toBe('이용약관 · 머금')
  expect(fetch).not.toHaveBeenCalled()
  expect(screen.queryByRole('article')).not.toBeInTheDocument()
  expect(screen.queryByRole('button')).not.toBeInTheDocument()
  expect(screen.getAllByRole('main')).toHaveLength(1)
})

test('가입 화면에서 약관을 열고 돌아오면 현재 상태를 다시 읽는다', async () => {
  window.history.replaceState(null, '', '/join')
  vi.stubGlobal('fetch', vi.fn().mockImplementation(() => Promise.resolve(new Response(JSON.stringify({
    data: { status: 'NOT_JOINED', name: '민서', email: 'minseo@example.com' },
  })))))
  render(<App />)
  fireEvent.click(await screen.findByRole('link', { name: '약관 보기' }))
  expect(screen.getByRole('heading', { name: '이용약관' })).toBeVisible()
  expect(fetch).toHaveBeenCalledTimes(1)
  fireEvent.click(screen.getByRole('link', { name: '돌아가기' }))
  await screen.findByRole('heading', { name: '머금 가입' })
  await waitFor(() => {
    expect(window.location.pathname).toBe('/join')
    expect(screen.getByRole('heading', { name: '머금 가입' })).toHaveFocus()
    expect(fetch).toHaveBeenCalledTimes(2)
  })
})
