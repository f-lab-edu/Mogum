# Step 0: account-model

## 읽어야 할 파일

먼저 아래 파일들을 읽고 프로젝트의 아키텍처와 설계 의도를 파악하라:

- `docs/01-overview.md` §4(누구나 가입)
- `docs/02-domain-data.md` §8.1(공통 규칙 · 제약 이름) · §8.2(`users` 표와 그 아래 「가입 열기 TASK 의 마이그레이션」 · 「첫 크레딧은 가입할 때」 · 「그 뒤 채우기」) · §8.6 · §8.7(`users.status` — `ACTIVE` · `BLOCKED`)
- `docs/ERD.md` 의 `users`
- `docs/04-jobs-and-cost.md` §7(채우는 날 · 한 주 몫) · §8(크레딧 채우기와 `11-home-credits` step 1 구현 문단)
- `docs/ADR.md` — ADR-110 · ADR-173 · ADR-175 · ADR-189 · ADR-193 · ADR-194 · ADR-195
- `docs/TEST_GUIDE.md` 전체 · `docs/CODE_STYLE.md`
- `AGENTS.md` — 금지 7 · 17 · 19 · 23 · 24 · 28, 작업 방식(enum Javadoc · spotless · TDD 짝 규칙)
- `backend/src/main/resources/db/migration/V9__migrate_account_schema.sql`(지금 `users` 제약 이름 · 승인한 날 + N일 새벽 4시 계산식)
- `backend/src/main/java/com/mogum/account/` 전체 — 특히 `domain/User.java` · `domain/UserStatus.java` · `service/ApplyService.java` · `service/CreditRefillService.java` · `repository/UserRepository.java`
- `backend/src/main/java/com/mogum/config/CreditProperties.java` 와 그 시험 · `backend/src/main/resources/application.yml` 의 `app.credit`
- `backend/src/main/java/com/mogum/auth/SecurityConfiguration.java` · `backend/src/main/java/com/mogum/account/service/MeReadService.java`(`APPROVED` 를 참조하는 곳)
- `backend/src/test/java/com/mogum/account/domain/UserFixtures.java` · `backend/src/test/java/com/mogum/account/repository/AccountSchemaMigrationTest.java`(마이그레이션 시험의 짜임)
- `deploy/sql/approve-account.sql`(옛 승인 SQL 이 넣던 다음에 채우는 때)

이전 step에서 만들어진 코드를 꼼꼼히 읽고, 설계 의도를 이해한 뒤 작업하라.

## 배경

2026-11-30 에 정원제(운영자 승인 · 10명)를 풀었다(ADR-192). 이제 구글로 로그인한 사람은 약관에 동의하고 가입하면 바로 쓴다 — 승인 대기가 없다(ADR-193). 운영자는 남용하는 계정을 차단한다(ADR-194). 계정 상태는 가입(`ACTIVE`) · 차단됨(`BLOCKED`) 둘이고, 가입할 때 동의한 때와 약관 버전을 적는다(ADR-195). 이 phase 는 다섯 step 이다 — 0 계정 모델(이 step) · 1 가입 API · 2 서비스 전체 상한 · 3 운영자 SQL · 4 화면.

**계약 문서(02 §8.2 · §8.7 · ERD · ADR-193 ~ ADR-195)는 이 phase 전에 정해 커밋했다. 어긋나면 코드를 계약에 맞추고, 맞출 수 없으면 `blocked` 로 멈춰라. 계약 문장을 고치지 마라.**

## 작업

### 1. 마이그레이션 `V13__open_signup_account.sql`

02 §8.2 「가입 열기 TASK 의 마이그레이션」 그대로:

- 상태 — `APPLIED` · `APPROVED` → `ACTIVE`, `REJECTED` → `BLOCKED`. 그 밖의 값이 있으면 V9 처럼 `RAISE EXCEPTION` 으로 멈춘다.
- `approved_at` 칸과 그 `CHECK` 를 지운다.
- `credit_refill_at` 이 빈 행(옛 `APPLIED` · `REJECTED`)은 「옮기는 날(서울 새벽 4시 경계) + 7일 새벽 4시」로 채운다 — V9 · 옛 승인 SQL 의 계산식과 같다. 그 뒤 `credit_refill_at` 을 `NOT NULL` 로 바꾸고 옛 `users_credit_refill_at_check` 를 지운다. 이미 차 있는 값(옛 `APPROVED`)은 바꾸지 않는다.
- `terms_agreed_at timestamptz` · `terms_version text` 를 빈 값 허용으로 더한다. 옛 행은 비워 둔다(약관 전 계정). `CHECK ((terms_agreed_at IS NULL) = (terms_version IS NULL))` · `terms_version` 빈 글 막기(`~ '[^[:space:]]'`)를 더한다. 이름은 02 §8.1 규칙.
- 상태 `CHECK` 를 `('ACTIVE', 'BLOCKED')` 로 바꾼다.
- JPA 를 거치지 않는 갱신이라 옮기는 행의 `updated_at` 을 SQL 에 직접 쓴다(금지 28).

