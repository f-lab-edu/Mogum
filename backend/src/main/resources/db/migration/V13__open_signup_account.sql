-- Unknown states must stop the migration rather than silently activate an account.
DO $$
BEGIN
    IF EXISTS (SELECT 1 FROM users WHERE status NOT IN ('APPLIED', 'APPROVED', 'REJECTED')) THEN
        RAISE EXCEPTION 'Unsupported legacy user status';
    END IF;
END $$;

ALTER TABLE users
    DROP CONSTRAINT users_status_check,
    DROP CONSTRAINT users_approved_at_check,
    DROP CONSTRAINT users_credit_refill_at_check,
    DROP COLUMN approved_at,
    ADD COLUMN terms_agreed_at timestamptz,
    ADD COLUMN terms_version text;

-- Preserve existing schedules and fill only missing ones using the Seoul 04:00 boundary.
UPDATE users SET
    status = CASE WHEN status = 'REJECTED' THEN 'BLOCKED' ELSE 'ACTIVE' END,
    credit_refill_at = COALESCE(credit_refill_at,
        (((now() AT TIME ZONE 'Asia/Seoul' - interval '4 hours')::date + 7 + time '04:00') AT TIME ZONE 'Asia/Seoul')),
    updated_at = now();

ALTER TABLE users
    ALTER COLUMN credit_refill_at SET NOT NULL,
    ADD CONSTRAINT users_status_check CHECK (status IN ('ACTIVE', 'BLOCKED')),
    ADD CONSTRAINT users_terms_agreed_at_terms_version_check
        CHECK ((terms_agreed_at IS NULL) = (terms_version IS NULL)),
    ADD CONSTRAINT users_terms_version_not_blank CHECK (terms_version ~ '[^[:space:]]');
