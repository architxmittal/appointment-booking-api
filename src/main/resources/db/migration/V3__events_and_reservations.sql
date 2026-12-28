ALTER TABLE app_user DROP CONSTRAINT app_user_role_check;
UPDATE app_user SET role = CASE role WHEN 'CUSTOMER' THEN 'AUDIENCE' WHEN 'ADMIN' THEN 'HOST' ELSE role END;
ALTER TABLE app_user ADD CONSTRAINT app_user_role_check CHECK (role IN ('HOST', 'AUDIENCE'));

CREATE TABLE event_listing (
    id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    host_user_id uuid NOT NULL REFERENCES app_user(id),
    title varchar(140) NOT NULL CHECK (length(trim(title)) > 0),
    description varchar(3000) NOT NULL DEFAULT '',
    venue varchar(220) NOT NULL CHECK (length(trim(venue)) > 0),
    starts_at timestamptz NOT NULL,
    ends_at timestamptz NOT NULL,
    capacity integer NOT NULL CHECK (capacity > 0),
    status varchar(16) NOT NULL DEFAULT 'PUBLISHED' CHECK (status IN ('PUBLISHED', 'CANCELLED')),
    created_at timestamptz NOT NULL DEFAULT statement_timestamp(),
    CHECK (ends_at > starts_at)
);

CREATE INDEX event_listing_public_date_idx ON event_listing (starts_at) WHERE status = 'PUBLISHED';
CREATE INDEX event_listing_host_date_idx ON event_listing (host_user_id, starts_at DESC);

CREATE TABLE event_reservation (
    id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    event_id uuid NOT NULL REFERENCES event_listing(id),
    audience_user_id uuid NOT NULL REFERENCES app_user(id),
    status varchar(16) NOT NULL DEFAULT 'CONFIRMED' CHECK (status IN ('CONFIRMED', 'CANCELLED')),
    created_at timestamptz NOT NULL DEFAULT statement_timestamp(),
    cancelled_at timestamptz,
    CHECK ((status = 'CONFIRMED' AND cancelled_at IS NULL) OR
           (status = 'CANCELLED' AND cancelled_at IS NOT NULL AND cancelled_at >= created_at))
);

CREATE UNIQUE INDEX event_one_active_reservation_per_audience
    ON event_reservation (event_id, audience_user_id) WHERE status = 'CONFIRMED';
CREATE INDEX event_reservation_audience_date_idx ON event_reservation (audience_user_id, created_at DESC);
CREATE INDEX event_reservation_event_date_idx ON event_reservation (event_id, created_at DESC);
