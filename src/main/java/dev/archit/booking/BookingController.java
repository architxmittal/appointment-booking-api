package dev.archit.booking;

import java.time.Duration;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api")
class BookingController {
    record CreateBooking(@NotNull UUID slotId,
                         @NotBlank @Size(max = 80) String customerReference) {}

    private final BookingService service;

    BookingController(BookingService service) {
        this.service = service;
    }

    @GetMapping("/slots")
    List<BookingService.Slot> available(
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) OffsetDateTime from,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) OffsetDateTime to) {
        if (!from.isBefore(to) || Duration.between(from, to).compareTo(Duration.ofDays(31)) > 0) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                "Use an increasing time range of at most 31 days");
        }
        return service.available(from, to);
    }

    @PostMapping("/bookings")
    @ResponseStatus(HttpStatus.CREATED)
    BookingService.Booking reserve(@Valid @RequestBody CreateBooking request) {
        return service.reserve(request.slotId(), request.customerReference().strip());
    }

    @PostMapping("/bookings/{id}/cancel")
    BookingService.Booking cancel(@PathVariable UUID id) {
        return service.cancel(id);
    }
}
