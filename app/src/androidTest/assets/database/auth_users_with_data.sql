-- Both confirmed users are included so this fixture can be loaded independently.
CREATE EXTENSION IF NOT EXISTS pgcrypto;

INSERT INTO auth.users (
    instance_id, id, aud, role, email, encrypted_password, email_confirmed_at,
    raw_app_meta_data, raw_user_meta_data, created_at, updated_at,
    confirmation_token, recovery_token, email_change_token_new, email_change,
    email_change_token_current, phone_change, phone_change_token, reauthentication_token,
    email_change_confirm_status, is_sso_user, is_anonymous
)
SELECT
    '00000000-0000-0000-0000-000000000000'::uuid, fixture.id,
    'authenticated', 'authenticated', fixture.email,
    crypt('Test-password-123!', gen_salt('bf')), now(),
    '{"provider":"email","providers":["email"]}'::jsonb, '{}'::jsonb, now(), now(),
    '', '', '', '', '', '', '', '', 0, false, false
FROM (VALUES
    ('00000000-0000-0000-0000-000000000001'::uuid, 'user1@test.example'),
    ('00000000-0000-0000-0000-000000000002'::uuid, 'user2@test.example')
) AS fixture(id, email);

INSERT INTO auth.identities (
    id, user_id, provider_id, identity_data, provider, last_sign_in_at, created_at, updated_at
)
SELECT
    gen_random_uuid(), id, id::text,
    jsonb_build_object('sub', id::text, 'email', email, 'email_verified', true, 'phone_verified', false),
    'email', now(), now(), now()
FROM auth.users;

INSERT INTO app."DEVICE" (id, name, firmware_version)
VALUES ('00000000-0000-0000-0000-000000000104', 'Shared test sensor', '1.0');

INSERT INTO app."EXERCISE_TEMPLATE" (
    id, user_id, name, description, sequence_json, created_at, updated_at
)
VALUES (
    '00000000-0000-0000-0000-000000000101',
    '00000000-0000-0000-0000-000000000001',
    'User one private template', 'Must disappear locally when another account signs in',
    '[]', 1700000000000, 1700000000000
);

INSERT INTO app."EXERCISE_TEMPLATE_DEVICE" (id, id_exercise_template, id_device)
VALUES (
    '00000000-0000-0000-0000-000000000105',
    '00000000-0000-0000-0000-000000000101',
    '00000000-0000-0000-0000-000000000104'
);

INSERT INTO app."EXERCISE" (
    id, user_id, template_id, name_snapshot, started_at, ended_at, status, created_at, updated_at
)
VALUES (
    '00000000-0000-0000-0000-000000000102',
    '00000000-0000-0000-0000-000000000001',
    '00000000-0000-0000-0000-000000000101',
    'User one private exercise', 1700000000000, 1700000001000, 'FINISHED',
    1700000000000, 1700000001000
);

INSERT INTO app."DATA" (id, exercise_id, charts, chart_settings, created_at, updated_at)
VALUES (
    '00000000-0000-0000-0000-000000000103',
    '00000000-0000-0000-0000-000000000102',
    '{}', NULL, 1700000000000, 1700000001000
);
