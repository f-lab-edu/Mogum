# Step 4: signup-screens

## 읽어야 할 파일

먼저 아래 파일들을 읽고 프로젝트의 아키텍처와 설계 의도를 파악하라:

- `docs/06-screens.md` §2.2(화면 목록과 흐름도 — 로그인 → 가입 → 홈 · 차단됨) · §2.5(「지금은 만들 수 없음」) · §3(로그인 전 화면 셋) · §13(내 정보 탭 — 탈퇴 확인 문구) · §14(개인정보처리방침 · 이용약관)
- `docs/05-api.md` §1.1 · §1.2(`ACCOUNT_NOT_ACTIVE` · `SERVICE_LIMIT_REACHED`) · §3(「나」) · §4(가입 `POST /api/account/join` · 본문 `{"termsAgreed": true}`) — 그리고 step 1 · 2 가 그 아래 적은 구현 줄
- `docs/ADR.md` — ADR-091 · ADR-193 · ADR-194 · ADR-195 · ADR-196
- `docs/UI_GUIDE.md` 전체 — 특히 §2(`surface-soft` 등 토큰) · §3(공통 컴포넌트 · 로그인 전 틀) · §4 · §4.1(화면 주소와 계정 화면 구성) · §7
- `docs/design/README.md` 「시안을 쓰는 법」 · 「06 과 다른 곳」
- 가입 화면의 방향: `docs/design/screenshots/02-apply-mobile.png` · `02-apply-desktop.png` · `docs/design/html/02-apply.html`
- 차단됨 화면의 방향: `docs/design/screenshots/04-rejected-mobile.png` · `04-rejected-desktop.png` · `docs/design/html/04-rejected.html`
- 로그인 화면: `docs/design/screenshots/01-login-mobile.png` · `docs/design/html/01-login.html`
- step 1 · 2 가 만든 것(summary 참고) — 경로 · 「나」 값 · 오류 code
- `frontend/src/App.tsx` · `frontend/src/api/useMe.ts` · `frontend/src/api/client.ts` · `frontend/src/components/RequireAuth.tsx` · `AppLayout.tsx` · `AccountLayout.tsx` · `AccountIdentity.tsx` · `CheckboxField.tsx` · `CreationBlockedNotice.tsx` · `Button.tsx`
- `frontend/src/pages/AccountPage.tsx` · `LoginPage.tsx` · `PrivacyPage.tsx` · `ProfilePage.tsx` 와 각 `*.test.tsx`

이전 step에서 만들어진 코드를 꼼꼼히 읽고, 설계 의도를 이해한 뒤 작업하라.

## 배경

정원제를 풀어 로그인 전 화면은 로그인 · 가입 · 차단됨 셋이다(06 §3). 가입하면 바로 홈이고 승인 대기는 없다(ADR-193). step 1 이 서버를 `POST /api/account/join` · 「나」의 `NOT_JOINED` · `ACTIVE` · `BLOCKED` · `ACCOUNT_NOT_ACTIVE` 로 바꿨고, step 2 가 `SERVICE_LIMIT_REACHED` 를 더했다. 이 step 은 화면을 그 계약에 맞춘다.

**계약 문서(06 §2.2 · §3 · §13 · §14 · 05 의 계약 줄)는 이 phase 전에 정해 커밋했다. 어긋나면 코드를 계약에 맞추고, 맞출 수 없으면 `blocked` 로 멈춰라. 계약 문장을 고치지 마라. 시안이 06 과 다르면 06 을 따른다.**

## 작업

### 1. 「나」와 주소

- `Me.status` 타입 — `NOT_JOINED` · `ACTIVE` · `BLOCKED`(옛 값 셋을 지운다). `RequireAuth` · `AppLayout` 등 옛 상태 이름을 쓰는 곳을 모두 맞춘다. 모르는 상태는 지금처럼 불러오기 실패 · 다시 시도로 처리한다.
- 주소(UI_GUIDE §4.1 의 표를 고친다): `/join` — 가입(`NOT_JOINED`) · `/blocked` — 차단됨(`BLOCKED`) · `ACTIVE` 는 지금 `APPROVED` 처럼 홈. `/apply` · `/waiting-approval` · `/rejected` 라우트는 지운다 — 그 주소로 오면 다른 모르는 주소와 같게 처리된다.
- `ACCOUNT_NOT_ACTIVE` 를 받으면 「나」를 다시 읽어 상태 화면으로 가는 지금 동작(`ACCOUNT_NOT_APPROVED` 처리)을 새 code 로 바꾼다.