### 2. 도메인 · 설정

- `UserStatus` — `ACTIVE` · `BLOCKED` 두 값. 상수마다 한국어 Javadoc 한 줄을 02 §8.7 의 뜻 그대로 쓴다. 클래스 Javadoc 의 「신청 전(NOT_APPLIED)」 문장은 「가입 전은 DB 상태가 아니다」로 바꾼다.
- `User` — `approvedAt` 을 지우고 `termsAgreedAt` · `termsVersion` 을 더한다. 팩토리 `User.apply` 를 다음으로 바꾼다:

  ```java
  public static User join(String provider, String subject, String email, String name,
      int creditBalance, Instant creditRefillAt, Instant termsAgreedAt, String termsVersion)
  ```

  상태는 팩토리 안에서 `ACTIVE` 로 고정한다(금지 24). 같은 타입 인자가 이어지므로 채운 값을 getter 로 확인하는 시험을 둔다. 차단 · 풀기는 운영자 SQL 이 하므로 엔티티에 메서드를 더하지 마라.
- 약관 버전 설정 — `application.yml` 의 `app.terms.version` 한 곳, `config.TermsProperties`(record)로 읽는다. 임시 값은 `draft` 다 — 공개 준비 TASK 가 약관 본문과 함께 바꾼다. 비었거나 공백이면 기동을 거부한다(`ConceptProperties` · `CreditProperties` 의 검사 방식과 같게).
- **다음에 채우는 때 계산은 한 곳** — 「주어진 시각의 서울 날짜(새벽 4시 경계) + 7일 새벽 4시」를 크레딧 채우기(`CreditRefillService`)와 가입이 같은 메서드로 쓴다. 이미 있는 계산을 옮겨 쓰고 둘로 베끼지 마라. 이유: 주기를 바꿀 때 한 곳만 고친다(ADR-175).

### 3. 쓰는 곳 맞추기 — 이 step 은 「컴파일되고 지금 동작이 새 상태로 이어지는」 데까지만

- `ApplyService` — 처음 오는 신원이면 `User.join(…)` 으로 만든다: 크레딧은 한 주 몫, 다음에 채우는 때는 위 계산(`Clock` 빈의 지금 시각), 동의한 때는 같은 `Clock` 시각, 약관 버전은 `TermsProperties`. 채움 기록도 그대로 함께 남긴다. 경로 · 클래스 이름 · 요청 본문은 바꾸지 마라. 이유: step 1 이 `POST /api/account/join` 과 약관 동의 본문으로 바꾼다.
- `CreditRefillService` · `UserRepository.findApprovedIdsDueForRefill` — `ACTIVE` 만 고른다(차단된 사람은 건너뛴다 — ADR-194). 메서드 이름에 `Approved` 가 있으면 `Active` 로 바꾼다.
- `SecurityConfiguration` · `MeReadService` 등 `UserStatus.APPROVED` 를 쓰는 곳은 `ACTIVE` 로만 바꾼다. 「나」의 `NOT_APPLIED` · 오류 code `ACCOUNT_NOT_APPROVED` · `AccountPrincipal.NotApplied` 이름은 그대로 둔다. 이유: step 1 범위다.
- 시험 픽스처(`UserFixtures` 의 `approved(…)` 등)와 기존 시험을 새 상태 · 팩토리에 맞춘다. 이름에 `approved` 가 있으면 `active` 로 바꾼다.

### 3a. 옛 운영자 SQL — 새 상태에 없는 것을 걷어 낸다

신청 · 승인 · 거절은 이제 없는 상태다. `deploy/sql/approve-account.sql` · `reject-account.sql` · `reopen-application.sql` · `list-applications.sql` 을 지우고, `backend/src/test/java/com/mogum/deploy/OperatorSqlIntegrationTest.java` 에서 그 파일들의 시험을 지운다. `delete-account.sql` 과 그 시험은 새 상태 값(`ACTIVE` · `BLOCKED`)으로만 맞춘다 — 지우는 범위는 step 3 이 바꾼다. `deploy/README.md` 「운영자 SQL」에서 지운 파일의 항목을 빼고 「차단 · 차단 풀기 · 사용량 SQL 은 가입 열기 TASK step 3 에서 더한다」 한 줄을 남긴다. 배포 파일 시험(`DeployFilesTest` 등)이 `deploy/sql` 의 파일 목록을 검사하면 그 검사만 맞춘다.

### 4. 시험

