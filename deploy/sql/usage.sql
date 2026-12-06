-- psql -v ON_ERROR_STOP=1 -f usage.sql
-- 상한은 `app.credit.service-monthly-limit`. 서버 설정 값에서 아래 전체 사용량을 빼면 남은 양이다.
-- 두 결과를 같은 스냅샷에서 읽는다. 한국 시간 1일 04시부터 다음 달 1일 04시 전까지 센다.
BEGIN TRANSACTION ISOLATION LEVEL REPEATABLE READ READ ONLY;

WITH month_start AS (
    SELECT date_trunc('month', now() AT TIME ZONE 'Asia/Seoul' - INTERVAL '4 hours')
        + INTERVAL '4 hours' AS local_start
), month_bounds AS (
    SELECT local_start AT TIME ZONE 'Asia/Seoul' AS starts_at,
        (local_start + INTERVAL '1 month') AT TIME ZONE 'Asia/Seoul' AS ends_at
    FROM month_start
)
SELECT coalesce(-sum(e.amount), 0) AS service_usage
FROM credit_entries e CROSS JOIN month_bounds b
WHERE e.type IN ('CONSUME', 'RESTORE')
    AND e.created_at >= b.starts_at AND e.created_at < b.ends_at;

WITH month_start AS (
    SELECT date_trunc('month', now() AT TIME ZONE 'Asia/Seoul' - INTERVAL '4 hours')
        + INTERVAL '4 hours' AS local_start
), month_bounds AS (
    SELECT local_start AT TIME ZONE 'Asia/Seoul' AS starts_at,
        (local_start + INTERVAL '1 month') AT TIME ZONE 'Asia/Seoul' AS ends_at
    FROM month_start
)
SELECT u.id AS user_id, u.status, -sum(e.amount) AS usage
FROM credit_entries e
JOIN users u ON u.id = e.user_id
CROSS JOIN month_bounds b
WHERE e.type IN ('CONSUME', 'RESTORE')
    AND e.created_at >= b.starts_at AND e.created_at < b.ends_at
GROUP BY u.id, u.status
ORDER BY usage DESC, u.id
LIMIT 20;

COMMIT;
