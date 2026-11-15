BEGIN TRANSACTION;

CREATE SCHEMA IF NOT EXISTS app;

CREATE TABLE app."DEVICE" (
    id               UUID NOT NULL PRIMARY KEY,
    name             TEXT NOT NULL,
    firmware_version TEXT NOT NULL,
    deleted_at       BIGINT
);

CREATE TABLE app."EXERCISE_TEMPLATE" (
    id              UUID NOT NULL PRIMARY KEY,
    user_id         UUID,
    name            TEXT NOT NULL,
    description     TEXT,
    min_app_version INTEGER,
    sequence_json   JSON NOT NULL DEFAULT '[]'::json,
    created_at      BIGINT NOT NULL,
    updated_at      BIGINT NOT NULL,
    deleted_at      BIGINT,

    FOREIGN KEY (user_id) REFERENCES auth.users (id)
        ON UPDATE NO ACTION ON DELETE CASCADE
);

CREATE TABLE app."EXERCISE_TEMPLATE_DEVICE" (
    id                   UUID NOT NULL DEFAULT gen_random_uuid() PRIMARY KEY,
    id_exercise_template UUID NOT NULL,
    id_device            UUID NOT NULL,

    CONSTRAINT template_device_pair_key UNIQUE (id_exercise_template, id_device),
    FOREIGN KEY (id_exercise_template) REFERENCES app."EXERCISE_TEMPLATE" (id)
        ON UPDATE NO ACTION ON DELETE CASCADE,
    FOREIGN KEY (id_device) REFERENCES app."DEVICE" (id)
        ON UPDATE NO ACTION ON DELETE CASCADE
);

CREATE TABLE app."EXERCISE" (
    id              UUID NOT NULL PRIMARY KEY,
    user_id         UUID NOT NUll,
    template_id     UUID NOT NULL,
    name_snapshot   TEXT NOT NULL,
    description     TEXT,
    result          JSON,
    started_at      BIGINT NOT NULL,
    ended_at        BIGINT,
    status          TEXT NOT NULL,
    created_at      BIGINT NOT NULL,
    updated_at      BIGINT NOT NULL,
    deleted_at      BIGINT,

    CONSTRAINT exercise_status_check CHECK (status IN ('CREATED', 'IN_PROGRESS', 'FINISHED', 'CANCELED')),
    CHECK (ended_at IS NULL OR ended_at >= started_at),
    FOREIGN KEY (template_id) REFERENCES app."EXERCISE_TEMPLATE" (id)
        ON UPDATE NO ACTION ON DELETE CASCADE,
    FOREIGN KEY (user_id) REFERENCES auth.users (id)
        ON UPDATE NO ACTION ON DELETE CASCADE
);

CREATE TABLE app."DATA" (
    id             UUID NOT NULL PRIMARY KEY,
    exercise_id    UUID NOT NULL UNIQUE,
    imu_samples    JSON NOT NULL, -- punkty wykresów serii (ExerciseCharts); nazwa historyczna (dawniej surowe próbki)
    chart_settings JSON,
    created_at     BIGINT NOT NULL,
    updated_at     BIGINT NOT NULL,

    FOREIGN KEY (exercise_id) REFERENCES app."EXERCISE" (id)
        ON UPDATE NO ACTION ON DELETE CASCADE
);

ALTER TABLE app."DEVICE" ENABLE ROW LEVEL SECURITY;
ALTER TABLE app."EXERCISE_TEMPLATE" ENABLE ROW LEVEL SECURITY;
ALTER TABLE app."EXERCISE_TEMPLATE_DEVICE" ENABLE ROW LEVEL SECURITY;
ALTER TABLE app."EXERCISE" ENABLE ROW LEVEL SECURITY;
ALTER TABLE app."DATA" ENABLE ROW LEVEL SECURITY;

ALTER TABLE app."DEVICE" REPLICA IDENTITY FULL;
ALTER TABLE app."EXERCISE_TEMPLATE" REPLICA IDENTITY FULL;
ALTER TABLE app."EXERCISE_TEMPLATE_DEVICE" REPLICA IDENTITY FULL;
ALTER TABLE app."EXERCISE" REPLICA IDENTITY FULL;
ALTER TABLE app."DATA" REPLICA IDENTITY FULL;

REVOKE ALL PRIVILEGES ON SCHEMA app
    FROM PUBLIC, anon, authenticated, service_role;
