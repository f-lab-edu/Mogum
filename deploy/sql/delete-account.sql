-- psql -v ON_ERROR_STOP=1 -v user_id=123 -f delete-account.sql
BEGIN;

-- 탈퇴 · 워커와 같은 순서: 모든 작업 행을 ID 순서로 먼저, 사용자 행은 그다음 잠근다.
SELECT id FROM generation_jobs
WHERE user_id = :'user_id'::bigint
ORDER BY id FOR UPDATE;

-- 상태와 관계없이 잠가 삭제 도중 차단 · 차단 풀기가 끼어들지 않게 한다.
-- 아래 쓰기는 모두 BLOCKED 조건으로 제한한다. ACTIVE는 화면에서 탈퇴한다.
SELECT id FROM users WHERE id = :'user_id'::bigint FOR UPDATE;

-- llm_calls는 지우지 않는다. 작업 · 사용자 FK의 ON DELETE SET NULL로 연결만 끊긴다.
DELETE FROM generation_jobs
WHERE user_id IN (SELECT id FROM users WHERE id = :'user_id'::bigint AND status = 'BLOCKED');

DELETE FROM reviews
WHERE card_id IN (
    SELECT id FROM cards
    WHERE user_id IN (SELECT id FROM users WHERE id = :'user_id'::bigint AND status = 'BLOCKED')
);

DELETE FROM card_concepts
WHERE card_id IN (
    SELECT id FROM cards
    WHERE user_id IN (SELECT id FROM users WHERE id = :'user_id'::bigint AND status = 'BLOCKED')
);

DELETE FROM cards
WHERE user_id IN (SELECT id FROM users WHERE id = :'user_id'::bigint AND status = 'BLOCKED');

DELETE FROM materials
WHERE lesson_id IN (
    SELECT l.id FROM lessons l JOIN courses c ON c.id = l.course_id
    WHERE c.user_id IN (SELECT id FROM users WHERE id = :'user_id'::bigint AND status = 'BLOCKED')
);

DELETE FROM lessons
WHERE course_id IN (
    SELECT id FROM courses
    WHERE user_id IN (SELECT id FROM users WHERE id = :'user_id'::bigint AND status = 'BLOCKED')
);

DELETE FROM courses
WHERE user_id IN (SELECT id FROM users WHERE id = :'user_id'::bigint AND status = 'BLOCKED');

DELETE FROM roadmaps
WHERE user_id IN (SELECT id FROM users WHERE id = :'user_id'::bigint AND status = 'BLOCKED');

DELETE FROM concepts
WHERE user_id IN (SELECT id FROM users WHERE id = :'user_id'::bigint AND status = 'BLOCKED');

DELETE FROM credit_entries
WHERE user_id IN (SELECT id FROM users WHERE id = :'user_id'::bigint AND status = 'BLOCKED');

-- 주인 색인은 String 사용자 ID다. 세션 속성은 기존 FK의 ON DELETE CASCADE로 함께 지워진다.
DELETE FROM spring_session
WHERE principal_name IN (
    SELECT id::text FROM users WHERE id = :'user_id'::bigint AND status = 'BLOCKED'
);

DELETE FROM users
WHERE id = :'user_id'::bigint AND status = 'BLOCKED';

COMMIT;
