# Step 1: join-api

## 읽어야 할 파일

먼저 아래 파일들을 읽고 프로젝트의 아키텍처와 설계 의도를 파악하라:

- `docs/01-overview.md` §4
- `docs/05-api.md` §1.1(인증 — 가입 전 · 차단된 사람이 쓰는 API) · §1.2(「가입 열기 TASK 계약」 줄 — `ACCOUNT_NOT_ACTIVE`) · §3(「나」 행) · §4(「가입 열기 TASK 계약」 줄 — `POST /api/account/join`) · 그 아래 정원제 때의 구현 줄들
- `docs/02-domain-data.md` §8.2 · §8.7
- `docs/04-jobs-and-cost.md` §9 · §9.1(로그 — 로그인 결과 줄 · 신청 전 로그인 줄의 실제 출력)
- `docs/ADR.md` — ADR-154 · ADR-193 · ADR-194 · ADR-195
- `docs/TEST_GUIDE.md` 전체(특히 실제 포트 통합 시험 · `TestSessions` · `TestRequests`) · `docs/CODE_STYLE.md`
- `AGENTS.md` — 금지 18 · 20 · 22 · 23 · 25 · 26
- step 0 이 만든 것(summary 참고) — `User.join` · `UserStatus.ACTIVE` · `BLOCKED` · `config.TermsProperties` · 다음에 채우는 때 계산
- `backend/src/main/java/com/mogum/account/` — `controller/ApplyController.java` · `service/ApplyService.java` · `service/MeReadService.java` · `dto/MeResponse.java` · `service/LoginService.java` · `service/LoginResult.java` · `repository/UserIdentityLockImpl.java`
- `backend/src/main/java/com/mogum/auth/` 전체 — 특히 `AccountPrincipal.java` · `SessionUserFilter.java` · `SecurityConfiguration.java` · `OAuthLoginHandler.java`
- `backend/src/main/java/com/mogum/common/api/` — `ErrorCode.java` · `ApiExceptionHandler.java` · `FieldViolation.java`
- `backend/src/test/java/com/mogum/account/controller/ApplyControllerIntegrationTest.java` · `backend/src/test/java/com/mogum/auth/SecurityConfigurationApprovalIntegrationTest.java` · `backend/src/test/java/com/mogum/auth/OAuthLoginHandlerIntegrationTest.java` · `backend/src/test/java/com/mogum/support/TestSessions.java` · `TestRequests.java`

이전 step에서 만들어진 코드를 꼼꼼히 읽고, 설계 의도를 이해한 뒤 작업하라.

## 배경

정원제를 풀어 가입은 한 번이다 — 구글로 로그인하고 약관에 동의해 「가입」을 누르면 바로 쓴다(ADR-193). 운영자가 차단한 사람은 「나」 · 로그아웃 말고는 쓰지 못한다(ADR-194). step 0 이 계정 모델(`ACTIVE` · `BLOCKED` · 약관 두 칸)을 바꿨고, 이 step 은 API · 인증 · 로그 이름을 새 계약에 맞춘다.

**계약 문서(05 §1.1 · §1.2 · §4 의 「가입 열기 TASK 계약」 줄)는 이 phase 전에 정해 커밋했다. 어긋나면 코드를 계약에 맞추고, 맞출 수 없으면 `blocked` 로 멈춰라. 계약 문장을 고치지 마라.**

## 작업

### 1. 가입 API

- `POST /api/account/join` — 본문 `{"termsAgreed": true}`(요청 DTO record, `@Valid`). 없거나 `true` 가 아니면 `FIELD_INVALID` 의 `termsAgreed: REQUIRED`(400). 지금 `FieldViolation.Reason` 에 이 제약의 매핑이 없으면 `ApiExceptionHandler` 가 `REQUIRED` 로 내게 더한다(금지 25 — 새 제약 종류는 `reason` 을 함께 더한다).
- `ApplyController` · `ApplyService` 를 `JoinController` · `JoinService` 로 바꾼다. 성공(200)은 「나」와 같은 `ApiResponse<MeResponse>` — 가입하면 바로 `ACTIVE` 이고 크레딧 칸이 함께 온다.
- 이미 가입한 사람(회원 세션 — `ACTIVE` · `BLOCKED`)이 다시 부르면 새로 만들지 않고 지금 상태를 성공으로 돌려준다. 동시 가입의 신원 잠금(`UserIdentityLock`)과 세션 ID 바꾸기는 지금 신청과 같게 둔다.
- 옛 경로 `POST /api/account/apply` 는 남기지 않는다(05 §4).

