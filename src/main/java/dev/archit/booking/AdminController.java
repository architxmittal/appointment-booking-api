package dev.archit.booking;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/admin")
class AdminController {
    record SlotInput(@NotNull OffsetDateTime startsAt, @NotNull OffsetDateTime endsAt) {}
    record Slot(UUID id, OffsetDateTime startsAt, OffsetDateTime endsAt, boolean booked) {}
    record BookingRow(UUID id, UUID slotId, String email, String customerReference, String status,
                      OffsetDateTime startsAt, OffsetDateTime createdAt) {}
    private final JdbcClient jdbc;
    private final BookingService bookingService;
    AdminController(JdbcClient jdbc, BookingService bookingService) { this.jdbc = jdbc; this.bookingService = bookingService; }

    @GetMapping("/slots")
    List<Slot> slots() {
        return jdbc.sql("SELECT s.id, s.starts_at, s.ends_at, EXISTS(SELECT 1 FROM booking b WHERE b.slot_id=s.id AND b.status='CONFIRMED') AS booked FROM appointment_slot s ORDER BY s.starts_at")
            .query((row, index) -> new Slot(row.getObject("id", UUID.class), row.getObject("starts_at", OffsetDateTime.class),
                row.getObject("ends_at", OffsetDateTime.class), row.getBoolean("booked"))).list();
    }

    @PostMapping("/slots") @ResponseStatus(HttpStatus.CREATED)
    Slot create(@Valid @RequestBody SlotInput input) {
        if (!input.startsAt().isAfter(OffsetDateTime.now()) || !input.endsAt().isAfter(input.startsAt()))
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Choose a future start and a later end");
        return jdbc.sql("INSERT INTO appointment_slot(starts_at, ends_at) VALUES (:start, :end) RETURNING id, starts_at, ends_at, false AS booked")
            .param("start", input.startsAt()).param("end", input.endsAt())
            .query((row, index) -> new Slot(row.getObject("id", UUID.class), row.getObject("starts_at", OffsetDateTime.class), row.getObject("ends_at", OffsetDateTime.class), false)).single();
    }

    @PutMapping("/slots/{id}")
    Slot update(@PathVariable UUID id, @Valid @RequestBody SlotInput input) {
        if (!input.startsAt().isAfter(OffsetDateTime.now()) || !input.endsAt().isAfter(input.startsAt()))
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Choose a future start and a later end");
        return jdbc.sql("UPDATE appointment_slot SET starts_at=:start, ends_at=:end WHERE id=:id AND NOT EXISTS (SELECT 1 FROM booking WHERE slot_id=:id AND status='CONFIRMED') RETURNING id, starts_at, ends_at, false AS booked")
            .param("start", input.startsAt()).param("end", input.endsAt())
            .param("id", id).query((row, index) -> new Slot(row.getObject("id", UUID.class), row.getObject("starts_at", OffsetDateTime.class), row.getObject("ends_at", OffsetDateTime.class), false)).optional()
            .orElseThrow(() -> new ResponseStatusException(HttpStatus.CONFLICT, "Slot is booked or does not exist"));
    }

    @DeleteMapping("/slots/{id}") @ResponseStatus(HttpStatus.NO_CONTENT)
    void delete(@PathVariable UUID id) {
        int removed = jdbc.sql("DELETE FROM appointment_slot WHERE id=:id AND NOT EXISTS (SELECT 1 FROM booking WHERE slot_id=:id)")
            .param("id", id).update();
        if (removed == 0) throw new ResponseStatusException(HttpStatus.CONFLICT, "Slot has booking history or does not exist");
    }

    @GetMapping("/bookings")
    List<BookingRow> allBookings() {
        return jdbc.sql("SELECT b.id, b.slot_id, COALESCE(u.email, 'legacy demo booking') AS email, b.customer_reference, b.status, s.starts_at, b.created_at FROM booking b LEFT JOIN app_user u ON u.id=b.user_id JOIN appointment_slot s ON s.id=b.slot_id ORDER BY s.starts_at DESC")
            .query((row, index) -> new BookingRow(row.getObject("id", UUID.class), row.getObject("slot_id", UUID.class), row.getString("email"), row.getString("customer_reference"), row.getString("status"), row.getObject("starts_at", OffsetDateTime.class), row.getObject("created_at", OffsetDateTime.class))).list();
    }

    @PostMapping("/bookings/{id}/cancel")
    BookingService.Booking cancelBooking(@PathVariable UUID id) { return bookingService.cancel(id); }
}
