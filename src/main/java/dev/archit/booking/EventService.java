package dev.archit.booking;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
class EventService {
    record Event(UUID id, UUID hostId, String hostEmail, String title, String description, String venue,
                 OffsetDateTime startsAt, OffsetDateTime endsAt, int capacity, int reserved, int remaining, String status) {}
    record Reservation(UUID id, UUID eventId, String eventTitle, String venue, String attendeeEmail, OffsetDateTime startsAt,
                       OffsetDateTime endsAt, Integer seatNumber, String status, OffsetDateTime createdAt) {}
    record Seat(int seatNumber, boolean occupied) {}

    private final JdbcClient jdbc;
    EventService(JdbcClient jdbc) { this.jdbc = jdbc; }

    List<Event> publicEvents() {
        return jdbc.sql("""
            SELECT e.id, e.host_user_id, u.email AS host_email, e.title, e.description, e.venue,
                   e.starts_at, e.ends_at, e.capacity, e.status,
                   (SELECT count(*) FROM event_reservation r WHERE r.event_id=e.id AND r.status='CONFIRMED') AS reserved
            FROM event_listing e JOIN app_user u ON u.id=e.host_user_id
            WHERE e.status='PUBLISHED' AND e.ends_at > statement_timestamp()
            ORDER BY e.starts_at
            """)
            .query((row, index) -> new Event(row.getObject("id", UUID.class), row.getObject("host_user_id", UUID.class),
                row.getString("host_email"), row.getString("title"), row.getString("description"), row.getString("venue"),
                row.getObject("starts_at", OffsetDateTime.class), row.getObject("ends_at", OffsetDateTime.class),
                row.getInt("capacity"), row.getInt("reserved"), Math.max(0, row.getInt("capacity") - row.getInt("reserved")), row.getString("status"))).list();
    }

    List<Event> hostEvents(UUID hostId) {
        return jdbc.sql("""
            SELECT e.id, e.host_user_id, u.email AS host_email, e.title, e.description, e.venue,
                   e.starts_at, e.ends_at, e.capacity, e.status,
                   (SELECT count(*) FROM event_reservation r WHERE r.event_id=e.id AND r.status='CONFIRMED') AS reserved
            FROM event_listing e JOIN app_user u ON u.id=e.host_user_id
            WHERE e.host_user_id=:hostId ORDER BY e.starts_at DESC
            """)
            .param("hostId", hostId)
            .query((row, index) -> new Event(row.getObject("id", UUID.class), row.getObject("host_user_id", UUID.class),
                row.getString("host_email"), row.getString("title"), row.getString("description"), row.getString("venue"),
                row.getObject("starts_at", OffsetDateTime.class), row.getObject("ends_at", OffsetDateTime.class),
                row.getInt("capacity"), row.getInt("reserved"), Math.max(0, row.getInt("capacity") - row.getInt("reserved")), row.getString("status"))).list();
    }

    @Transactional
    Event save(UUID hostId, UUID eventId, String title, String description, String venue,
               OffsetDateTime startsAt, OffsetDateTime endsAt, int capacity) {
        if (startsAt == null || endsAt == null || !startsAt.isAfter(OffsetDateTime.now()) || !endsAt.isAfter(startsAt))
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Choose a future start and a later end");
        if (capacity < 1) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Capacity must be at least one");
        if (eventId == null) {
            UUID created = jdbc.sql("INSERT INTO event_listing(host_user_id,title,description,venue,starts_at,ends_at,capacity) VALUES (:host,:title,:description,:venue,:start,:end,:capacity) RETURNING id")
                .param("host", hostId).param("title", title.strip()).param("description", description == null ? "" : description.strip())
                .param("venue", venue.strip()).param("start", startsAt).param("end", endsAt).param("capacity", capacity)
                .query(UUID.class).single();
            return hostEvents(hostId).stream().filter(event -> event.id().equals(created)).findFirst().orElseThrow();
        }
        boolean ownsEvent = jdbc.sql("SELECT id FROM event_listing WHERE id=:id AND host_user_id=:host AND status='PUBLISHED' FOR UPDATE")
            .param("id", eventId).param("host", hostId).query(UUID.class).optional().isPresent();
        if (!ownsEvent) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Event not found");
        int changed = jdbc.sql("UPDATE event_listing SET title=:title,description=:description,venue=:venue,starts_at=:start,ends_at=:end,capacity=:capacity WHERE id=:id AND host_user_id=:host AND status='PUBLISHED' AND capacity >= (SELECT count(*) FROM event_reservation WHERE event_id=:id AND status='CONFIRMED') AND capacity >= COALESCE((SELECT max(seat_number) FROM event_reservation WHERE event_id=:id AND status='CONFIRMED'),0)")
            .param("title", title.strip()).param("description", description == null ? "" : description.strip())
            .param("venue", venue.strip()).param("start", startsAt).param("end", endsAt).param("capacity", capacity)
            .param("id", eventId).param("host", hostId).update();
        if (changed == 0) throw new ResponseStatusException(HttpStatus.CONFLICT, "Event is missing, cancelled, or capacity is below current reservations");
        return hostEvents(hostId).stream().filter(event -> event.id().equals(eventId)).findFirst().orElseThrow();
    }

    @Transactional
    void cancelEvent(UUID hostId, UUID eventId) {
        int changed = jdbc.sql("UPDATE event_listing SET status='CANCELLED' WHERE id=:id AND host_user_id=:host AND status='PUBLISHED'")
            .param("id", eventId).param("host", hostId).update();
        if (changed == 0) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Event not found");
        jdbc.sql("UPDATE event_reservation SET status='CANCELLED', cancelled_at=clock_timestamp() WHERE event_id=:id AND status='CONFIRMED'")
            .param("id", eventId).update();
    }