GRANT USAGE ON SCHEMA app TO authenticated, service_role;

REVOKE ALL PRIVILEGES ON TABLE
    app."DEVICE",
    app."EXERCISE_TEMPLATE",
    app."EXERCISE_TEMPLATE_DEVICE",
    app."EXERCISE",
    app."DATA"
    FROM PUBLIC, anon, authenticated, service_role;

GRANT SELECT ON TABLE app."DEVICE" TO authenticated;
GRANT SELECT, INSERT, UPDATE, DELETE ON TABLE
    app."EXERCISE_TEMPLATE",
    app."EXERCISE_TEMPLATE_DEVICE",
    app."EXERCISE",
    app."DATA"
    TO authenticated;

GRANT SELECT, INSERT, UPDATE, DELETE ON TABLE
    app."DEVICE",
    app."EXERCISE_TEMPLATE",
    app."EXERCISE_TEMPLATE_DEVICE",
    app."EXERCISE",
    app."DATA"
    TO service_role;

CREATE POLICY device_select_authenticated
    ON app."DEVICE" FOR SELECT TO authenticated
    USING ((SELECT auth.uid()) IS NOT NULL);

CREATE POLICY exercise_template_select_own
    ON app."EXERCISE_TEMPLATE" FOR SELECT TO authenticated
    USING (user_id IS NULL OR user_id = (SELECT auth.uid()));

CREATE POLICY exercise_template_insert_own
    ON app."EXERCISE_TEMPLATE" FOR INSERT TO authenticated
    WITH CHECK (user_id = (SELECT auth.uid()));

CREATE POLICY exercise_template_update_own
    ON app."EXERCISE_TEMPLATE" FOR UPDATE TO authenticated
    USING (user_id = (SELECT auth.uid()))
    WITH CHECK (user_id = (SELECT auth.uid()));

CREATE POLICY exercise_template_delete_own
    ON app."EXERCISE_TEMPLATE" FOR DELETE TO authenticated
    USING (user_id = (SELECT auth.uid()));

CREATE POLICY exercise_template_device_select_own
    ON app."EXERCISE_TEMPLATE_DEVICE" FOR SELECT TO authenticated
    USING (EXISTS (
        SELECT 1 FROM app."EXERCISE_TEMPLATE" AS template
        WHERE template.id = "EXERCISE_TEMPLATE_DEVICE".id_exercise_template
          AND (template.user_id IS NULL OR template.user_id = (SELECT auth.uid()))
    ));

CREATE POLICY exercise_template_device_insert_own
    ON app."EXERCISE_TEMPLATE_DEVICE" FOR INSERT TO authenticated
    WITH CHECK (EXISTS (
        SELECT 1 FROM app."EXERCISE_TEMPLATE" AS template
        WHERE template.id = "EXERCISE_TEMPLATE_DEVICE".id_exercise_template
          AND template.user_id = (SELECT auth.uid())
    ));

CREATE POLICY exercise_template_device_update_own
    ON app."EXERCISE_TEMPLATE_DEVICE" FOR UPDATE TO authenticated
    USING (EXISTS (
        SELECT 1 FROM app."EXERCISE_TEMPLATE" AS template
        WHERE template.id = "EXERCISE_TEMPLATE_DEVICE".id_exercise_template
          AND template.user_id = (SELECT auth.uid())
    ))
    WITH CHECK (EXISTS (
        SELECT 1 FROM app."EXERCISE_TEMPLATE" AS template
        WHERE template.id = "EXERCISE_TEMPLATE_DEVICE".id_exercise_template
          AND template.user_id = (SELECT auth.uid())
    ));

CREATE POLICY exercise_template_device_delete_own
    ON app."EXERCISE_TEMPLATE_DEVICE" FOR DELETE TO authenticated
    USING (EXISTS (
        SELECT 1 FROM app."EXERCISE_TEMPLATE" AS template
        WHERE template.id = "EXERCISE_TEMPLATE_DEVICE".id_exercise_template
          AND template.user_id = (SELECT auth.uid())
    ));

CREATE POLICY exercise_select_own
    ON app."EXERCISE" FOR SELECT TO authenticated
    USING (user_id = (SELECT auth.uid()) AND EXISTS (
        SELECT 1 FROM app."EXERCISE_TEMPLATE" AS template
        WHERE template.id = "EXERCISE".template_id
          AND template.user_id = (SELECT auth.uid())
    ));

