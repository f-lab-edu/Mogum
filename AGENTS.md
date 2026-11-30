# AGENTS.md — 머금 · Mogum

AI 가 코스(강의 목록) · 강의 자료 · 플래시카드를 만들고, 복습 결과(FSRS)가 다음 강의를 바꾸는 학습 서비스.
**설계 문서는 `docs/` 에 있다 — 작업 전에 관련 문서를 읽는다.** 이름은 `docs/GLOSSARY.md` 가 단일 출처다. 결정의 이유는 `docs/ADR.md`, 문서 묶음의 규칙은 `docs/README.md`.
같은 사실은 한 문서에만 적는다 — 이 파일의 규칙과 문서가 다르면 문서가 맞다.

| 문서 | 볼 때 |
|---|---|
| `docs/01-overview.md` | 처음 볼 때 · 범위를 정할 때 — 누구나 가입 · 제약 · 만들지 않는 것과 다시 넣는 조건 · 공개 필수 목록 |
| `docs/02-domain-data.md` · `docs/ERD.md` | 테이블 · 엔티티를 만들 때 — 단위 · 상태 · 학습과 복습 · 숙련도 · 개념 · 지우기 범위 · 테이블(§8) |
| `docs/03-generation.md` | LLM 호출 · 프롬프트를 만들 때 — 생성 흐름 · 넣는 재료 · 강의 자료 구성 · 호출 기록 |
| `docs/04-jobs-and-cost.md` | 작업 · 워커 · 비용 통제를 만들 때 — 코드 구조 · 기존 구현 대조 · 배포 · 만드는 작업 · 크레딧 · 관측 |
| `docs/05-api.md` · `docs/06-screens.md` | API · 화면을 만들 때 — 인증(쿠키 세션) · 오류 묶음 · 화면마다 보이는 것과 할 수 있는 것 |
| `docs/design/` | 화면 코드를 쓸 때 — Stitch 화면 시안. 방향이며 06 과 다르면 06 이 맞다 |
| `docs/UI_GUIDE.md` | 화면 코드를 쓸 때 — 확정한 토큰 · 공통 컴포넌트 · 로그인 전 틀 · 모구미 사본 규격 |
| `docs/07-testing.md` | 시험을 쓸 때 — 결정이 남긴 필수 시험 · LLM 스텁 · 공개 전 품질 점검 |
| `docs/TEST_GUIDE.md` | 백엔드 테스트 코드를 쓸 때 — 종류 · 이름 · given/when/then · 픽스처 · Fake · DB 격리 · 요청 도구 |
| `docs/CODE_STYLE.md` | 백엔드 Java 코드를 쓸 때 — 줄 배치는 네이버 핵데이 컨벤션(`spotlessApply` 로 고친다) · 의존 필드 이름 · Lombok |
| `docs/SCHEDULE.md` | 다음 TASK 를 고를 때 — 순서 · 마일스톤 · 진행 기록 |
| `docs/ADR.md` · `docs/GLOSSARY.md` | 이유가 궁금할 때 · 새 이름을 쓸 때 |

