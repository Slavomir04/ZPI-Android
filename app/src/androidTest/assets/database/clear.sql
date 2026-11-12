-- Keep schemas, migrations and the test marker. DELETE emits row changes for live PowerSync.
DO $$
BEGIN
    IF current_database() <> 'zpi_test'
       OR NOT EXISTS (
           SELECT 1 FROM test_support.environment WHERE name = 'zpi-auth-integration'
       ) THEN
        RAISE EXCEPTION 'Refusing to clear a database without the isolated test marker';
    END IF;
END;
$$;

DELETE FROM app."DATA";
DELETE FROM app."EXERCISE";
DELETE FROM app."EXERCISE_TEMPLATE_DEVICE";
DELETE FROM app."EXERCISE_TEMPLATE";
DELETE FROM app."DEVICE";

-- User-owned identities, sessions, MFA and one-time tokens are removed by foreign-key cascades.
DELETE FROM auth.refresh_tokens;
DELETE FROM auth.users;
DELETE FROM auth.flow_state;
DELETE FROM auth.audit_log_entries;
