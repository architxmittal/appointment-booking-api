CREATE TABLE appointment_slot (
    id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    starts_at timestamptz NOT NULL UNIQUE,
    ends_at timestamptz NOT NULL,
    CHECK (ends_at > starts_at)
);

CREATE TABLE booking (
    id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    slot_id uuid NOT NULL REFERENCES appointment_slot(id),
    customer_reference varchar(80) NOT NULL CHECK (length(trim(customer_reference)) > 0),
    status varchar(12) NOT NULL DEFAULT 'CONFIRMED',
    created_at timestamptz NOT NULL DEFAULT statement_timestamp(),
    cancelled_at timestamptz,
    CHECK (
        (status = 'CONFIRMED' AND cancelled_at IS NULL) OR
        (status = 'CANCELLED' AND cancelled_at IS NOT NULL AND cancelled_at >= created_at)
    )
);

CREATE UNIQUE INDEX booking_one_confirmed_per_slot
    ON booking (slot_id) WHERE status = 'CONFIRMED';
