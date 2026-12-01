-- psql -v ON_ERROR_STOP=1 -v user_id=123 -f unblock-account.sql
UPDATE users
SET status = 'ACTIVE', updated_at = now()
WHERE id = :'user_id'::bigint AND status = 'BLOCKED';
