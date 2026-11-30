-- psql -v ON_ERROR_STOP=1 -v user_id=123 -f block-account.sql
UPDATE users
SET status = 'BLOCKED', updated_at = now()
WHERE id = :'user_id'::bigint AND status = 'ACTIVE';
