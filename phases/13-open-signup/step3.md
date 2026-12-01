# Step 3: operator-sql

## 읽어야 할 파일

먼저 아래 파일들을 읽고 프로젝트의 아키텍처와 설계 의도를 파악하라:

- `docs/01-overview.md` §4(운영자의 일) · §10(공개 필수 목록의 운영자 SQL 줄)
- `docs/02-domain-data.md` §7 · §8.2 · §8.6(「탈퇴」 순서 · 「운영자가 계정을 지울 때」 · 「지우기 TASK 에서 정한 것」 ③ 잠그는 순서) · §8.7
- `docs/04-jobs-and-cost.md` §7(서비스 전체 상한)
- `docs/ADR.md` — ADR-059 · ADR-060 · ADR-139 · ADR-191 · ADR-194 · ADR-196 · ADR-199
- `docs/TEST_GUIDE.md` · `AGENTS.md` — 금지 17 · 19 · 28
- step 0 ~ 2 가 만든 것(summary 참고) — 특히 step 0 이 지운 옛 SQL · step 2 가 정한 이번 달 경계와 세는 방식(`CONSUME` · `RESTORE` 합)
- `deploy/sql/` 전체 · `deploy/README.md` 「운영자 SQL」 · 「로컬 DB 도구로 접속」
- `backend/src/test/java/com/mogum/deploy/OperatorSqlIntegrationTest.java`(SQL 파일을 실제 DB 에서 돌리는 짜임)
- `backend/src/main/java/com/mogum/account/repository/JpaAccountWithdrawalRepository.java`(탈퇴가 지우는 순서 · 잠그는 순서 — 같은 범위를 SQL 로 쓴다)

이전 step에서 만들어진 코드를 꼼꼼히 읽고, 설계 의도를 이해한 뒤 작업하라.

## 배경

승인이 없어져 운영자의 일은 차단 · 차단 풀기 · 요청받은 계정 지우기 · 사용량 보기다(ADR-199). 관리 화면은 두지 않고 운영 문서의 SQL 파일로 한다. 파일은 서버의 현재 릴리스에서 `psql -v …` 로 돌리고, 시험이 실제 DB 에서 돌린다(README 2026-11-08). step 0 이 옛 신청 · 승인 · 거절 SQL 을 걷어 냈다.

**계약 문서(02 §8.6 · ADR-194 · ADR-199)는 이 phase 전에 정해 커밋했다. 어긋나면 SQL 을 계약에 맞추고, 맞출 수 없으면 `blocked` 로 멈춰라. 계약 문장을 고치지 마라.**

## 작업

`deploy/sql/` 의 파일 — 지금 파일들처럼 맨 위에 실행 예 주석(`-- psql -v ON_ERROR_STOP=1 -v user_id=123 -f …`)을 둔다. 대상은 사용자 ID(`:'user_id'::bigint`)로 고른다.

- `block-account.sql` — `ACTIVE` → `BLOCKED`. `updated_at = now()` 를 쓴다(금지 28 · 운영자 SQL 은 `now()`). 다른 상태면 아무것도 바꾸지 않는다. 세션은 지우지 않는다 — 상태는 요청마다 읽어 다음 요청부터 막힌다(금지 23).
- `unblock-account.sql` — `BLOCKED` → `ACTIVE`. 크레딧은 바꾸지 않는다 — 다음 새벽 4시 채우기가 밀린 주기를 한 번 채운다(ADR-194).
- `find-account.sql` — `-v email=…` 로 그 이메일의 사용자 ID · 상태 · 가입한 때를 보인다. 삭제 요청을 받았을 때 ID 를 찾는 용도다. 보는 것만 한다.
- `usage.sql` — 이번 달(한국 시간 1일 새벽 4시부터 — step 2 와 같은 경계) 서비스 전체 사용량(`CONSUME` · `RESTORE` 합 × −1)과, 이번 달 많이 쓴 계정 위 20개(사용자 ID · 상태 · 사용량). 상한 값은 서버 설정이라 SQL 이 모른다 — 결과 머리에 「상한은 `app.credit.service-monthly-limit`」 주석을 둔다. 보는 것만 한다.
- `delete-account.sql` — **`BLOCKED` 인 계정만**, 탈퇴와 같은 범위를 한 트랜잭션에서 지운다(02 §8.6 「운영자가 계정을 지울 때」). 잠그는 순서는 탈퇴 · 워커와 같다 — **그 사람의 `generation_jobs` 행을 `FOR UPDATE` 로 먼저, 그다음 `users` 행.** 지우는 순서는 02 §8.6 「탈퇴」와 같다. `llm_calls` 는 지우지 않는다 — `ON DELETE SET NULL` 로 연결만 끊긴다(ADR-139). `ACTIVE` 인 사람은 화면에서 탈퇴한다 — 이 파일로 지우지 않는다.