### 2. 가입 화면 — 06 §3 의 「가입」 행

- 구성은 지금 신청 화면의 순서를 따른다: 모구미 · 제목 → 계정(`AccountIdentity`) → 저장 정보 안내(「가입하면 구글 이메일 · 이름을 저장해요」) · 처리방침 보기 → **이용약관 동의 체크(`CheckboxField`) · 약관 보기 링크** → 가입 · 다른 계정으로 로그인.
- 체크하지 않으면 「가입」 버튼을 누를 수 없다(06 §3). 가입은 `{"termsAgreed": true}` 를 보낸다. 성공 응답(「나」)을 캐시에 넣고 홈으로 간다.
- 처리방침에는 동의 체크를 두지 않는다 — 06 §3 「두지 않는 것」.
- 실패는 지금처럼 무엇이 안 됐는지 · 서버 문구 원문 · 다시 시도를 `role="alert"` 로 보인다.

### 3. 차단됨 화면 — 06 §3 의 「차단됨」 행

- 지금 거절됨 화면의 모양을 그대로 쓴다: 제목 → 계정 → 기록이 남아 있다는 것과 지우는 방법(처리방침에 적힌 방법으로 운영자에게 요청) → 처리방침 보기 · 로그아웃.
- 차단 이유 · 이유를 짐작하게 하는 말 · 스스로 풀기 · 탈퇴를 두지 않는다(06 §3).

### 4. 이용약관 자리 화면

- `/terms` — `PrivacyPage` 와 같은 모양의 `TermsPage`: 제목 「이용약관」 · 「준비 중이에요.」 · 돌아가기. 로그인 없이 열린다(처리방침과 같게). 본문은 공개 준비 TASK 가 쓴다.
- 여는 곳(06 §14): 가입 화면의 「약관 보기」 · 내 정보 탭. 차단됨 화면에는 처리방침만 둔다.

### 5. 다른 화면의 문구

- 로그인 화면 — 「정원제로 운영해요」 안내 묶음을 지운다(06 §3 「두지 않는 것」 — 정원제 안내). 시안의 나머지 순서는 그대로.
- 내 정보 탭 탈퇴 확인 — 「… 다시 쓰려면 새로 가입해야 해요.」(06 §13 문구 그대로).
- 「지금은 만들 수 없음」(`CreationBlockedNotice`) — `SERVICE_LIMIT_REACHED` 도 이 안내로 보인다(06 §2.5). 제목 · 서버 문구를 그대로 보이고, 내 정보 탭 링크는 크레딧 부족일 때만이다.

### 6. 시험 — `npm --prefix frontend run test`

- `AccountPage.test.tsx` — `NOT_JOINED` 는 `/join` 가입 화면 · 체크 전에는 가입을 누를 수 없음 · 체크 뒤 가입이 `{"termsAgreed": true}` 를 보내고 홈으로 · 실패 문구와 다시 시도 · `BLOCKED` 는 `/blocked` 차단됨 화면(이유 · 탈퇴 없음) · 다른 상태 주소로 들어오면 현재 상태의 주소로 간다. 포커스 단언은 `waitFor` 안에서 한다(S19 — `findBy…` 직후에는 `useEffect` 가 아직 돌지 않을 수 있다).
- `TermsPage.test.tsx` — 제목 · 준비 중 · 돌아가기 · 로그인 없이 열림.
- `LoginPage.test.tsx` — 정원제 안내가 없다.
- `ProfilePage.test.tsx` — 탈퇴 확인 문구 · 약관 보기 링크.
- `CreationBlockedNotice.test.tsx` — `SERVICE_LIMIT_REACHED` 가 안내로 보이고 내 정보 탭 링크가 없다.
- 옛 상태 이름(`NOT_APPLIED` · `APPLIED` · `APPROVED` · `REJECTED`)을 쓰던 시험의 가짜 응답을 모두 새 값으로 바꾼다.

