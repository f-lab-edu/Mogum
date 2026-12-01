-- 서비스 전체 월 합은 사용자 구분 없이 CONSUME · RESTORE의 created_at 범위를 읽는다.
-- PostgreSQL 17 · 24만 행 · 한 달 7,392행 EXPLAIN (ANALYZE, BUFFERS) 비교:
-- 기존 색인은 Parallel Seq Scan(2,475 buffers), 전체 created_at 색인은 Index Scan(132 buffers),
-- 아래 부분/포함 색인은 Index Only Scan(32 buffers, Heap Fetches 0)을 사용했다(VACUUM ANALYZE 후).
-- REFILL을 제외하고 amount를 포함해 집계의 heap 읽기를 줄인다. 최신 행은 visibility map에 따라 heap도 읽는다.
CREATE INDEX credit_entries_created_at_idx ON credit_entries(created_at) INCLUDE (amount)
    WHERE type IN ('CONSUME', 'RESTORE');