### 시험 — `OperatorSqlIntegrationTest`

- 차단: `ACTIVE` 가 `BLOCKED` 가 되고 `updated_at` 이 바뀐다 · 이미 `BLOCKED` 면 그대로.
- 풀기: `BLOCKED` 가 `ACTIVE` 가 되고 잔액 · 크레딧 기록 · 다음에 채우는 때가 그대로.
- 찾기: 이메일로 ID · 상태가 나온다 · 출력에 다른 사람의 이메일이 없다.
- 사용량: 이번 달 다른 사람들의 씀 · 복구 합 · 채움은 빠짐 · 지난달(1일 새벽 4시 전) 기록은 빠짐 · 위 20개 순서.
- 지우기: 코스 · 로드맵 · 강의 · 강의 자료 · 카드 · 복습 기록 · 개념 · 작업 · 크레딧 기록 · 세션 둘이 있는 `BLOCKED` 계정을 지우면 그 사람의 행이 어디에도 없고 호출 기록은 `job_id` · `user_id` 가 빈 채로 남는다 · 다른 사람의 것은 그대로 · `ACTIVE` 계정에는 아무것도 지우지 않는다.

### 문서

- `deploy/README.md` 「운영자 SQL」 — 머리 문단을 새 일(차단 · 풀기 · 찾기 · 사용량 · 지우기)로 다시 쓰고, 정원 · 승인 문장을 지운다. 동작마다 실행 블록을 둔다(지금 블록 모양 그대로 — `sudo -i` 는 따로, 나머지는 한 덩어리). 「로컬 DB 도구로 접속」의 「승인 · 거절 · 거절 풀기 · 계정 지우기는 … 파일로 실행한다」 문장을 새 파일 목록으로 바꾼다.
- `docs/01-overview.md` §10 — 운영자 SQL 줄을 `[x]` 로 바꾸고 「정원제 때의 … 가입 열기 TASK 에서 바꾼다」 꼬리를 지운다.
- `docs/02-domain-data.md` §8.6 「운영자가 계정을 지울 때」 끝의 「정원제 때는 …」 문장은 그대로 두고, 파일 이름(`deploy/sql/delete-account.sql`)을 한 줄 더한다.

## Acceptance Criteria

```bash
./backend/gradlew -p backend test --tests '*OperatorSqlIntegrationTest'
./backend/gradlew -p backend test
```

## 검증 절차

1. 위 AC 커맨드를 실행한다. SQL 파일만 바꿨을 때 `test` 가 UP-TO-DATE 로 건너뛰지 않는지 본다 — `deploy/` 가 `test` 입력으로 선언돼 있지 않으면 선언한다.
2. 아키텍처 체크리스트를 확인한다:
   - `AGENTS.md` 금지 목록을 위반하지 않았는가? 운영자 SQL 의 갱신이 `updated_at = now()` 를 쓰는가?
   - `grep -rn "APPLIED\|APPROVED\|REJECTED\|approved_at\|정원" deploy/sql deploy/README.md` 가 비었는가?
3. 결과에 따라 `phases/13-open-signup/index.json`의 해당 step을 업데이트한다:
   - 성공 → `"status": "completed"`, `"summary": "산출물 한 줄 요약"`
   - 수정 3회 시도 후에도 실패 → `"status": "error"`, `"error_message": "구체적 에러 내용"`
   - 사용자 개입 필요 → `"status": "blocked"`, `"blocked_reason": "구체적 사유"` 후 즉시 중단

## 금지사항

- 관리 화면 · 운영자 역할 · 운영자 API 를 만들지 마라. 이유: ADR-199 — 운영자 일은 SQL 로만 한다.
- `backend/src/main` · `frontend/` 를 바꾸지 마라. 이유: 이 step 은 운영 SQL 과 그 시험 · 문서만 다룬다.
- 차단할 때 세션 · 작업을 지우지 마라. 이유: ADR-194 — 이미 받은 작업은 끝까지 만들고, 풀면 기록을 그대로 이어 쓴다.
- 커밋하지 마라. 이유: Claude 리뷰가 승인한 뒤 하네스가 커밋한다.
- 기존 테스트를 깨뜨리지 마라.