- 마이그레이션 시험 `OpenSignupAccountMigrationTest`(`backend/src/test/java/com/mogum/account/repository/` — `AccountSchemaMigrationTest` 와 같은 짜임으로 V12 까지 올린 DB 에 옛 행을 넣고 V13 을 적용): 옛 `APPLIED` · `APPROVED` · `REJECTED` 행이 각각 `ACTIVE` · `ACTIVE` · `BLOCKED` 가 되고, `approved_at` 칸이 없고, 옛 `APPROVED` 의 `credit_refill_at` 은 그대로 · 빈 행은 옮기는 날 + 7일 서울 새벽 4시로 채워지고, 약관 두 칸은 빈 값이고, `updated_at` 이 바뀐다 · 모르는 상태가 있으면 실패한다 · 약관 칸 하나만 채운 행은 `CHECK` 가 막는다 · `credit_refill_at` 빈 행을 넣으면 `NOT NULL` 이 막는다.
- `UserTest` — `join` 이 채운 값(상태 `ACTIVE` 포함).
- `TermsPropertiesTest` — 빈 값 · 공백 거부.
- 크레딧 채우기 시험(`CreditRefillServiceIntegrationTest` 등) — `BLOCKED` 인 사람은 다음 때가 지나도 채우지 않는다 · 다시 `ACTIVE` 가 되면(시험에서 행을 직접 바꾼다) 다음 실행에서 밀린 주기를 한 번 채운다.
- `ApplyService` 시험 — 처음 오는 신원은 `ACTIVE` · 한 주 몫 · 다음에 채우는 때 · 동의한 때 · 약관 버전이 채워진다.

### 5. 문서 — 구현으로 확정된 사실만

- `docs/02-domain-data.md` §8.2 — 머리의 「지금 코드 · 마이그레이션은 아직 정원제 때의 모양…」 인용문을 「`V13__open_signup_account.sql` 로 바꿨다(가입 열기 TASK step 0)」로 바꾸고, 마이그레이션 문단에 파일 이름을 적는다.
- `docs/04-jobs-and-cost.md` §8 — 「아래 구현 문단은 정원제 때의 코드(`APPROVED`)다 — 가입 열기 TASK 에서 바꾼다」 문장을 지우고, `11-home-credits` step 1 구현 문단의 `APPROVED` · 메서드 이름을 바뀐 사실로 고친다. 다음 때 계산을 한 곳으로 옮겼으면 그 위치를 적는다.
- `docs/07-testing.md` §1 「크레딧 채우기」 행 — 「구현은 정원제 때의 …」 괄호를 지우고 시험 이름을 맞춘다.
- `docs/GLOSSARY.md` 「한 주 몫」의 설정 줄이 그대로면 둔다. 약관 버전 설정(`app.terms.version`)을 「이용약관 · 약관 동의」 행의 코드 칸에 더한다.

## Acceptance Criteria

```bash
./backend/gradlew -p backend test
./backend/gradlew -p backend build
```

## 검증 절차

1. 위 AC 커맨드를 실행한다.
2. 아키텍처 체크리스트를 확인한다:
   - `docs/04-jobs-and-cost.md` §2 패키지 구조를 따르는가? 설정 클래스는 `config` 에 있는가?
   - `AGENTS.md` 금지 목록 · 작업 방식(TDD)을 위반하지 않았는가?
   - `grep -rn "APPROVED\|APPLIED\|REJECTED\|approved_at\|approvedAt" backend/src/main/java` 에 남은 것이 계정 상태가 아닌 것(`JobErrorType` · `LlmCallOutcome` · `OpenAiFailures` · `GenerationOutcome` 의 `REJECTED`)뿐인가? 마이그레이션 폴더(`backend/src/main/resources/db/migration`)는 대상이 아니다 — 끝난 마이그레이션을 고치지 않는다.
3. 결과에 따라 `phases/13-open-signup/index.json`의 해당 step을 업데이트한다:
   - 성공 → `"status": "completed"`, `"summary": "산출물 한 줄 요약"` — 다음 step 에 필요한 이름(팩토리 · 설정 클래스 · 다음 때 계산 메서드 · 바뀐 리포지토리 메서드)을 담는다
   - 수정 3회 시도 후에도 실패 → `"status": "error"`, `"error_message": "구체적 에러 내용"`
   - 사용자 개입 필요 → `"status": "blocked"`, `"blocked_reason": "구체적 사유"` 후 즉시 중단

## 금지사항

- 끝난 마이그레이션(`V1` ~ `V12`)을 고치지 마라. 이유: 이미 운영 DB 에 적용됐다 — Flyway 체크섬이 깨져 기동을 거부한다.
- 가입 API 경로 · 요청 본문 · 「나」 응답 값 · 오류 code · `AccountPrincipal` 이름 · 화면을 바꾸지 마라. 이유: step 1 · 4 범위다.
- 서비스 전체 상한을 건드리지 마라. 이유: step 2 범위다. 운영자 SQL 은 아래 「옛 운영자 SQL」만 하고, 차단 · 풀기 · 사용량 SQL 을 더하거나 계정 지우기 SQL 을 바꾸지 마라. 이유: step 3 범위다.
- `User` 에 차단 · 풀기 메서드를 더하지 마라. 이유: 차단은 운영자 SQL 로만 한다(ADR-199).
- 작업에 적지 않은 운영 로그 줄(`INFO` 이상)을 더하지 마라. 이유: 줄마다 14일 · 500MiB 보관을 나눠 쓰고, DB 에 남는 사실은 DB 에서 본다.
- 커밋하지 마라. 이유: Claude 리뷰가 승인한 뒤 하네스가 커밋한다.
- 기존 테스트를 깨뜨리지 마라.
