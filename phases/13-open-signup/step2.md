# Step 2: service-limit

## 읽어야 할 파일

먼저 아래 파일들을 읽고 프로젝트의 아키텍처와 설계 의도를 파악하라:

- `docs/04-jobs-and-cost.md` §5 · §6 · §7(크레딧 표의 「서비스 전체 상한」 행) · §10(아직 정하지 않은 값 — 전체 상한 행)
- `docs/02-domain-data.md` §8.2(`credit_entries` 와 「서비스 전체 상한도 이 기록에서 센다」)
- `docs/05-api.md` §1.2(묶음 표의 「서비스 전체 상한」 · 「가입 열기 TASK 계약」 줄의 `SERVICE_LIMIT_REACHED` 문구)
- `docs/07-testing.md` §1(「서비스 전체 상한」 행) · §4(먼저 볼 곳 — 서비스 전체 상한)
- `docs/ADR.md` — ADR-017 · ADR-112 · ADR-133 · ADR-166 · ADR-196 · ADR-197
- `docs/TEST_GUIDE.md` 전체 · `docs/CODE_STYLE.md`
- `AGENTS.md` — 금지 11 · 17 · 20 · 22 · 25
- step 0 · 1 이 만든 것(summary 참고)
- `backend/src/main/java/com/mogum/account/service/CreditLedger.java` · `repository/CreditEntryRepository.java` · `domain/CreditEntry.java` · `domain/CreditEntryType.java`
- `backend/src/main/java/com/mogum/job/service/JobIntakeService.java`(받기 · 다시 시도가 `CreditLedger.consume` 을 부르는 곳)
- `backend/src/main/java/com/mogum/common/time/SeoulClock.java` · `backend/src/main/java/com/mogum/config/CreditProperties.java` · `backend/src/main/resources/application.yml` 의 `app.credit`
- `backend/src/test/java/com/mogum/account/service/CreditLedgerTest.java` · `CreditLedgerIntegrationTest.java` · `backend/src/test/java/com/mogum/job/service/JobIntakeServiceIntegrationTest.java`

이전 step에서 만들어진 코드를 꼼꼼히 읽고, 설계 의도를 이해한 뒤 작업하라.

## 배경

정원을 풀어 「한 명 한도 × 10명」으로 묶이던 비용 총액이 사라졌다. 사람별 크레딧은 그대로 두고, 서비스 전체에서 한 달에 쓸 수 있는 크레딧에 상한을 둔다(ADR-196). **잠그지 않는다** — 같은 순간의 요청들이 함께 통과해 「동시에 받은 요청 수 × 한 번의 크레딧」만큼 넘을 수 있는 것을 받아들였다(사용자 결정). 모든 사람의 받기가 한 지점에서 줄을 서지 않게 하려는 것이다.

**계약 문서(ADR-196 · 04 §7 · 05 §1.2 의 「가입 열기 TASK 계약」 줄)는 이 phase 전에 정해 커밋했다. 어긋나면 코드를 계약에 맞추고, 맞출 수 없으면 `blocked` 로 멈춰라. 계약 문장을 고치지 마라.**

## 작업

### 1. 세는 것 — `account` 패키지

- 이번 달 전체 사용량 = 서비스 전체 `credit_entries` 에서 **이번 달에 생긴 `CONSUME` · `RESTORE` 의 `amount` 합에 −1 을 곱한 값**(씀은 음수, 복구는 양수로 담겨 있다 — 02 §8.2). `REFILL` 은 세지 않는다.
- **이번 달** — 한국 시간 매달 1일 새벽 4시부터 다음 달 1일 새벽 4시 전까지(ADR-017 · ADR-196). 경계 계산은 `SeoulClock` 에 둔다(지금 「오늘」 경계와 같은 짜임 — 새벽 4시를 뺀 서울 날짜의 달). 시각은 `Clock` 빈에서 한 번 읽는다.
- `CreditEntryRepository` 에 이번 달 합을 읽는 메서드를 더한다 — 서비스 전체를 한 번의 집계 쿼리로 센다. **행을 잠그지 마라 · advisory lock 을 잡지 마라 · 서버 메모리에 합을 두지 마라.** 이유: ADR-196 이 잠그지 않기로 했고, 메모리 합은 서버가 여럿이면 쪼개진다(금지 22).
- 이 쿼리가 쓰는 색인을 새 마이그레이션(`V14__…sql`)으로 더한다 — 어떤 색인인지(예: `created_at` · 부분 색인)는 쿼리 계획을 보고 정하고, 이유를 마이그레이션 주석과 summary 에 적는다.

### 2. 막는 자리 — `CreditLedger.consume`

- `consume` 안, 사람별 잔액 확인과 같은 자리에서 「이번 달 사용량 + 이번 `amount` > 상한」이면 `SERVICE_LIMIT_REACHED`(409) 로 거절한다. 문구는 05 §1.2 계약 그대로 「이번 달에는 더 만들 수 없어요. {yyyy-MM-dd}부터 다시 만들 수 있어요」 — 날짜는 다음 달 1일(한국 날짜). `ApiException.withMessage` 로 넘기는 방식은 `CREDIT_INSUFFICIENT` 와 같다. 크레딧 부족과 어느 쪽을 먼저 검사할지는 정해지지 않았다(계약) — 고른 순서를 summary 에 적는다.
- 받기 · 다시 시도 모두 `consume` 을 거치므로 둘 다 막힌다. **같은 대상의 작업을 그대로 돌려주는 받기(크레딧을 쓰지 않는 길)는 막지 않는다** — 지금처럼 `consume` 전에 돌아간다.
- 거절되면 작업 행 · 크레딧 기록이 남지 않는다 — 받기 트랜잭션이 되돌려진다(지금 크레딧 부족과 같다).
- 이미 받은 작업은 끝까지 만든다 — 워커 · 복구 · 지우기 쪽은 바꾸지 마라.

