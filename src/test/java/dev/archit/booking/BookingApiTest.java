package dev.archit.booking;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.URI;
import java.net.http.*;
import java.time.Duration;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.UUID;
import java.util.concurrent.*;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.postgresql.PostgreSQLContainer;
import tools.jackson.databind.json.JsonMapper;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class BookingApiTest {
    private static final String SCHEMA = "it_" + UUID.randomUUID().toString().replace("-", "");
    private static PostgreSQLContainer postgres;

    private final JsonMapper json = new JsonMapper();
    private final HttpClient client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();

    @LocalServerPort int port;
    @Autowired JdbcClient jdbc;

    @DynamicPropertySource
    static void database(DynamicPropertyRegistry registry) {
        String url = System.getenv("BOOKING_TEST_DB_URL");
        String user;
        String password;
        if (url == null || url.isBlank()) {
            postgres = new PostgreSQLContainer("postgres:18");
            postgres.start();
            url = postgres.getJdbcUrl();
            user = postgres.getUsername();
            password = postgres.getPassword();
        } else {
            user = System.getenv().getOrDefault("BOOKING_TEST_DB_USER", "booking");
            password = System.getenv("BOOKING_TEST_DB_PASSWORD");
            if (password == null) throw new IllegalStateException("Set BOOKING_TEST_DB_PASSWORD");
        }

        String jdbcUrl = url + (url.contains("?") ? "&" : "?") + "currentSchema=" + SCHEMA;
        registry.add("spring.datasource.url", () -> jdbcUrl);
        registry.add("spring.datasource.username", () -> user);
        registry.add("spring.datasource.password", () -> password);
        registry.add("spring.flyway.default-schema", () -> SCHEMA);
    }

    @AfterAll
    static void stopContainer() {
        if (postgres != null) postgres.stop();
    }

    @BeforeEach
    void resetTestSchema() {
        jdbc.sql("TRUNCATE booking, appointment_slot").update();
    }

    @Test
    void listsSortedSlotsWithinHalfOpenRangeAndHidesBookedSlots() throws Exception {
        OffsetDateTime from = now().plusHours(1);
        OffsetDateTime to = from.plusHours(3);
        UUID later = slot(from.plusHours(1));
        UUID first = slot(from);
        slot(to);
        slot(from.minusMinutes(1));

        var list = json.readTree(get("/api/slots?from=" + from + "&to=" + to).body());
        assertThat(list.size()).isEqualTo(2);
        assertThat(list.get(0).get("id").asText()).isEqualTo(first.toString());
        assertThat(list.get(1).get("id").asText()).isEqualTo(later.toString());
        assertThat(book(first, "demo-list").statusCode()).isEqualTo(201);
        var remaining = json.readTree(get("/api/slots?from=" + from + "&to=" + to).body());
        assertThat(remaining.size()).isEqualTo(1);
        assertThat(remaining.get(0).get("id").asText()).isEqualTo(later.toString());
    }

    @Test
    void validatesBodiesIdsAndDateRanges() throws Exception {
        var invalid = post("/api/bookings", "{\"customerReference\":\" \"}");
        assertThat(invalid.statusCode()).isEqualTo(400);
        assertThat(invalid.headers().firstValue("Content-Type").orElseThrow()).contains("application/problem+json");
        assertThat(post("/api/bookings", "{").statusCode()).isEqualTo(400);
        assertThat(book(UUID.randomUUID(), "demo-missing").statusCode()).isEqualTo(404);
        assertThat(cancel(UUID.randomUUID()).statusCode()).isEqualTo(404);
        assertThat(post("/api/bookings/not-a-uuid/cancel", "").statusCode()).isEqualTo(400);
        assertThat(get("/api/slots?from=yesterday").statusCode()).isEqualTo(400);
        assertThat(get("/api/slots?from=" + now().plusHours(1) + "&to=" + now()).statusCode()).isEqualTo(400);
        assertThat(get("/api/slots?from=" + now() + "&to=" + now().plusDays(32)).statusCode()).isEqualTo(400);
    }

    @Test
    void rejectsAnAlreadyStartedSlot() throws Exception {
        UUID slot = slot(now().minusMinutes(10));
        var response = book(slot, "demo-late");
        assertThat(response.statusCode()).isEqualTo(409);
        assertThat(json.readTree(response.body()).get("detail").asText()).contains("already started");
        assertThat(activeCount(slot)).isZero();
    }

    @Test
    void rejectsSequentialDuplicateBooking() throws Exception {
        UUID slot = slot(now().plusHours(1));
        assertThat(book(slot, "demo-first").statusCode()).isEqualTo(201);
        assertThat(book(slot, "demo-second").statusCode()).isEqualTo(409);
        assertThat(activeCount(slot)).isEqualTo(1);
    }

    @Test
    void cancellationIsRepeatableAndPreservesHistoryWhenRebooked() throws Exception {
        UUID slot = slot(now().plusHours(1));
        UUID booking = UUID.fromString(json.readTree(book(slot, "demo-cancel").body()).get("id").asText());

        var first = cancel(booking);
        var repeated = cancel(booking);
        assertThat(first.statusCode()).isEqualTo(200);
        assertThat(repeated.statusCode()).isEqualTo(200);
        assertThat(json.readTree(repeated.body())).isEqualTo(json.readTree(first.body()));
        assertThat(json.readTree(first.body()).get("status").asText()).isEqualTo("CANCELLED");
        assertThat(activeCount(slot)).isZero();

        assertThat(book(slot, "demo-rebook").statusCode()).isEqualTo(201);
        assertThat(activeCount(slot)).isEqualTo(1);
        assertThat(jdbc.sql("SELECT count(*) FROM booking WHERE slot_id = :id")
            .param("id", slot).query(Integer.class).single()).isEqualTo(2);
    }

    @Test
    void concurrentSameSlotRequestsHaveOneWinner() throws Exception {
        UUID slot = slot(now().plusHours(1));
        assertThat(race(slot, slot)).containsExactlyInAnyOrder(201, 409);
        assertThat(activeCount(slot)).isEqualTo(1);
    }

    @Test
    void concurrentDifferentSlotRequestsBothSucceed() throws Exception {
        UUID firstSlot = slot(now().plusHours(1));
        UUID secondSlot = slot(now().plusHours(2));
        assertThat(race(firstSlot, secondSlot)).containsExactly(201, 201);
        assertThat(activeCount(firstSlot)).isEqualTo(1);
        assertThat(activeCount(secondSlot)).isEqualTo(1);
    }

    private int[] race(UUID firstSlot, UUID secondSlot) throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(2);
        CyclicBarrier start = new CyclicBarrier(2);
        try {
            Future<Integer> first = pool.submit(() -> {
                start.await(5, TimeUnit.SECONDS);
                return book(firstSlot, "demo-race-a").statusCode();
            });
            Future<Integer> second = pool.submit(() -> {
                start.await(5, TimeUnit.SECONDS);
                return book(secondSlot, "demo-race-b").statusCode();
            });
            return new int[]{first.get(15, TimeUnit.SECONDS), second.get(15, TimeUnit.SECONDS)};
        } finally {
            pool.shutdownNow();
        }
    }

    private int activeCount(UUID slot) {
        return jdbc.sql("SELECT count(*) FROM booking WHERE slot_id = :id AND status = 'CONFIRMED'")
            .param("id", slot).query(Integer.class).single();
    }

    private UUID slot(OffsetDateTime startsAt) {
        return jdbc.sql("INSERT INTO appointment_slot (starts_at, ends_at) VALUES (:start, :end) RETURNING id")
            .param("start", startsAt).param("end", startsAt.plusMinutes(30)).query(UUID.class).single();
    }

    private static OffsetDateTime now() {
        return OffsetDateTime.now(ZoneOffset.UTC).withNano(0);
    }

    private HttpResponse<String> book(UUID slot, String customer) throws Exception {
        return post("/api/bookings", """
            {"slotId":"%s","customerReference":"%s"}
            """.formatted(slot, customer));
    }

    private HttpResponse<String> cancel(UUID booking) throws Exception {
        return post("/api/bookings/" + booking + "/cancel", "");
    }

    private HttpResponse<String> get(String path) throws Exception {
        return client.send(request(path).GET().build(), HttpResponse.BodyHandlers.ofString());
    }

    private HttpResponse<String> post(String path, String body) throws Exception {
        return client.send(request(path).header("Content-Type", "application/json")
            .POST(HttpRequest.BodyPublishers.ofString(body)).build(), HttpResponse.BodyHandlers.ofString());
    }

    private HttpRequest.Builder request(String path) {
        return HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + path))
            .timeout(Duration.ofSeconds(10));
    }
}