### 7. 문서 — 구현으로 확정된 사실만

- `docs/UI_GUIDE.md` — §2 의 `surface-soft` · `--text-small` 용도의 「정원제」를 지금 쓰는 곳으로, §3 `AccountIdentity` 행의 화면 이름, §4 로그인 화면 순서(정원제 안내를 뺀다), §4.1 주소 표와 계정 화면 구성 문단(가입 · 차단됨 · 약관 동의 체크), §7 `AppLayout` 의 `APPROVED` 를 고친다.
- `docs/design/README.md` 「06 과 다른 곳」에 「`02-apply` 는 신청 화면 — 06 은 약관 동의가 있는 가입 화면 · `03-waiting-approval` 은 없어졌다 · `04-rejected` 는 차단됨으로 쓴다」를 한 줄로 더한다. 시안 파일은 지우지 않는다.

## Acceptance Criteria

```bash
npm --prefix frontend run test
npm --prefix frontend run lint
npm --prefix frontend run build
```

## 검증 절차

1. 위 AC 커맨드를 실행한다.
2. 아키텍처 체크리스트를 확인한다:
   - 06 §3 의 보이는 것 · 할 수 있는 것 · 두지 않는 것과 문구가 맞는가? 시안의 구조(영역 순서 · 가장 강조)를 따랐는가? 기준은 `docs/design/README.md` 「시안을 쓰는 법」
   - 새 화면은 기존 공통 컴포넌트(`AccountLayout` · `AccountIdentity` · `CheckboxField` · `Button`)를 썼는가? 새 컴포넌트를 만들었다면 UI_GUIDE §3 에 더했는가?
   - `grep -rn "NOT_APPLIED\|'APPLIED'\|APPROVED\|REJECTED\|waiting-approval\|/apply\|account/apply\|정원제" frontend/src --exclude=*.test.tsx --exclude=*.test.ts` 가 비었는가? 시험 파일은 옛 주소 · 옛 값이 통하지 않는다는 단언에만 그 낱말을 쓴다.
3. 결과에 따라 `phases/13-open-signup/index.json`의 해당 step을 업데이트한다:
   - 성공 → `"status": "completed"`, `"summary": "산출물 한 줄 요약"`
   - 수정 3회 시도 후에도 실패 → `"status": "error"`, `"error_message": "구체적 에러 내용"`
   - 사용자 개입 필요 → `"status": "blocked"`, `"blocked_reason": "구체적 사유"` 후 즉시 중단

## 금지사항

- 승인 대기 화면 · 새로고침 버튼 · 다시 신청 버튼을 만들지 마라. 이유: 06 §3 — 승인이 없어졌다.
- 이용약관 · 처리방침 본문을 쓰지 마라. 이유: 공개 준비 TASK(SCHEDULE §3 의 15)에서 쓴다.
- 화면에 약관 버전 · 동의한 때 · 서비스 전체 상한까지 남은 양을 보이지 마라. 이유: 05 §4 계약에 없고, 남은 양은 금지 20 이다.
- 관리 화면 · 차단 버튼을 만들지 마라. 이유: ADR-199 — 운영자 일은 SQL 로 한다.
- 새 모구미 이미지를 요청 없이 만들지 마라 — 가입 · 차단됨은 지금 신청 · 거절됨이 쓰는 이미지를 그대로 쓴다. 이유: 새 이미지는 `docs/design/README.md` 「모구미 이미지」 표에 요청으로만 적는다.
- `backend/` 를 바꾸지 마라. 이유: 서버는 step 0 ~ 2 가 끝냈다.
- 커밋하지 마라. 이유: Claude 리뷰가 승인한 뒤 하네스가 커밋한다.
- 기존 테스트를 깨뜨리지 마라.