### 3. 설정

- `app.credit.service-monthly-limit` — `CreditProperties` 에 더한다. 임시 값 `10000` — `11a` 에서 운영자의 한 달 예산으로 정한다(ADR-197). 0 이하면 기동을 거부한다.
- 새 환경 변수를 만들지 마라. 이유: 운영 서버에 사람이 넣어야 할 일이 생긴다 — 기본값은 `application.yml` 에 둔다.

### 4. 시험

- `CreditLedgerTest`(Fake) — 상한 바로 아래는 받고 넘으면 거절 · 문구의 날짜 · 거절하면 잔액 · 기록이 그대로.
- `CreditLedgerIntegrationTest`(실제 DB) — 다른 사람들의 씀 · 복구가 합에 들어간다 · 채움은 들어가지 않는다 · 복구하면 그만큼 다시 받는다 · 지난달(1일 새벽 4시 전)의 기록은 세지 않는다 · 1일 새벽 3시 59분은 아직 지난달이다.
- `JobIntakeServiceIntegrationTest` — 상한에서 새 받기 · 다시 시도가 `SERVICE_LIMIT_REACHED` 이고 작업 · 기록이 생기지 않는다 · 같은 대상의 작업을 돌려주는 받기는 그대로 성공한다.
- `CreditPropertiesTest` — 0 · 음수 거부.
- 동시성은 시험하지 마라 — 「같은 순간의 요청만큼 넘을 수 있다」가 계약이다. 대신 summary 에 「합을 셀 때 잡는 잠금이 없다」를 적고, 리뷰어가 코드로 확인한다.

### 5. 문서 — 구현으로 확정된 사실만

- `docs/02-domain-data.md` §8.2 — `credit_entries` 의 색인 줄에 V14 의 색인을 더하고, 「세는 쿼리가 쓰는 색인은 가입 열기 TASK 가 정해 이 절에 적는다」 문장을 그 사실로 바꾼다. `docs/ERD.md` 는 색인을 그리지 않으면 그대로 둔다.
- `docs/04-jobs-and-cost.md` §7 아래에 구현 한 줄(세는 메서드 · 막는 자리 · 설정) · §10 의 전체 상한 행에 설정 키와 임시 값을 적는다.
- `docs/05-api.md` §1.2 — 「가입 열기 TASK 계약」 줄 아래에 구현 한 줄(code · 상태 · 문구의 날짜를 만드는 곳)을 더한다.
- `docs/07-testing.md` §1 「서비스 전체 상한」 행의 근거 칸에 시험 이름을 더한다.

## Acceptance Criteria

```bash
./backend/gradlew -p backend test
./backend/gradlew -p backend build
```

## 검증 절차

1. 위 AC 커맨드를 실행한다.
2. 아키텍처 체크리스트를 확인한다:
   - `docs/04-jobs-and-cost.md` §2 패키지 구조를 따르는가? 상한 검사는 `account` 안에 있고 `job` 은 `CreditLedger` 만 부르는가?
   - `AGENTS.md` 금지 목록 · 작업 방식(TDD)을 위반하지 않았는가?
   - 합을 세는 코드에 `FOR UPDATE` · `PESSIMISTIC` · `pg_advisory` · 정적 필드 · 캐시가 없는가?
3. 결과에 따라 `phases/13-open-signup/index.json`의 해당 step을 업데이트한다:
   - 성공 → `"status": "completed"`, `"summary": "산출물 한 줄 요약"` — 오류 code · 설정 키 · 고른 검사 순서 · 색인을 담는다
   - 수정 3회 시도 후에도 실패 → `"status": "error"`, `"error_message": "구체적 에러 내용"`
   - 사용자 개입 필요 → `"status": "blocked"`, `"blocked_reason": "구체적 사유"` 후 즉시 중단

## 금지사항

- 합계 테이블 · 합계 칸을 만들지 마라. 이유: ADR-196 이 잠그지 않고 기록에서 세기로 정했다 — 합을 저장하면 기록과 어긋난다(금지 7 · 14 와 같은 뿌리).
- 「나」 응답 · 화면에 전체 상한까지 남은 양을 싣지 마라. 이유: 금지 20 — 다른 사람의 활동량이 샌다.
- 화면(`frontend/`) · 운영자 SQL 을 바꾸지 마라. 이유: step 3 · 4 범위다.
- 끝난 마이그레이션(`V1` ~ `V13`)을 고치지 마라. 이유: 이미 적용된 마이그레이션의 체크섬이 깨진다.
- 작업에 적지 않은 운영 로그 줄(`INFO` 이상)을 더하지 마라. 이유: 줄마다 14일 · 500MiB 보관을 나눠 쓰고, DB 에 남는 사실은 DB 에서 본다 — 상한 거절은 접근 줄(409)로 남는다.
- 커밋하지 마라. 이유: Claude 리뷰가 승인한 뒤 하네스가 커밋한다.
- 기존 테스트를 깨뜨리지 마라.