### 2. 이름 맞추기

- `AccountPrincipal.NotApplied` → `NotJoined`, 세션 속성 상수(`NOT_APPLIED_SESSION_ATTRIBUTE` · 값 `mogum.notAppliedAccount`)도 `NOT_JOINED_…` · `mogum.notJoinedAccount` 로 바꾼다. `LoginResult.NotApplied` → `NotJoined`. 주석 · Javadoc 의 「신청」은 「가입」으로 고친다.
- 「나」의 가입 전 값 `NOT_APPLIED` → `NOT_JOINED`. 크레딧 칸은 `ACTIVE` 일 때만(05 §4 계약).
- 오류 code `ACCOUNT_NOT_APPROVED` → `ACCOUNT_NOT_ACTIVE`(403), 문구 「가입한 계정이 필요합니다」(05 §1.2 계약).
- 로그인 결과 줄 `login result=not_applied` → `login result=not_joined`(수준 `INFO` · MDC 에 `userId` 없음 — 지금 줄과 같은 규칙). 다른 로그 줄은 더하지 않는다.

### 3. 인증 — 05 §1.1

- 인증된 사람에게 여는 계정 동작은 `GET /api/me` · `POST /api/account/join` · `POST /api/auth/logout` 셋이다. 나머지 `/api/**` 는 `ACTIVE` 회원만 — 가입 전 · `BLOCKED` 는 `ACCOUNT_NOT_ACTIVE`(403). 탈퇴(`POST /api/account/withdraw`)도 이 규칙으로 `BLOCKED` 는 403 이다 — 예외 목록에 넣지 마라(ADR-194).
- 상태는 지금처럼 요청마다 `users` 에서 읽는다(금지 23) — 운영자가 SQL 로 차단하거나 풀면 다음 요청부터 반영된다.

### 4. 시험 — 실제 HTTP(`@IntegrationTest`)로 본다. 이유: 보안 필터 · 세션 · 오류 응답은 MockMvc 로 확인할 수 없다(1-auth 교훈)

- `JoinControllerIntegrationTest`(`ApplyControllerIntegrationTest` 를 옮겨 이름을 바꾼다): 가입 전 세션으로 가입하면 `ACTIVE` · 크레딧 칸 · DB 에 동의한 때(시험 `Clock`) · 약관 버전(설정값) · 다음에 채우는 때 · 채움 기록 하나 · 세션 ID 가 바뀐다 · `termsAgreed` 가 없거나 `false` 면 400 `FIELD_INVALID` 이고 행이 생기지 않는다 · 다시 가입은 그대로 · 같은 구글 계정의 두 세션이 동시에 가입해도 사용자 · 채움 기록은 하나 · `BLOCKED` 회원이 가입을 부르면 `BLOCKED` 를 그대로 돌려준다 · 옛 경로 `/api/account/apply` 는 성공하지 않는다.
- `SecurityConfigurationApprovalIntegrationTest` 를 `SecurityConfigurationActiveIntegrationTest` 로 옮긴다: 가입 전 · `BLOCKED` 는 「나」 · 가입 · 로그아웃만 되고 다른 API(예: 코스 목록 · 탈퇴)는 403 `ACCOUNT_NOT_ACTIVE` · `ACTIVE` 는 된다 · 요청 사이에 DB 에서 `ACTIVE` → `BLOCKED` 로 바꾸면 다음 요청이 403 이다.
- 「나」 — `NOT_JOINED` · `ACTIVE`(크레딧 칸 있음) · `BLOCKED`(크레딧 칸 없음).
- 로그 — 가입 전 로그인 줄이 `login result=not_joined` 이고 이메일 · 이름이 남지 않는다(`OAuthLoginHandlerIntegrationTest` 의 출력 캡처). 가입 요청의 표식 문자열(본문의 모르는 칸 값)이 로그에 남지 않는다(금지 26).
- 옛 시험을 옮길 때 summary 에 「옛 시험의 검증 사실 → 새 시험」 대응을 적는다 — 빠뜨린 사실이 없는지 리뷰어가 대조한다.

