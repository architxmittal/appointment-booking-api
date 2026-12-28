package dev.archit.booking;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
class BookingService {
    record Slot(UUID id, OffsetDateTime startsAt, OffsetDateTime endsAt) {}

    record Booking(UUID id, UUID slotId, String customerReference, String status,
                   OffsetDateTime createdAt, OffsetDateTime cancelledAt) {}

    private static final RowMapper<Booking> BOOKING_ROW = (row, index) -> new Booking(
        row.getObject("id", UUID.class), row.getObject("slot_id", UUID.class),
        row.getString("customer_reference"), row.getString("status"),
        row.getObject("created_at", OffsetDateTime.class),
        row.getObject("cancelled_at", OffsetDateTime.class)
    );

    private final JdbcClient jdbc;

    BookingService(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    List<Slot> available(OffsetDateTime from, OffsetDateTime to) {
        return jdbc.sql("""
            SELECT s.id, s.starts_at, s.ends_at FROM appointment_slot s
            WHERE s.starts_at >= :from AND s.starts_at < :to
              AND s.starts_at > statement_timestamp()
              AND NOT EXISTS (
                  SELECT 1 FROM booking b WHERE b.slot_id = s.id AND b.status = 'CONFIRMED'
              )
            ORDER BY s.starts_at
            """)
            .param("from", from).param("to", to)
            .query((row, index) -> new Slot(row.getObject("id", UUID.class),
                row.getObject("starts_at", OffsetDateTime.class), row.getObject("ends_at", OffsetDateTime.class)))
            .list();
    }

    @Transactional
    public Booking reserve(UUID slotId, String customerReference, UUID userId) {
        // PostgreSQL handles this specific partial-index conflict inside the INSERT.
        // Other database errors propagate and roll back the request.
        return jdbc.sql("""
            INSERT INTO booking (slot_id, customer_reference, user_id)
            SELECT id, :customerReference, :userId FROM appointment_slot
            WHERE id = :slotId AND starts_at > statement_timestamp()
            ON CONFLICT (slot_id) WHERE status = 'CONFIRMED' DO NOTHING
            RETURNING id, slot_id, customer_reference, status, created_at, cancelled_at
            """)
            .param("slotId", slotId).param("customerReference", customerReference).param("userId", userId)
            .query(BOOKING_ROW).optional()
            .orElseThrow(() -> unavailable(slotId));
    }

    private ResponseStatusException unavailable(UUID slotId) {
        boolean started = jdbc.sql("""
            SELECT starts_at <= statement_timestamp() FROM appointment_slot WHERE id = :slotId
            """)
            .param("slotId", slotId).query(Boolean.class).optional()
            .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Slot not found"));
        return new ResponseStatusException(HttpStatus.CONFLICT,
            started ? "Slot has already started" : "Slot already has a confirmed booking");
    }

    @Transactional
    public Booking cancel(UUID bookingId) {
        return jdbc.sql("""
            UPDATE booking SET status = 'CANCELLED', cancelled_at = clock_timestamp()
            WHERE id = :bookingId AND status = 'CONFIRMED'
            RETURNING id, slot_id, customer_reference, status, created_at, cancelled_at
            """)
            .param("bookingId", bookingId).query(BOOKING_ROW).optional()
            .orElseGet(() -> jdbc.sql("""
                SELECT id, slot_id, customer_reference, status, created_at, cancelled_at
                FROM booking WHERE id = :bookingId
                """)
                .param("bookingId", bookingId).query(BOOKING_ROW).optional()
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Booking not found")));
    }

    @Transactional
    public Booking reschedule(UUID bookingId, UUID userId, UUID newSlotId) {
        Booking previous = jdbc.sql("UPDATE booking SET status='CANCELLED', cancelled_at=clock_timestamp() WHERE id=:id AND user_id=:userId AND status='CONFIRMED' RETURNING id, slot_id, customer_reference, status, created_at, cancelled_at")
            .param("id", bookingId).param("userId", userId).query(BOOKING_ROW).optional()
            .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Confirmed booking not found"));
        return jdbc.sql("INSERT INTO booking (slot_id, customer_reference, user_id) SELECT id, :reference, :userId FROM appointment_slot WHERE id=:slotId AND starts_at>statement_timestamp() ON CONFLICT (slot_id) WHERE status='CONFIRMED' DO NOTHING RETURNING id, slot_id, customer_reference, status, created_at, cancelled_at")
            .param("reference", previous.customerReference()).param("userId", userId).param("slotId", newSlotId)
            .query(BOOKING_ROW).optional().orElseThrow(() -> unavailable(newSlotId));
    }
}
