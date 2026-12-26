ALTER TABLE tb_tasks
    ALTER COLUMN due_date TYPE TIMESTAMPTZ USING due_date AT TIME ZONE '${legacyZone}',
    ALTER COLUMN created_at TYPE TIMESTAMPTZ USING created_at AT TIME ZONE '${legacyZone}',
    ALTER COLUMN updated_at TYPE TIMESTAMPTZ USING updated_at AT TIME ZONE '${legacyZone}';

ALTER TABLE tb_users
    ALTER COLUMN created_at TYPE TIMESTAMPTZ USING created_at AT TIME ZONE '${legacyZone}';

ALTER TABLE tb_subtasks
    ALTER COLUMN created_at TYPE TIMESTAMPTZ USING created_at AT TIME ZONE '${legacyZone}';

ALTER TABLE tb_refresh_tokens
    ALTER COLUMN expiry_date TYPE TIMESTAMPTZ USING expiry_date AT TIME ZONE '${legacyZone}',
    ALTER COLUMN created_at TYPE TIMESTAMPTZ USING created_at AT TIME ZONE '${legacyZone}';
