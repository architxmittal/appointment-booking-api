# Appointment Booking API

A Java REST API for listing, booking, and cancelling fixed appointment slots. Two clients can see the same slot as free. A PostgreSQL partial unique index lets only one confirm the slot.

## Run it locally

Use a JDK compatible with Spring Boot 4.0. The project builds Java 21 bytecode. CI uses Java 21. You need Docker Compose or an existing PostgreSQL database. The Maven Wrapper downloads Maven on first use.

In PowerShell, choose a local database password and keep it in your terminal environment.

```powershell
$env:BOOKING_DB_PASSWORD = Read-Host 'Local database password'
docker compose up -d --wait
.\mvnw.cmd spring-boot:run "-Dspring-boot.run.profiles=demo"
```

The app listens on 127.0.0.1:8080. The demo profile inserts three 30-minute slots for tomorrow in UTC. Starting it again on the same day leaves these slots intact.

For an existing server, create an empty database owned by the application role. Set BOOKING_DB_URL to its JDBC URL, BOOKING_DB_USER to that role, and BOOKING_DB_PASSWORD to its password. Then run the Maven command above. Flyway creates the schema. The default URL is jdbc:postgresql://127.0.0.1:55432/booking and the default role is booking.

## Reproduce the booking race

In a second PowerShell window:

```powershell
powershell -NoProfile -ExecutionPolicy Bypass -File .\scripts\demo.ps1
```

The script chooses a free slot, starts two HTTP requests, and checks for one **201 Created** and one **409 Conflict**. It cancels the winning demo booking afterward so the same slot can be reused. To reset manually after an interrupted run, use the winning response's booking ID with the cancel endpoint. The integration test also checks that the database contains exactly one confirmed booking before cancellation.

## API

| Method and path | Success | Errors |
|---|---|---|
| GET /api/slots?from=...&to=... | 200 with available slots ordered by start time | 400 for invalid dates or range |
| POST /api/bookings | 201 with the booking | 400 invalid body, 404 unknown slot, 409 already started or booked |
| POST /api/bookings/{id}/cancel | 200 with the cancelled booking, including repeated cancellation | 400 invalid ID, 404 unknown booking |

Listing uses the slot start time in the half-open range [from, to), with a maximum span of 31 days. Only future starts are bookable. Send ISO 8601 timestamps with an offset. Encode a plus sign as %2B in query parameters. The database stores timestamps with timezone semantics and the API returns offset timestamps.

Example requests in PowerShell:

```powershell
$base = 'http://127.0.0.1:8080'
$now = [DateTime]::UtcNow
$list = Invoke-RestMethod "$base/api/slots?from=$($now.ToString('o'))&to=$($now.AddDays(2).ToString('o'))"
$body = @{ slotId = $list[0].id; customerReference = 'demo-customer' } | ConvertTo-Json
$booking = Invoke-RestMethod -Method Post "$base/api/bookings" -ContentType 'application/json' -Body $body
Invoke-RestMethod -Method Post "$base/api/bookings/$($booking.id)/cancel"
```

Example booking response:

```json
{
  "id": "32054189-a707-46a1-b859-f1c163acb830",
  "slotId": "b9747a77-0c7b-47ec-a29a-613f6b942ac7",
  "customerReference": "demo-customer",
  "status": "CONFIRMED",
  "createdAt": "2030-01-01T10:00:00Z",
  "cancelledAt": null
}
```

Example conflict response (the instance is the requested path):

```json
{
  "type": "about:blank",
  "title": "Conflict",
  "status": 409,
  "detail": "Slot already has a confirmed booking",
  "instance": "/api/bookings"
}
```

## How it works

```mermaid
flowchart LR
  Client -->|HTTP| Controller["Spring MVC and validation"]
  Controller --> Service["BookingService and transactions"]
  Service -->|Spring JDBC| DB["PostgreSQL and Flyway schema"]
```

Spring JDBC keeps the SQL and transaction boundary visible. The controller validates request shape. PostgreSQL enforces slot references, valid time ranges for stored slots, valid booking status and cancellation combinations, and the one-confirmed-booking rule. See [the migration](src/main/resources/db/migration/V1__booking_schema.sql) and [the service](src/main/java/dev/archit/booking/BookingService.java).

The booking method runs in one transaction. Its INSERT selects an existing slot with a future start, then uses a conflict target matching the partial unique index. If two transactions insert the same active slot, PostgreSQL waits for the competing write to resolve and accepts only one confirmed row. The losing API call returns 409. Other SQL errors propagate. An in-memory Java lock would only coordinate threads inside one application instance.

Cancellation updates the confirmed row in a transaction. Once committed, the row falls out of the partial index and a future slot can be booked again. A simultaneous booking may succeed if the cancellation wins, or return 409 if it encounters the still-confirmed booking first. After a conflict, refresh availability and retry if the slot is free. A second cancellation returns the historical row with its original cancellation timestamp.

This is a local demo with one fixed-slot calendar and fictional customer references. Slot administration, user authentication, and authorization are outside its scope. Booking a started slot is rejected at the booking statement's timestamp.

## Tests

```powershell
.\mvnw.cmd -B verify
```

By default the tests start PostgreSQL 18 with Testcontainers. To use a dedicated local test database instead, set BOOKING_TEST_DB_URL, BOOKING_TEST_DB_USER, and BOOKING_TEST_DB_PASSWORD. The test role needs permission to create schemas in that database. Each test JVM uses a separate generated schema. The suite truncates tables only inside that schema. Drop the dedicated test database or generated schemas when finished.

Local verification on Windows with Java 26.0.1 and PostgreSQL 18.6 reported 7 tests, 0 failures, 0 errors, and 0 skipped. The local database path was used. The PowerShell demo also returned one 201 and one 409 on two consecutive runs. The Docker-based GitHub Actions workflow has not yet run. See [BookingApiTest.java](src/test/java/dev/archit/booking/BookingApiTest.java) for the HTTP concurrency test and database assertion. The [GitHub Actions workflow](.github/workflows/verify.yml) runs the same Maven verification on pushes and pull requests.

The initial implementation was generated with Codex as a Java learning project. See [the interview walkthrough](INTERVIEW.md) for a small contribution to make and explain.




