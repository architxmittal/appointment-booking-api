package dev.archit.booking;

import java.util.List;
import java.util.UUID;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.http.HttpStatus;

@RestController
@RequestMapping("/api/customer")
class CustomerController {
    record Reschedule(UUID slotId) {}
    record MyBooking(UUID id, UUID slotId, String customerReference, String status,
                     java.time.OffsetDateTime startsAt, java.time.OffsetDateTime createdAt,
                     java.time.OffsetDateTime cancelledAt) {}
    private final JdbcClient jdbc;
    private final AccountService accounts;
    private final BookingService bookings;
    CustomerController(JdbcClient jdbc, AccountService accounts, BookingService bookings) {
        this.jdbc = jdbc; this.accounts = accounts; this.bookings = bookings;
    }

    @GetMapping("/bookings")
    List<MyBooking> myBookings(Authentication auth) {
        UUID userId = accounts.findByEmail(auth.getName()).id();
        return jdbc.sql("SELECT b.id, b.slot_id, b.customer_reference, b.status, s.starts_at, b.created_at, b.cancelled_at FROM booking b JOIN appointment_slot s ON s.id=b.slot_id WHERE b.user_id = :userId ORDER BY s.starts_at DESC")
            .param("userId", userId).query((row, index) -> new MyBooking(
                row.getObject("id", UUID.class), row.getObject("slot_id", UUID.class), row.getString("customer_reference"),
                row.getString("status"), row.getObject("starts_at", java.time.OffsetDateTime.class),
                row.getObject("created_at", java.time.OffsetDateTime.class), row.getObject("cancelled_at", java.time.OffsetDateTime.class))).list();
    }

    @PostMapping("/bookings/{id}/cancel")
    BookingService.Booking cancel(@PathVariable UUID id, Authentication auth) {
        UUID userId = accounts.findByEmail(auth.getName()).id();
        boolean belongsToUser = jdbc.sql("SELECT EXISTS(SELECT 1 FROM booking WHERE id = :id AND user_id = :userId)")
            .param("id", id).param("userId", userId).query(Boolean.class).single();
        if (!belongsToUser) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Booking not found");
        return bookings.cancel(id);
    }

    @PostMapping("/bookings/{id}/reschedule")
    BookingService.Booking reschedule(@PathVariable UUID id, @RequestBody Reschedule request, Authentication auth) {
        if (request.slotId() == null) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Choose a new slot");
        return bookings.reschedule(id, accounts.findByEmail(auth.getName()).id(), request.slotId());
    }
}
