# Step 6: delete-navigation-race

## 읽어야 할 파일

먼저 아래 파일들을 읽고 프로젝트의 아키텍처와 설계 의도를 파악하라:

- `docs/06-screens.md` §7 · §8(코스 · 로드맵 지우기 — 지우면 코스 탭 · 로드맵 탭으로 간다)
- `docs/UI_GUIDE.md` §9 의 `useCourseDeletion` 문단 · §10 의 `useRoadmapDeletion` 문단
- `AGENTS.md` 작업 방식(TDD 짝 규칙 · 화면 테스트)
- `frontend/src/api/useCourse.ts` · `useCourse.test.tsx` · `frontend/src/api/useRoadmap.ts` · `useRoadmap.test.tsx` · `frontend/src/api/queryKeys.ts`
- `frontend/src/pages/CoursePage.tsx` · `CoursePage.test.tsx` · `frontend/src/pages/RoadmapPage.tsx` · `RoadmapPage.test.tsx`
- `frontend/src/App.test.tsx` 의 「실제 라우터에서 $trigger 성공은 $tab 탭으로 가고 지운 결과를 다시 읽지 않는다」

이전 step에서 만들어진 코드를 꼼꼼히 읽고, 설계 의도를 이해한 뒤 작업하라.

## 배경

PR #46 의 CI 에서 `App.test.tsx` 의 「…코스 지우기 성공은 코스 탭으로 가고 지운 결과를 다시 읽지 않는다」가 한 번 실패했다 — 지운 코스의 `GET` 이 1번이어야 하는데 2번이었다. 로컬에서는 21번 돌려 모두 통과했다(느린 환경에서만 나는 타이밍 문제).

원인으로 보이는 곳: `useCourseDeletion` 의 `onSuccess` 가 그 코스의 상세 캐시를 `removeQueries` 로 지울 때, 코스 화면은 아직 마운트되어 그 쿼리를 보고 있다. 코스 탭으로 가는 `navigate` 는 훅의 `onSuccess`(취소 · 제거 · 무효화를 `await`)가 끝난 뒤 `CoursePage` 의 `mutate(…, { onSuccess })` 에서 일어난다. 그 사이에 화면이 한 번 다시 그려지면 관찰 중인 쿼리가 다시 만들어져 **지운 코스를 다시 읽는다** — 실제 앱에서는 지운 코스에 404 요청이 나간다. `useRoadmapDeletion` 과 `RoadmapPage` 도 같은 짜임이다.

## 작업

- **지운 결과를 화면이 보고 있는 동안 그 캐시를 지우지 않는다** — 코스 · 로드맵 지우기 성공 뒤 지운 대상(로드맵이면 그 모든 코스 포함)의 상세 `GET` 이 렌더 타이밍과 상관없이 다시 나가지 않게 한다. 방법은 고르되(예: 목록 탭으로 먼저 `replace` 이동한 뒤 캐시를 정리 · 화면을 떠난 다음 제거 · 관찰자가 다시 읽지 않게 막기), 고른 방법과 이유를 summary 에 적는다.
- 지금 지키는 것은 그대로 — 성공하면 목록 탭으로 `replace` 이동 · 진행 중 읽기 취소 · 목록 · 홈 캐시는 `refetchType: 'none'` 으로 무효화 · 자동 재시도 없음 · 같은 순간의 중복 제출 막기 · 실패 안내. 지운 대상의 상세 캐시는 결국 남지 않는다.
- 로드맵 지우기도 같은 방식으로 맞춘다.

### 시험

- **이 경쟁을 결정적으로 재현하는 시험을 먼저 쓴다** — 지우기 성공과 목록 탭 이동 사이에 화면이 한 번 다시 그려지는 경우(예: 훅의 정리 단계에서 렌더를 끼워 넣거나, 이동을 늦추는 대역)를 만들어 지금 코드에서는 상세 `GET` 이 2번이 되어 실패하는 것을 확인한 뒤 고친다. 코스 · 로드맵 둘 다. 시험 위치는 TDD 짝 규칙대로(`useCourse.test.tsx` · `useRoadmap.test.tsx` 또는 `CoursePage.test.tsx` · `RoadmapPage.test.tsx`).
- `App.test.tsx` 의 위 시험은 그대로 통과해야 한다 — 단언을 느슨하게 바꾸지 마라.
- 같은 시험을 여러 번 돌려 흔들리지 않는지 본다: `npm --prefix frontend run test -- src/App.test.tsx` 를 5번 이상.

### 문서 — 구현으로 확정된 사실만

- `docs/UI_GUIDE.md` §9 · §10 의 `useCourseDeletion` · `useRoadmapDeletion` 문단 — 정리와 이동의 순서를 바뀐 사실로 고친다.

## Acceptance Criteria

```bash
npm --prefix frontend run test
npm --prefix frontend run lint
npm --prefix frontend run build
```

## 검증 절차

1. 위 AC 커맨드를 실행한다.
2. 아키텍처 체크리스트를 확인한다:
   - 06 §7 · §8 의 동작(지우면 목록 탭으로)이 그대로인가? 새 결정적 시험이 고치기 전 코드에서 실패하는 것을 확인했는가(summary 에 적는다)?
   - `AGENTS.md` 작업 방식(TDD)을 위반하지 않았는가?
3. 결과에 따라 `phases/13-open-signup/index.json`의 해당 step을 업데이트한다:
   - 성공 → `"status": "completed"`, `"summary": "산출물 한 줄 요약"` — 고른 방법 · 이유 · 고치기 전 실패를 확인한 방법을 담는다
   - 수정 3회 시도 후에도 실패 → `"status": "error"`, `"error_message": "구체적 에러 내용"`
   - 사용자 개입 필요 → `"status": "blocked"`, `"blocked_reason": "구체적 사유"` 후 즉시 중단

## 금지사항

- `backend/` 를 바꾸지 마라. 이유: 화면의 캐시 · 이동 순서만의 문제다.
- 시험의 기대 횟수를 늘리거나 `waitFor` 시간 · 재시도로 실패를 덮지 마라. 이유: 지운 코스를 다시 읽는 실제 동작을 고치는 것이 목적이다.
- 지우기 확인 문구 · 버튼 · 화면 구성을 바꾸지 마라. 이유: 06 §7 · §8 이 정했다.
- 커밋하지 마라. 이유: Claude 리뷰가 승인한 뒤 하네스가 커밋한다.
- 기존 테스트를 깨뜨리지 마라.
