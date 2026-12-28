package dev.archit.booking;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

@RestController
class EventController {
    record EventInput(@NotBlank @Size(max=140) String title,
                      @Size(max=3000) String description,
                      @NotBlank @Size(max=220) String venue,
                      @NotNull OffsetDateTime startsAt, @NotNull OffsetDateTime endsAt,
                      @Min(1) int capacity) {}
    private final AccountService accounts;
    private final EventService events;
    EventController(AccountService accounts, EventService events) { this.accounts = accounts; this.events = events; }

    @GetMapping("/api/events") List<EventService.Event> publicEvents() { return events.publicEvents(); }

    @GetMapping("/api/events/{id}/seats")
    List<EventService.Seat> seats(@PathVariable UUID id) { return events.seats(id); }

    @GetMapping("/api/host/events")
    List<EventService.Event> hostEvents(Authentication auth) { return events.hostEvents(accounts.findByEmail(auth.getName()).id()); }

    @PostMapping("/api/host/events") @ResponseStatus(HttpStatus.CREATED)
    EventService.Event create(@Valid @RequestBody EventInput input, Authentication auth) {
        return events.save(accounts.findByEmail(auth.getName()).id(), null, input.title(), input.description(), input.venue(), input.startsAt(), input.endsAt(), input.capacity());
    }

    @PutMapping("/api/host/events/{id}")
    EventService.Event update(@PathVariable UUID id, @Valid @RequestBody EventInput input, Authentication auth) {
        return events.save(accounts.findByEmail(auth.getName()).id(), id, input.title(), input.description(), input.venue(), input.startsAt(), input.endsAt(), input.capacity());
    }

    @DeleteMapping("/api/host/events/{id}") @ResponseStatus(HttpStatus.NO_CONTENT)
    void cancel(@PathVariable UUID id, Authentication auth) { events.cancelEvent(accounts.findByEmail(auth.getName()).id(), id); }

    @GetMapping("/api/host/events/{id}/reservations")
    List<EventService.Reservation> hostReservations(@PathVariable UUID id, Authentication auth) {
        return events.hostReservations(accounts.findByEmail(auth.getName()).id(), id);
    }

    @GetMapping("/api/audience/reservations")
    List<EventService.Reservation> audienceReservations(Authentication auth) {
        return events.audienceReservations(accounts.findByEmail(auth.getName()).id());
    }

    @PostMapping("/api/audience/events/{id}/reservations") @ResponseStatus(HttpStatus.CREATED)
    EventService.Reservation reserve(@PathVariable UUID id, @RequestParam(required=false) Integer seatNumber, Authentication auth) {
        return events.reserve(accounts.findByEmail(auth.getName()).id(), id, seatNumber);
    }

    @DeleteMapping("/api/audience/reservations/{id}") @ResponseStatus(HttpStatus.NO_CONTENT)
    void cancelReservation(@PathVariable UUID id, Authentication auth) {
        events.cancelReservation(accounts.findByEmail(auth.getName()).id(), id);
    }
}