    List<Reservation> hostReservations(UUID hostId, UUID eventId) {
        boolean owns = jdbc.sql("SELECT EXISTS(SELECT 1 FROM event_listing WHERE id=:event AND host_user_id=:host)")
            .param("event", eventId).param("host", hostId).query(Boolean.class).single();
        if (!owns) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Event not found");
        return jdbc.sql("SELECT r.id,r.event_id,e.title,e.venue,u.email AS attendee_email,e.starts_at,e.ends_at,r.seat_number,r.status,r.created_at FROM event_reservation r JOIN event_listing e ON e.id=r.event_id JOIN app_user u ON u.id=r.audience_user_id WHERE r.event_id=:event ORDER BY r.created_at DESC")
            .param("event", eventId).query((row, index) -> new Reservation(row.getObject("id", UUID.class),
                row.getObject("event_id", UUID.class), row.getString("title"), row.getString("venue"), row.getString("attendee_email"),
                row.getObject("starts_at", OffsetDateTime.class), row.getObject("ends_at", OffsetDateTime.class),
                (Integer) row.getObject("seat_number"), row.getString("status"), row.getObject("created_at", OffsetDateTime.class))).list();
    }

    List<Seat> seats(UUID eventId) {
        return jdbc.sql("SELECT s.seat_number, EXISTS(SELECT 1 FROM event_reservation r WHERE r.event_id=e.id AND r.seat_number=s.seat_number AND r.status='CONFIRMED') AS occupied FROM event_listing e CROSS JOIN LATERAL generate_series(1,e.capacity) AS s(seat_number) WHERE e.id=:id AND e.status='PUBLISHED' AND e.ends_at > statement_timestamp() ORDER BY s.seat_number")
            .param("id", eventId).query((row, index) -> new Seat(row.getInt("seat_number"), row.getBoolean("occupied"))).list();
    }

    @Transactional
    Reservation reserve(UUID audienceId, UUID eventId, Integer requestedSeatNumber) {
        Event event = jdbc.sql("SELECT id,title,venue,starts_at,ends_at,capacity,status FROM event_listing WHERE id=:id FOR UPDATE")
            .param("id", eventId).query((row,index) -> new Event(row.getObject("id",UUID.class), null, "", row.getString("title"), "", row.getString("venue"), row.getObject("starts_at",OffsetDateTime.class),row.getObject("ends_at",OffsetDateTime.class),row.getInt("capacity"),0,row.getInt("capacity"),row.getString("status")))
            .optional().orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Event not found"));
        if (!event.status().equals("PUBLISHED") || !event.startsAt().isAfter(OffsetDateTime.now()))
            throw new ResponseStatusException(HttpStatus.CONFLICT, "This event is no longer available");
        int seatNumber = requestedSeatNumber == null
            ? jdbc.sql("SELECT s.seat_number FROM generate_series(1,:capacity) AS s(seat_number) WHERE NOT EXISTS (SELECT 1 FROM event_reservation r WHERE r.event_id=:id AND r.seat_number=s.seat_number AND r.status='CONFIRMED') ORDER BY s.seat_number LIMIT 1")
                .param("capacity", event.capacity()).param("id", eventId).query(Integer.class).optional()
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.CONFLICT, "This event is full"))
            : requestedSeatNumber;
        if (seatNumber < 1 || seatNumber > event.capacity())
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Choose a seat shown on the map");
        boolean occupied = jdbc.sql("SELECT EXISTS(SELECT 1 FROM event_reservation WHERE event_id=:id AND seat_number=:seat AND status='CONFIRMED')")
            .param("id", eventId).param("seat", seatNumber).query(Boolean.class).single();
        if (occupied) throw new ResponseStatusException(HttpStatus.CONFLICT, "That seat was just booked. Choose another seat.");
        try {
            return jdbc.sql("INSERT INTO event_reservation(event_id,audience_user_id,seat_number) VALUES (:event,:audience,:seat) RETURNING id,event_id,seat_number,status,created_at")
                .param("event", eventId).param("audience", audienceId).param("seat", seatNumber)
                .query((row,index) -> new Reservation(row.getObject("id",UUID.class),row.getObject("event_id",UUID.class),event.title(),event.venue(),"",event.startsAt(),event.endsAt(),row.getInt("seat_number"),row.getString("status"),row.getObject("created_at",OffsetDateTime.class))).single();
        } catch (org.springframework.dao.DuplicateKeyException duplicate) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "You already reserved a place");
        }
    }

    List<Reservation> audienceReservations(UUID audienceId) {
        return jdbc.sql("SELECT r.id,r.event_id,e.title,e.venue,u.email AS attendee_email,e.starts_at,e.ends_at,r.seat_number,r.status,r.created_at FROM event_reservation r JOIN event_listing e ON e.id=r.event_id JOIN app_user u ON u.id=r.audience_user_id WHERE r.audience_user_id=:audience ORDER BY e.starts_at DESC")
            .param("audience", audienceId).query((row,index) -> new Reservation(row.getObject("id",UUID.class),row.getObject("event_id",UUID.class),row.getString("title"),row.getString("venue"),row.getString("attendee_email"),row.getObject("starts_at",OffsetDateTime.class),row.getObject("ends_at",OffsetDateTime.class),(Integer) row.getObject("seat_number"),row.getString("status"),row.getObject("created_at",OffsetDateTime.class))).list();
    }

    @Transactional
    void cancelReservation(UUID audienceId, UUID reservationId) {
        int changed = jdbc.sql("UPDATE event_reservation SET status='CANCELLED',cancelled_at=clock_timestamp() WHERE id=:id AND audience_user_id=:audience AND status='CONFIRMED'")
            .param("id", reservationId).param("audience", audienceId).update();
        if (changed == 0) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Active reservation not found");
    }
}
