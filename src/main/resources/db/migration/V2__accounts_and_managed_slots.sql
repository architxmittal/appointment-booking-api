CREATE TABLE app_user (
    id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    email varchar(254) NOT NULL UNIQUE,
    password_hash varchar(100) NOT NULL,
    role varchar(16) NOT NULL CHECK (role IN ('CUSTOMER', 'ADMIN')),
    created_at timestamptz NOT NULL DEFAULT statement_timestamp()
);

ALTER TABLE booking ADD COLUMN user_id uuid REFERENCES app_user(id);
CREATE INDEX booking_user_created_idx ON booking (user_id, created_at DESC);
