-- psql -v ON_ERROR_STOP=1 -v email=someone@example.com -f find-account.sql
SELECT id, status, created_at
FROM users
WHERE email = :'email'
ORDER BY id;
