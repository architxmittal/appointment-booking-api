ALTER TABLE event_reservation ADD COLUMN seat_number integer;

WITH numbered_reservations AS (
    SELECT id, row_number() OVER (PARTITION BY event_id ORDER BY created_at, id)::integer AS seat_number
    FROM event_reservation
    WHERE status = 'CONFIRMED'
)
UPDATE event_reservation r
SET seat_number = n.seat_number
FROM numbered_reservations n
WHERE r.id = n.id;

ALTER TABLE event_reservation ADD CONSTRAINT event_reservation_seat_number_positive
    CHECK (seat_number IS NULL OR seat_number > 0);

CREATE UNIQUE INDEX event_one_active_reservation_per_seat
    ON event_reservation (event_id, seat_number)
    WHERE status = 'CONFIRMED' AND seat_number IS NOT NULL;