CREATE POLICY exercise_insert_own
    ON app."EXERCISE" FOR INSERT TO authenticated
    WITH CHECK (user_id = (SELECT auth.uid()) AND EXISTS (
        SELECT 1 FROM app."EXERCISE_TEMPLATE" AS template
        WHERE template.id = "EXERCISE".template_id
          AND template.user_id = (SELECT auth.uid())
    ));

CREATE POLICY exercise_update_own
    ON app."EXERCISE" FOR UPDATE TO authenticated
    USING (user_id = (SELECT auth.uid()) AND EXISTS (
        SELECT 1 FROM app."EXERCISE_TEMPLATE" AS template
        WHERE template.id = "EXERCISE".template_id
          AND template.user_id = (SELECT auth.uid())
    ))
    WITH CHECK (user_id = (SELECT auth.uid()) AND EXISTS (
        SELECT 1 FROM app."EXERCISE_TEMPLATE" AS template
        WHERE template.id = "EXERCISE".template_id
          AND template.user_id = (SELECT auth.uid())
    ));

CREATE POLICY exercise_delete_own
    ON app."EXERCISE" FOR DELETE TO authenticated
    USING (user_id = (SELECT auth.uid()) AND EXISTS (
        SELECT 1 FROM app."EXERCISE_TEMPLATE" AS template
        WHERE template.id = "EXERCISE".template_id
          AND template.user_id = (SELECT auth.uid())
    ));

CREATE POLICY data_select_own
    ON app."DATA" FOR SELECT TO authenticated
    USING (EXISTS (
        SELECT 1
        FROM app."EXERCISE" AS exercise
        JOIN app."EXERCISE_TEMPLATE" AS template ON template.id = exercise.template_id
        WHERE exercise.id = "DATA".exercise_id
          AND exercise.user_id = (SELECT auth.uid())
          AND template.user_id = (SELECT auth.uid())
    ));

CREATE POLICY data_insert_own
    ON app."DATA" FOR INSERT TO authenticated
    WITH CHECK (EXISTS (
        SELECT 1
        FROM app."EXERCISE" AS exercise
        JOIN app."EXERCISE_TEMPLATE" AS template ON template.id = exercise.template_id
        WHERE exercise.id = "DATA".exercise_id
          AND exercise.user_id = (SELECT auth.uid())
          AND template.user_id = (SELECT auth.uid())
    ));

CREATE POLICY data_update_own
    ON app."DATA" FOR UPDATE TO authenticated
    USING (EXISTS (
        SELECT 1
        FROM app."EXERCISE" AS exercise
        JOIN app."EXERCISE_TEMPLATE" AS template ON template.id = exercise.template_id
        WHERE exercise.id = "DATA".exercise_id
          AND exercise.user_id = (SELECT auth.uid())
          AND template.user_id = (SELECT auth.uid())
    ))
    WITH CHECK (EXISTS (
        SELECT 1
        FROM app."EXERCISE" AS exercise
        JOIN app."EXERCISE_TEMPLATE" AS template ON template.id = exercise.template_id
        WHERE exercise.id = "DATA".exercise_id
          AND exercise.user_id = (SELECT auth.uid())
          AND template.user_id = (SELECT auth.uid())
    ));

CREATE POLICY data_delete_own
    ON app."DATA" FOR DELETE TO authenticated
    USING (EXISTS (
        SELECT 1
        FROM app."EXERCISE" AS exercise
        JOIN app."EXERCISE_TEMPLATE" AS template ON template.id = exercise.template_id
        WHERE exercise.id = "DATA".exercise_id
          AND exercise.user_id = (SELECT auth.uid())
          AND template.user_id = (SELECT auth.uid())
    ));

GRANT USAGE ON SCHEMA app TO powersync_user;
GRANT SELECT ON TABLE
    app."DEVICE", app."EXERCISE_TEMPLATE", app."EXERCISE_TEMPLATE_DEVICE", app."EXERCISE", app."DATA"
    TO powersync_user;

CREATE PUBLICATION powersync FOR TABLE
    app."DEVICE", app."EXERCISE_TEMPLATE", app."EXERCISE_TEMPLATE_DEVICE", app."EXERCISE", app."DATA";

COMMIT;