아직 정하지 않은 값(TASK 에서 재 보고 정한다)은 그 값을 쓰는 문서의 끝 「아직 정하지 않은 값」에 있다([01 §11](docs/01-overview.md#11-아직-정하지-않은-값)).

**스택** — Java 21 · Spring Boot 4(MVC, 플랫폼 스레드) · Bean Validation(`spring-boot-starter-validation` — 요청 DTO 검증) · Spring Security(구글 OAuth) + Spring Session JDBC · PostgreSQL + pgvector(`hibernate-vector`) · Spring Data JPA(엔티티 · 리포지토리는 각 도메인 패키지 · Postgres 고유 기능은 `EntityManager` 네이티브 쿼리 · 생성/수정 시각은 JPA Auditing) · Flyway · FSRS 라이브러리 · ArchUnit · Testcontainers · Micrometer · Lombok(엔티티의 `@Getter` · `@NoArgsConstructor(access = PROTECTED)`, 대입만 하는 빈 생성자의 `@RequiredArgsConstructor`, 로거의 `@Slf4j` 만 — [CODE_STYLE §4](docs/CODE_STYLE.md#4-lombok--생성자--로거). `@Data` · `@Setter` · `@EqualsAndHashCode` · `@ToString` · `@Builder` 는 쓰지 않는다). LLM 은 OpenAI — 강의 목록 · 로드맵 계획은 `gpt-5.6-terra` · SDK `com.openai:openai-java` 4.75.1([ADR-181](docs/ADR.md)). 강의 자료 + 카드의 모델과 임베딩 모델은 강의 자료 TASK 에서 고른다([03 §7](docs/03-generation.md#7-아직-정하지-않은-값)). 기존 구현의 바탕은 그대로 쓴다([ADR-146](docs/ADR.md) · [04 §2.3](docs/04-jobs-and-cost.md#23-기존-구현--그대로--바꾼다--버린다)).
**화면** — `frontend/` · React + TypeScript(strict) · Vite · React Router · TanStack Query · Tailwind CSS · react-markdown + remark-gfm + remark-math + rehype-katex + KaTeX + mermaid + rehype-highlight · Vitest + Testing Library. 빌드 결과는 **Vercel** 에 정적 파일로 배포하고 jar 에는 넣지 않는다. 화면 `{도메인}` · API `api.{도메인}`(EC2) — 같은 사이트 · 다른 출처라 쿠키 세션은 그대로 쓰고 CORS · `XSRF-TOKEN` 쿠키 도메인을 맞춘다. 모바일 우선 · 앱처럼 보이는 웹이다([ADR-063](docs/ADR.md) · ADR-068).
**패키지** — 도메인별 패키지(`account` · `job` · `course`(로드맵 · 코스 · 강의 · 강의 자료) · `card`(카드 · 복습 · 개념) … — 이름은 GLOSSARY, 각자 `controller` · `service` · `repository` · `domain` · `dto` 하위 패키지로 나눈다) + `generation`(생성 · 유료 호출 · 호출 기록) · `worker`(꺼내기 · 시한 · 실행) · `config`(설정 · 빈 등록 — `worker` · `generation` 을 조립하는 곳) · `common`(`api` 응답 · 오류 · `time` 시계 · `logging` 요청 ID · 접근 줄 · `persistence` 엔티티 공통 시각) · `auth`(로그인). 옛 `curriculum` 패키지는 제거했다. 새 모델의 테이블은 `V10__create_learning_model.sql`로 만들었다([ADR-148](docs/ADR.md)). 단일 Gradle 모듈([04 §2](docs/04-jobs-and-cost.md#2-코드-구조와-기존-구현)).
**운영** — EC2 한 대 · 서버 프로세스 하나(API + 워커 `N` 개) · 화면은 Vercel. **서버가 여러 대여도 구조가 바뀌지 않게 한다** — 함께 지킬 것은 DB 에 두고, 서비스 전체 동시 수는 서버마다 워커 수의 합이다([ADR-133](docs/ADR.md)). 사람 수에 상한은 없다 — 누구나 가입해 바로 쓰고, 운영자는 남용하는 계정을 차단한다. 비용은 사람별 크레딧과 서비스 전체 한 달 상한으로 묶는다(ADR-192 · ADR-196). 2026-11-30 까지는 운영자가 승인한 10명 정원제였다 — 계정 코드는 `13-open-signup` 에서 바꿨다.

**작업 분담** — 큰 흐름의 기획 · 리뷰는 Claude Code, TASK별 세부 설계 · 구현은 Codex가 한다. `scripts/execute.py` 가 `phases/{task}/step{N}.md` 를 하나씩 `codex exec` 로 구현시키고, step 이 끝날 때마다 Claude 가 읽기 전용으로 리뷰한다. 반려되면 지적 사항이 다음 구현 시도에 그대로 전달되고, 승인된 step 만 커밋된다.

---

## 금지 목록 — 어기면 무슨 일이 나는가

**구조**

1. **`generation`(생성 · LLM · 임베딩 같은 유료 호출)을 참조하는 것은 `worker` · `config` 뿐이다. `worker` 를 참조하는 것은 `config` 뿐이다.** 컨트롤러 · 서비스는 물론 `job` 등 다른 도메인 패키지도 `generation` 을 참조하지 않는다. 유료 호출 클라이언트는 이 패키지에 둔다. → 요청 경로에서 생성이나 유료 호출을 부르면 1분짜리 요청이 조용히 되살아난다 — `컨트롤러 → job → 임베딩` 같은 우회도 같다(ADR-103). ArchUnit 이 빌드를 깬다 — 규칙을 무르지 말고 코드를 고친다.
2. **프로바이더 SDK 는 `generation.llm` 안에서만 쓴다**(지금 ArchUnit 은 `com.openai` 를 막는다 — 다른 프로바이더를 고르면 규칙을 그 SDK 로 바꾼다). → SDK 타입이 생성 유스케이스 · 도메인으로 새면 프로바이더를 바꿀 때 같이 바뀐다.
3. **LLM 호출 중에는 DB 커넥션을 쥐지 않는다. `generation` · `worker` 는 `@Transactional` 을 쓰지 않고 `TransactionTemplate` 으로 경계를 드러낸다.** 컨트롤러가 부르는 일반 서비스는 `@Transactional` 을 쓴다. → 1분짜리 호출이 커넥션을 쥐면 풀이 마르고 복습 조회까지 멈춘다. 어노테이션은 경계를 메서드 뒤에 숨기고, 같은 클래스 안 호출(self-invocation)에서는 조용히 빠진다. ArchUnit 이 두 패키지의 `@Transactional` 을 막는다. `spring.jpa.open-in-view=false`.
4. **LLM 호출을 사이에 둘 때는 엔티티 대신 ID 나 값(record)을 넘기고 다음 트랜잭션에서 다시 읽는다. 같은 트랜잭션에서 JPA 로 바꾼 행을 네이티브 쿼리로 읽기 전에 `flush()` 한다.** → 트랜잭션 밖 detached 엔티티는 바꿔도 저장되지 않고(예외도 없다) 지연 로딩에서 `LazyInitializationException` 이 난다. flush 를 빼면 플러시 모드에 따라 네이티브 쿼리가 옛 값을 읽는다 — 지금 설정은 Hibernate 가 네이티브 쿼리 전에 스스로 flush 하는 것을 관찰했지만(`1-auth` step 0) 그 동작에 기대지 않는다.
5. **`docs/01-overview.md §6` 의 「만들지 않는 것」을 다시 넣는 조건 없이 넣지 않는다**(강의 자료 미리 만들기 · 수준 진단 · 학습 플랜 · 알림 · 다크 모드 · 따로 된 메시지 큐 · SSE/웹소켓 …). → 근거 없이 복잡도만 는다. 필요해 보이면 조건부터 확인하고 문서를 먼저 고친다. MVP 는 드문 경우를 빠짐없이 막으려 하지 않는다(ADR-102).
6. **결과는 만들기가 성공할 때 생긴다 — 빈 코스 · 로드맵 · 강의를 미리 만들지 않는다**(ADR-130). 그 전에는 작업(`generation_jobs`)에만 입력과 상태가 있고, 성공할 때 입력을 결과에 옮겨 담는다(ADR-137). 예외는 하나 — 로드맵 계획이 성공할 때 그 코스들을 강의 없이 「짜기 전」(`NOT_PLANNED`)으로 만들고, 강의는 그 코스의 강의 목록 작업이 성공할 때 생긴다(ADR-132 · [02 §2](docs/02-domain-data.md#2-결과와-상태)). → 실패 · 버리기 뒤에 빈 결과가 남고, 다시 짜기가 실패하면 이전 것이 사라진다.
7. **파생값(숙련도 · 「만드는 중」 · 스트릭)을 저장하지 않는다 — 숙련도 · 스트릭은 조회 때 계산하고, 만드는 중인지는 작업으로 판단한다**(스트릭 — ADR-178). 코스 · 로드맵의 상태는 담아 두되 바뀌는 동작의 같은 트랜잭션에서 함께 고친다(ADR-136 · [02 §2.3](docs/02-domain-data.md#23-코스--로드맵의-상태--담아-두고-바뀌는-동작에서-함께-고친다)). → 저장한 숙련도는 바로 낡고, 두 곳에서 관리한 상태는 어긋난다. 정해진 때 도는 일(크레딧 채우기 — [04 §8](docs/04-jobs-and-cost.md#8-서버가-정해진-때-하는-일))은 파생값을 저장하는 데 쓰지 않는다.

**만드는 작업(`generation_jobs`)**

8. **워커는 작업을 꺼낼 때 잠그고 「만드는 중」으로 바꾸는 것을 한 번에 하고, 다른 워커가 잠근 작업은 건너뛴다(`SKIP LOCKED`). 빈손일 때만 하나를 집는다**(ADR-129 · ADR-133). → `SKIP LOCKED` 를 빼면 워커들이 같은 행에서 줄을 선다 — 기능 테스트는 통과하고 부하에서만 드러난다. 여러 개를 쥐면 기다리는 동안 시한이 탄다.
9. **워커의 쓰기(시한 늘리기 · 결과 저장 · 실패 기록)는 아직 자기 작업인지 — 같은 `claim_count` · `RUNNING` — 를 조건에 넣는다. `0 rows` 면 결과를 쓰지 않고 그 작업을 멈춘다**(ADR-126). 결과 저장은 한 트랜잭션에서 이 확인을 첫 쓰기로 두고, 그 뒤에 결과 생성 · 입력 옮겨 담기 · 상태 바꾸기 · 작업 성공을 함께 한다([04 §4.1](docs/04-jobs-and-cost.md#41-흐름)). → 되찾아 간 뒤 늦게 끝난 옛 워커나 지운 뒤 끝난 워커가 결과를 되살리거나, 결과가 먼저 써져 고아가 된다. 이미 나간 호출의 호출 기록은 남긴다.
10. **시한은 한 시도가 걸릴 수 있는 가장 긴 시간보다 길게 둔다 — 호출 시간 제한 · 이어 쓰기 · 다시 시도 간격 · DB 처리를 모두 더한다. 이 값 하나를 올리면 시한도 다시 계산한다**(ADR-126 · 값은 [04 §10](docs/04-jobs-and-cost.md#10-아직-정하지-않은-값)). → 식이 깨지면 살아 있는 작업이 되찾아져 같은 것을 두 번 만들고 돈을 두 번 쓴다.
11. **받는 자리에서 한 사람이 건 수를 DB 에서 세고, 크레딧을 쓰고, 작업을 적는다 — 같은 순간의 두 요청이 함께 상한을 넘지 않게 한다. 서비스 전체 한 달 상한도 같은 자리에서 DB 로 센다 — 이것은 잠그지 않아 동시에 받은 만큼 넘을 수 있다**(ADR-104 · ADR-112 · ADR-133 · ADR-196 · 막는 방법은 TASK). 같은 대상에 같은 만들기는 하나만 둔다 — 서버 메모리의 잠금으로 막지 않는다(ADR-157 · 막는 방법은 TASK). → 연타 두 번이 함께 상한을 넘거나, 서버가 여러 대일 때 서로 다른 서버의 요청이 함께 넘는다.

**LLM**

12. **SDK 자동 재시도를 끈다. 다시 시도는 우리 코드가 정한 횟수로만 한다 — 다시 하면 나아질 수 있는 실패(일시적 · 형식 검사 불합격)만**(ADR-127). 키 · 쿼터 소진 같은 설정 문제와 입력이 너무 큰 것은 다시 시도하지 않고 바로 실패다(`PROVIDER_REJECTED` · `INPUT_TOO_LARGE` — ADR-163). → SDK 가 안에서 다시 시도하면 시도 경계가 사라져 시한 계산이 깨지고, 다시 해도 같은 실패에 시간과 돈만 쓴다.
13. **잘린 출력은 처음부터 다시 요청하지 않고 잘린 곳에서 이어 쓴다 — 정한 횟수까지**(ADR-119 · ADR-127). 입력이 너무 크면 자르거나 요약하지 않고 실패로 둔다. → 처음부터 다시 요청하면 같은 곳에서 또 잘리고 비용이 두 배다.
14. **LLM · 임베딩을 부를 때마다 호출 기록(`llm_calls`)을 한 줄 남긴다 — 입력 · 출력 원문은 담지 않는다. 합계(한 달 비용 등)는 저장하지 않고 기록에서 더한다**(ADR-139 · [03 §6](docs/03-generation.md#6-호출-기록)). 사용량을 주지 않으면 비워 둔다. 결과 저장 실패나 시한 상실로 확인된 사용량을 버리지 않는다. → 비용을 맞출 근거가 사라지고, 저장한 합계는 기록과 어긋난다.
15. **LLM 은 도구를 쓰지 않고, 서버가 정한 순서대로 부른다 — 한 시도의 채팅 호출은 1번(+ 이어 쓰기)이다**(ADR-118 · [03 §1.1](docs/03-generation.md#11-서버가-정한-순서대로-부른다)). 숙련도는 숫자가 아니라 판정 지시로 넘긴다(ADR-031). → 호출 수 · 비용 · 시간을 미리 알 수 없어 크레딧 값과 시한이 깨진다.

**데이터 · 보안**

16. **개념 사전은 사용자마다 따로 둔다. 개념은 카드가 생길 때만 사전에 들어가고, 쓰기(같은 개념 판정 · 넣기)는 한 곳에서만 한다**(ADR-029 · ADR-048 · ADR-161 · [02 §6](docs/02-domain-data.md#6-개념)). 강의 · 로드맵 코스의 「다룰 개념」은 글로만 담고 사전과 잇지 않는다(ADR-138). → `concepts.name` 에 unique 가 없어 DB 가 유일성을 지켜 주지 않는다 — 경로가 둘이거나 같은 사람의 두 작업이 동시에 넣으면 같은 개념이 두 행이 된다(막는 방법은 TASK).
17. **「오늘」과 정해진 때는 `Asia/Seoul` 새벽 4시를 경계로 계산한다** — 서버 · DB 기본 타임존을 쓰지 않는다(ADR-017). 오늘 복습할 카드 · 스트릭의 채운 날 · 크레딧을 채우는 때(ADR-110 · ADR-175)가 같은 경계다. 일일 복습 개수 제한은 두지 않는다. → UTC 면 하루가 오전 9시에 바뀌어 복습 대상과 채우는 날이 한국 날짜와 어긋난다.
18. **`{id}` 로 찾은 리소스는 주인 확인 후 반환하고, 남의 것이면 `404`**([05 §1.3](docs/05-api.md#13-소유권--남의-것은-없는-것으로)). → 남의 코스 · 작업 · 카드가 보인다. `403` 은 존재 자체를 알려준다.
19. **사용자 소유 테이블을 만들면 지우기 · 탈퇴 범위([02 §7](docs/02-domain-data.md#7-지우기--탈퇴--함께-사라지는-범위))와 지우는 순서([02 §8.6](docs/02-domain-data.md#86-지우는-순서))에 넣는다.** 코스를 지우면 카드는 지우지 않고 상태만 「코스 지워짐」으로 바꾼다(ADR-165). 지울 때 그 결과의 작업은 상태와 상관없이 함께 지우고, 성공하지 않은 작업에 쓴 크레딧은 복구한다(ADR-140 · ADR-166). 호출 기록은 지우지 않고 작업 · 사람과의 연결만 끊는다(ADR-139). → 늦은 응답이 지운 결과를 되살리거나 탈퇴한 사람의 데이터가 남는다 — 테스트로 확인한다([07 §1](docs/07-testing.md#1-반드시-있어야-하는-시험)).
20. **사용자 API 응답 · 화면에 시스템 정보(토큰 · 비용 · 모델 이름 · 다시 시도 횟수 · 오류 code · 대기 순서 숫자 · 서비스 전체 상한까지 남은 양 · 다른 사람의 활동)를 싣지 않는다**(ADR-089 · [05 §1.4](docs/05-api.md#14-사용자-응답에-싣지-않는-것)). 크레딧은 「나」 읽기에서만 — 남은 크레딧과 다음에 채워지는 날(ADR-113). 운영자는 DB · 로그로 본다. → 사용자에겐 소음이고 다른 사용자의 활동량이 샌다.
21. **FSRS 간격을 직접 덮어쓰지 않는다 — 라이브러리 계산을 그대로 쓴다.** 학습 단계는 Anki 기본값이다(ADR-164). 숙련도의 떠올릴 확률도 라이브러리 계산을 그대로 쓴다(ADR-162). 학습 완료는 되돌리지 않고 강의마다 한 번만 반영한다 — 다시 와도 카드의 FSRS 상태 · 다음 볼 때 · 복습 기록을 초기화하지 않는다(ADR-012). → 숙련도 판정과 복습 일정이 조용히 틀어진다.
22. **프로세스 메모리에 공유 상태(카운터 · 캐시 · 잠금)를 새로 두지 않는다 — DB 에 둔다**(ADR-133). 정해진 때 도는 일은 서버가 여러 대여도 한 번만 일어나게 한다. → 서버를 늘리는 순간 상태가 쪼개져 상한 · 중복 방지가 조용히 깨진다.
23. **세션에는 사용자 id 만 둔다. 가입 · 차단됨은 요청마다 `users` 에서 읽는다**([05 §1.1](docs/05-api.md#11-인증--구글-로그인--쿠키-세션db-저장)). 가입 전에는 `users` 행을 만들지 않고 구글 신원을 세션에만 잠시 둔다(ADR-154 · ADR-193). → 세션에 상태를 넣으면 운영자가 차단해도 로그인 중인 사람에게 반영되지 않는다.
24. **엔티티는 생성 흐름마다 이름 있는 정적 팩토리 메서드로만 만든다(예: `User.join`).** public 생성자 · `@Builder` 를 두지 않는다 — JPA 용 기본 생성자만 `protected`. 처음 상태처럼 엔티티 스스로 정할 수 있는 규칙은 팩토리 안에 고정하고, 바깥 정보가 필요한 값은 서비스가 정해 인자로 넘긴다. 생성 · 수정 시각은 팩토리 인자로 받지 않는다 — 금지 28. 같은 타입 인자가 이어지면 팩토리가 채운 값을 getter 로 확인하는 테스트를 둔다. → 서비스마다 처음 상태를 채우면 TASK 마다 다르게 채워 잘못된 상태의 행이 생기고, 빌더는 필수 값을 빠뜨려도 컴파일된 뒤 INSERT 에서야 NOT NULL 로 터진다.

**API**

25. **성공 응답은 컨트롤러가 `ApiResponse` 로 감싸고, 오류는 `ApiException(ErrorCode)` 를 던진다. 오류 JSON 을 직접 쓰지 않는다** — 보안 핸들러 · 필터도 `common.api` 의 공통 오류 응답 경로(`ApiErrorResponses.write`)를 쓴다. 필터에서 `ApiException` 을 던지면 MVC 핸들러를 거치지 않아 컨테이너 ERROR 디스패치의 `500 INTERNAL_ERROR` 가 된다. 새 code 는 `ErrorCode` 에 넣고 [05 §1.2](docs/05-api.md#12-오류--묶음-이름과-서버가-정한-문구)의 묶음 — 화면이 버튼을 고르는 기준 — 에 맞춘다(ADR-145). 요청 본문은 `@Valid` 로 검증하고, 칸 제약을 새 종류로 쓰면(`@Min` · `@Pattern` 등) `FieldViolation.Reason` 에 `reason` 을 함께 더한다. 길이 상한은 DB 와 같은 값이다([02 §8.1](docs/02-domain-data.md#81-공통-규칙)). → 경로가 둘이면 같은 오류가 다른 code · 모양으로 나가 화면의 분기가 조용히 틀어진다. `reason` 이 없는 위반은 `INVALID_REQUEST` 로 나가 사용자가 어느 칸을 고칠지 모른다. 자동으로 감싸는 응답 advice 는 오류 · 헬스 · `204` 까지 감싼다. ArchUnit 이 컨트롤러 반환 타입과 `@Valid` 누락을 막는다.

**로그**

26. **로그는 평문 한 줄 + MDC 로 표준 출력에만 낸다. 비밀 · 토큰 · 쿠키 · 세션 ID · CSRF 토큰 · OAuth `code`/`state`/verifier · 이메일 · IP · 요청/응답 본문 · 사용자 입력 · 생성 원문 · 프롬프트 · 프로바이더 응답 원문을 남기지 않는다** — 회원은 내부 ID(`userId`)로만 남긴다. 요청 ID 와 접근 줄은 `common.logging` 의 필터 한 곳이 만들고, 다른 코드는 요청마다 로그를 따로 찍지 않는다. MDC 에 키를 넣은 작업(요청 · 작업)은 끝날 때 지운다. 4xx 는 접근 줄만 남기고, 처리되지 않은 예외만 `ERROR` + 스택이다. DB(호출 기록 · 작업)에 이미 남는 사실은 로그에 다시 쓰지 않는다. 반복 루프에서 같은 실패가 이어지면 스택은 첫 번째만 찍는다. 메트릭 태그에도 회원 ID · 요청 ID · 작업 ID · 원문을 넣지 않는다. → 로그는 서버에 14일 남고 탈퇴해도 지우지 않는다 — 원문이 들어가면 개인정보처리방침에 적은 범위를 넘는다. 스레드를 재사용하므로 MDC 를 지우지 않으면 다음 요청 · 작업의 줄에 앞 사람의 ID 가 붙는다. 예외 메시지 · 프레임워크 로그에는 입력값이 섞이기 쉽다(JSON 파싱 오류 · DB 오류 상세) — 입력을 받거나 예외를 만드는 새 경로는 표식 문자열을 넣은 테스트로 로그에 남지 않는지 확인한다. 마스킹(정규식으로 가리기)으로 대신하지 않는다 — 새 형식을 놓친다. 보관은 500MiB 까지인데 스택은 줄마다 저장 항목이라, 1초마다 반복되면 몇 시간 안에 상한을 채워 지난 14일치가 밀려난다.

**엔티티**

27. **같은 도메인의 부모는 `@ManyToOne(fetch = LAZY)` 단방향으로만 가리킨다. 다른 도메인의 엔티티는 ID 값(`Long userId`)으로 둔다. 부모 쪽 컬렉션(`@OneToMany`) · cascade · orphanRemoval 을 두지 않는다. FK 는 기본 삭제 동작(`NO ACTION`)으로 두고 자식부터 명시적으로 지운다** — 예외는 지워도 남기는 쪽의 연결 넷만 `ON DELETE SET NULL` 이다(ADR-156 · [02 §8.1](docs/02-domain-data.md#81-공통-규칙)). → `@ManyToOne` 의 기본값은 EAGER 라 `LAZY` 를 빠뜨리면 조용히 매번 같이 읽는다. 프록시는 트랜잭션 밖에서 부모 값을 꺼내면 `LazyInitializationException` 이다(금지 4 와 함께 지킨다). cascade 는 [02 §8.6](docs/02-domain-data.md#86-지우는-순서)의 지우는 순서를 건너뛰고, 컬렉션 교체는 Hibernate 가 INSERT 를 DELETE 보다 먼저 보내 순서 unique 와 부딪힌다. 다른 도메인 엔티티를 참조하면 도메인끼리 묶인다.
28. **모든 엔티티는 공통 상위 클래스(`AuditedEntity`)를 상속해 `created_at` · `updated_at` 을 갖고, JPA Auditing 이 `Clock` 빈으로 채운다. JPA 를 거치지 않는 갱신(벌크 JPQL · 네이티브 SQL)은 `updated_at` 을 SQL 에 직접 쓴다** — 문서 · 절차서에 적는 운영자 SQL(승인 · 거절 — ADR-060)은 `now()` 를 쓴다. → Auditing 은 엔티티 변경 감지 경로만 채워, 그 밖의 `UPDATE` 는 값이 조용히 낡는다. 그런 갱신을 만드는 코드는 `updated_at` 이 바뀌는지 테스트로 확인한다. ArchUnit 이 상속을 검사한다 — 규칙을 무르지 말고 엔티티를 고친다.

## 작업 방식

- **사전 기획은 MVP 범위와 주요 사용자 흐름 중심으로 마무리한다.** 테이블은 [02 §8](docs/02-domain-data.md#8-테이블)에 미리 설계해 두었다(ADR-152) — 바꿔야 하면 문서를 먼저 고친다. API 세부(경로 · 칸 이름 · 오류 code), 경합 처리 방법, 수치 설정은 관련 TASK를 시작할 때 Codex가 설계 · 문서화 · 검증한다. 문서 끝의 「아직 정하지 않은 값」은 그 TASK에서 해결할 항목이며 전체 개발 착수를 막는 조건이 아니다. 이미 확정한 제약은 유지하고, MVP 범위나 주요 사용자 동작을 바꾸는 결정은 사용자에게 확인한다. 통상적인 구현 선택마다 확인을 요청하거나 사전 기획 질문을 계속 늘리지 않는다.

- **바꾸면 깨지는 계약은 넓힐 수 있는 모양으로 두고, 후속 기능은 미리 만들지 않는다**(ADR-145). API 요청 · 응답 · 오류 형식과 DB 스키마를 정할 때 `docs/01-overview.md §6` 의 미루는 것 중 그 계약에 닿는 것이 들어온다고 가정하고, 키 · 값을 더하는 것만으로 담기는지 확인한다(객체 · 이름 있는 필드 · 받는 쪽의 모르는 값 무시). 담기지 않으면 지금 모양을 고친다. 그 기능이 쓸 필드 · 값 · 컬럼 · 검사 · 분기는 넣지 않는다(금지 5). 예: 크레딧 충전을 더하면 충전 몫과 기록 종류를 하나씩 더한다(ADR-131). → 화면(Vercel)과 API(EC2)는 따로 배포되어 모양 변경이 깨지는 변경이다. 반대로 쓰이지 않는 값을 미리 넣으면 근거 없이 복잡도만 는다.

- CRITICAL: 새 기능은 **테스트를 먼저 쓰고**, 그 테스트가 통과하는 구현을 쓴다(TDD). 작업을 검증 가능한 목표로 바꾸고 통과할 때까지 반복한다.
    훅이 강제한다(`scripts/tdd_guard.py` — Claude · Codex 공통). 짝 테스트 없이 구현 파일을 쓰면 막히고, 구현만 바꾸고 끝내면 한 번 되돌려진다. 짝 테스트는 `backend/src/main/java/…/Foo.java` → 같은 패키지의 `backend/src/test/java/…/Foo*Test.java`(통합 테스트는 `Foo*IntegrationTest.java`), `frontend/src/…/foo.tsx` → 같은 폴더의 `foo.test.tsx` 또는 `__tests__/foo.test.tsx` 다. interface · record · enum · 예외 · `@Entity` · 타입 전용 파일은 검사하지 않는다.
- **백엔드 테스트는 [`docs/TEST_GUIDE.md`](docs/TEST_GUIDE.md) 를 따른다**([ADR-179](docs/ADR.md)) — 컨트롤러 `@WebMvcTest` · 서비스 단위 + Fake · 레포지토리 `@RepositoryTest` · 통합 `@IntegrationTest`(DB 동작이 규칙인 서비스 포함). 이름은 `*Test` · `*IntegrationTest`(`IT` 약어 없음) · 영어 메서드 + 한국어 `@DisplayName`, 본문은 `// given` · `// when` · `// then`, 단언은 AssertJ, 데이터는 `{엔티티}Fixtures`. 테스트는 트랜잭션을 걸지 않고 정리기가 매번 DB 를 비운다. → 테스트 롤백은 지연 로딩 · flush 오류를 가리고, 클래스마다 설정을 더하면 컨텍스트가 클래스마다 새로 뜬다.
- **백엔드 Java 를 고친 뒤 `./backend/gradlew -p backend spotlessApply` 로 포맷하고 커밋한다**([CODE_STYLE §1](docs/CODE_STYLE.md) · ADR-184) — 줄 배치를 손으로 맞추지 않는다. 포매터 결과가 기준이고, CI 가 `spotlessCheck` · Checkstyle 로 검사한다. 네이버 설정 파일(`backend/config/naver/`)은 고치지 않는다.
- **Java enum 은 상수마다 한국어 Javadoc 한 줄(`/** … */`)로 그 값이 무엇인지 적는다** — 이름 · 뜻 · 언제는 문서의 값 표([02 §8](docs/02-domain-data.md#8-테이블) · [05 §1.2](docs/05-api.md#12-오류--묶음-이름과-서버가-정한-문구) · GLOSSARY)를 그대로 따르고, 표에 없는 값은 코드가 그 값을 쓰는 곳에서 확인한 사실만 적는다. → 코드 리뷰 · 다음 작업자가 값의 뜻을 찾으러 문서를 뒤지지 않는다. 지어낸 설명은 문서와 어긋난다.
- 커밋 메시지는 conventional commits(`feat:` · `fix:` · `docs:` · `refactor:` · `test:`).
- **`main` 은 PR 로만 바뀐다.** `main` 에서 커밋 · 병합하거나 `main` 으로 push 하지 않는다. GitHub 룰셋(PR 필수 · 필수 검사 `ci-ok` · 강제 push/삭제 금지 · 예외 없음)이 서버에서 막고, `.githooks/` 가 로컬에서 먼저 막는다. PR 병합 뒤 로컬 `main` 은 `git pull --ff-only` 로만 따라간다.
- 설계와 다르게 가야 하면 **코드보다 `docs/` 를 먼저 고친다.** 문서와 코드가 다르면 문서가 틀린 것으로 보고 묻는다. 결정이 바뀌면 ADR 을 먼저 고친다.
- **구현으로 사실이 확정되거나 바뀌면 같은 step 에서 문서에 반영한다** — 버전 · 경로 · 명령어 · 디렉터리 구조 · 「아직 정하지 않은 값」에서 정한 값 · "구현 · 검증은 아직 수행하지 않았다" 표기 등. 이 step 의 변경이 만든 사실만 고치고, 관련 없는 문서 정리는 하지 않는다. → 문서가 낡으면 다음 작업자가 틀린 문서를 기준으로 설계한다.
- 옛 설계로 쓴 이름 · 주석(커리큘럼 · 단계 · 허용 목록 등)은 그 코드를 고치는 TASK 에서 함께 고친다(ADR-146). 끝난 phase 의 step 파일(`phases/0-skeleton` ~ `3-curriculum-model`)은 옛 문서와 옛 ADR 번호를 가리킨다 — 지금 설계의 근거로 읽지 않는다.
- 실제 LLM API 를 부르는 테스트는 기본 실행에서 뺀다(비용). 스텁으로 돈다([07 §2](docs/07-testing.md#2-llm-스텁)).
- **MVP 는 공개 전 품질 점검을 통과해야 연다**(ADR-066) — 방식 · 기준 · 표본 수는 그 TASK 에서 정한다(ADR-067). 스텁 · 형식 검사 통과를 콘텐츠 품질 검증 완료로 쓰지 않는다([07 §3](docs/07-testing.md#3-공개-전-품질-점검)).
- `.env` · API 키를 읽거나 출력하지 않는다.
- `docs/PORTFOLIO.md`(로컬 전용 개인 기록)는 고치지 않는다 — 기록은 Claude 가 사용자 확인을 받아 남긴다.

## 명령어

```
docker compose up -d --build       # 로컬 Postgres(pgvector) + 서버 컨테이너(backend/Dockerfile · 8080) — 저장소 루트에서. 서버는 루트 .env 를 읽는다
docker compose up -d postgres       # DB 만 — 서버를 IDE · bootRun 으로 띄울 때(8080 이 겹치지 않게 서버 컨테이너는 띄우지 않는다)
cd backend && ./gradlew bootRun     # 개발 서버 (API + 워커) — 기동에 GOOGLE_CLIENT_ID · GOOGLE_CLIENT_SECRET 필요(없으면 기동 거부)
cd backend && ./gradlew test        # 백엔드 테스트 (Testcontainers — Docker 필요)
cd backend && ./gradlew build       # 백엔드 jar 생성 — 화면은 넣지 않는다
./backend/gradlew -p backend test   # 저장소 루트에서 같은 일 — step 의 AC · 리뷰어는 이 형태로 쓴다(cd 불가)
./backend/gradlew -p backend spotlessApply # 백엔드 Java 포맷(네이버 컨벤션) — 커밋 전에. 검사는 spotlessCheck · checkstyleMain · checkstyleTest
./backend/gradlew -p backend llmTest # 실제 OpenAI 짧은 호출 + 개념 유사도 실측(유료 · 기본 test 제외 · OPENAI_API_KEY 없거나 공백이면 건너뜀), 보고서 backend/build/reports/concept-similarity.txt
./backend/gradlew -p backend imageTest # 서버 이미지 빌드 후 기동 · 헬스 · 비루트 · SIGTERM 정상 종료 확인(Docker 필요 · 기본 test 제외). -PappImage=<이미지 이름>으로 이미 만든 이미지 검사
cd frontend && npm run dev   # 화면 개발 서버 (Vite — API 는 proxy 로 같은 출처처럼)
cd frontend && npm run build # 화면 빌드 (배포는 Vercel)
cd frontend && npm run test  # 화면 테스트 (Vitest)
cd frontend && npm run lint  # ESLint
git config core.hooksPath .githooks  # 클론마다 처음 한 번 — main 직접 커밋 · push 를 막는 훅
git config blame.ignoreRevsFile .git-blame-ignore-revs # 로컬 blame에서 일괄 스타일 변경 커밋을 건너뛴다
```
