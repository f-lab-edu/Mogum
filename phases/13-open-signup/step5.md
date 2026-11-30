# Step 5: terms-agreement-keep

## 읽어야 할 파일

먼저 아래 파일들을 읽고 프로젝트의 아키텍처와 설계 의도를 파악하라:

- `docs/06-screens.md` §3(가입 화면 — 표 아래 「가입 화면에서 약관 · 처리방침을 보고 돌아오면 동의 체크가 그대로다 …」 줄) · §14
- `docs/UI_GUIDE.md` §3 · §4.1(가입 · 차단됨 화면 구성 · 요청 중 잠금 · 실패 안내)
- `AGENTS.md` 작업 방식(TDD 짝 규칙 · 화면 테스트)
- step 4 가 만든 것(summary 참고) — 가입 화면 · `/terms` · `/privacy`
- `frontend/src/pages/AccountPage.tsx` · `frontend/src/pages/AccountPage.test.tsx` · `frontend/src/pages/TermsPage.tsx` · `frontend/src/pages/PrivacyPage.tsx` · `frontend/src/App.tsx` · `frontend/src/api/queryClient.ts` · `frontend/src/components/CheckboxField.tsx`

이전 step에서 만들어진 코드를 꼼꼼히 읽고, 설계 의도를 이해한 뒤 작업하라.

## 배경

step 4 의 가입 화면은 약관 동의 체크를 `AccountPage` 안의 `useState` 에 둔다. 「약관 보기」(`/terms`)나 「처리방침 보기」(`/privacy`)로 갔다 돌아오면 `AccountPage` 가 다시 만들어져 체크가 풀린다. 약관을 읽고 돌아오는 것은 흔한 흐름이라 다시 체크하게 하는 것이 어색하다(phase 리뷰).

**계약(06 §3 의 위 줄)은 이 step 전에 정해 커밋했다. 어긋나면 코드를 계약에 맞추고, 맞출 수 없으면 `blocked` 로 멈춰라. 계약 문장을 고치지 마라.**

## 작업

- 동의 체크 값을 `AccountPage` 바깥의 **화면 메모리**에 둔다 — 같은 탭에서 앱 안 이동(`/join` → `/terms` · `/privacy` → 돌아가기 · 브라우저 뒤로 가기)을 해도 남는다. 방법(모듈 안의 작은 저장소 · React context · TanStack Query 캐시 등)은 고르되, 고른 방법과 이유를 summary 에 적는다.
- **브라우저 저장소(`localStorage` · `sessionStorage` · 쿠키 · IndexedDB)에 두지 마라.** 이유: 06 §3 — 새로 고침하면 풀린다. 동의는 그 자리에서 한 것만 보낸다.
- 지우는 때 — 가입 성공 · 로그아웃 성공 · 「다른 계정으로 로그인」을 누를 때. 이유: 같은 탭에서 다른 계정이 로그인하면 앞 사람의 체크가 남으면 안 된다.
- 가입 요청 중 잠금 · 실패 뒤 다시 시도 · 「동의를 풀면 다시 시도도 잠근다」 같은 지금 동작은 그대로 둔다.

### 시험 — `AccountPage.test.tsx`(필요하면 앱 라우터를 함께 띄우는 시험)

- 체크 → 「약관 보기」로 `/terms` → 돌아가기로 `/join` 에 오면 체크가 그대로이고 가입을 누를 수 있다. 「처리방침 보기」도 같다.
- 체크한 채 로그아웃하고 다시 가입 전 상태로 `/join` 에 오면 체크가 풀려 있다. 「다른 계정으로 로그인」을 누른 뒤도 풀려 있다.
- 가입 성공 뒤 캐시를 지우고 다시 가입 전 상태가 되면 체크가 풀려 있다.
- 시험 사이에 값이 새지 않게 각 시험이 깨끗한 상태로 시작하게 한다(모듈 저장소라면 시험용 초기화를 둔다).
- 포커스 · 효과 결과는 `waitFor` 안에서 단언한다(S19).

### 문서 — 구현으로 확정된 사실만

- `docs/UI_GUIDE.md` §4.1 가입 화면 구성 문단에 동의 체크가 어디에 남고 언제 지워지는지 한 줄을 더한다.

## Acceptance Criteria

```bash
npm --prefix frontend run test
npm --prefix frontend run lint
npm --prefix frontend run build
```

## 검증 절차

1. 위 AC 커맨드를 실행한다.
2. 아키텍처 체크리스트를 확인한다:
   - 06 §3 의 그 줄과 맞는가? `grep -rn "localStorage\|sessionStorage\|indexedDB\|document.cookie" frontend/src --exclude=*.test.tsx --exclude=*.test.ts` 가 비었는가?
   - `AGENTS.md` 작업 방식(TDD)을 위반하지 않았는가?
3. 결과에 따라 `phases/13-open-signup/index.json`의 해당 step을 업데이트한다:
   - 성공 → `"status": "completed"`, `"summary": "산출물 한 줄 요약"` — 고른 방법과 이유를 담는다
   - 수정 3회 시도 후에도 실패 → `"status": "error"`, `"error_message": "구체적 에러 내용"`
   - 사용자 개입 필요 → `"status": "blocked"`, `"blocked_reason": "구체적 사유"` 후 즉시 중단

## 금지사항

- 서버(`backend/`)와 가입 API 를 바꾸지 마라. 이유: 화면 상태만의 문제다 — 서버는 동의를 받은 순간만 기록한다.
- 약관 · 처리방침을 새 탭(`target="_blank"`)이나 모달로 여는 것으로 바꾸지 마라. 이유: 06 §14 가 여는 곳 · 모양을 정했고, 이 step 은 체크를 남기는 것만 고친다.
- 가입 · 차단됨 화면의 다른 구성 · 문구를 바꾸지 마라.
- 커밋하지 마라. 이유: Claude 리뷰가 승인한 뒤 하네스가 커밋한다.
- 기존 테스트를 깨뜨리지 마라.