### 5. 문서 — 구현으로 확정된 사실만

- `docs/05-api.md` — §1.1 · §1.2 · §3 · §4 의 「정원제 때 — 위 계약으로 바꾼다」 구현 줄들(`ACCOUNT_NOT_APPROVED` · `GET /api/me` 의 `APPROVED` · 신청 · 동시 신청 · 「나」의 크레딧 · 탈퇴의 `ACCOUNT_NOT_APPROVED`)을 지금 코드의 사실(클래스 · 경로 · 이름)로 고친다. 「가입 열기 TASK 계약」 문장은 고치지 마라.
- `docs/04-jobs-and-cost.md` §9.1 — 로그 표의 「신청 전 로그인 `login result=not_applied`」와 「신청 전 로그인 줄의 실제 출력」을 새 줄로 바꾼다. 실제 출력은 시험이 찍은 줄을 옮긴다.
- `docs/04-jobs-and-cost.md` §2.3 의 계정 줄에 이 step 에서 바꾼 클래스 이름을 한 줄 더한다.

## Acceptance Criteria

```bash
./backend/gradlew -p backend test
./backend/gradlew -p backend build
```

## 검증 절차

1. 위 AC 커맨드를 실행한다.
2. 아키텍처 체크리스트를 확인한다:
   - `docs/04-jobs-and-cost.md` §2 패키지 구조를 따르는가? 성공은 `ApiResponse`, 오류는 `ApiException(ErrorCode)` 인가(금지 25)?
   - `AGENTS.md` 금지 목록 · 작업 방식(TDD)을 위반하지 않았는가?
   - `grep -rn "NOT_APPLIED\|NotApplied\|not_applied\|ACCOUNT_NOT_APPROVED\|account/apply\|ApplyService\|ApplyController" backend/src --exclude=JoinControllerIntegrationTest.java` 가 비었는가? 그 시험 파일은 옛 경로가 성공하지 않는다는 단언에만 `account/apply` 를 쓴다.
3. 결과에 따라 `phases/13-open-signup/index.json`의 해당 step을 업데이트한다:
   - 성공 → `"status": "completed"`, `"summary": "산출물 한 줄 요약"` — 옛 시험 → 새 시험 대응과 다음 step(화면)이 쓸 경로 · 값 이름을 담는다
   - 수정 3회 시도 후에도 실패 → `"status": "error"`, `"error_message": "구체적 에러 내용"`
   - 사용자 개입 필요 → `"status": "blocked"`, `"blocked_reason": "구체적 사유"` 후 즉시 중단

## 금지사항

- 화면(`frontend/`)을 바꾸지 마라. 이유: step 4 범위다 — 이 step 뒤 화면은 잠시 옛 경로를 부른다.
- 서비스 전체 상한 · 운영자 SQL 을 건드리지 마라. 이유: step 2 · 3 범위다.
- 「나」 응답에 크레딧 · 상태 말고 다른 칸(약관 버전 · 동의한 때)을 싣지 마라. 이유: 05 §4 계약에 없다 — 화면은 버전을 보내지도 받지도 않는다.
- 세션에 상태 · 약관 정보를 넣지 마라. 이유: 금지 23 — 운영자가 차단해도 로그인 중인 사람에게 반영되지 않는다.
- 작업에 적지 않은 운영 로그 줄(`INFO` 이상)을 더하지 마라. 이유: 줄마다 14일 · 500MiB 보관을 나눠 쓰고, DB 에 남는 사실은 DB 에서 본다.
- 커밋하지 마라. 이유: Claude 리뷰가 승인한 뒤 하네스가 커밋한다.
- 기존 테스트를 깨뜨리지 마라.
