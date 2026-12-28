# Gather Events

Gather is a small event publishing and reservation website. Visitors choose whether they are hosting or attending, then create or sign in to an account for that role.

## Run locally on Windows

Prerequisites are Java 21 or newer, Docker Desktop, and PowerShell. From the project folder, set the same database password you used when creating the Docker database. Account passwords must be at least 12 characters.

```powershell
$env:BOOKING_DB_PASSWORD = Read-Host 'Database password used by Docker'
docker compose up -d --wait
.\mvnw.cmd spring-boot:run
```

Open http://127.0.0.1:8080. Hosts create events through the website. Audience members can choose numbered seats after a Host publishes an event. While the seat map is open, occupied seats refresh every five seconds.

## Host flow

Choose **I’m hosting**, create an account, then publish an event with its name, description, venue or online link, start and end times, and reservation capacity. The Host Studio lets each host edit or cancel their own events and view the audience reservations for each event. Cancelling an event also cancels its active reservations while retaining their history.

## Audience flow

Choose **I’m attending**, create an account, and browse upcoming published events. Open an event’s seat map, choose an available seat, view your reservations, or cancel one. Occupied seats are disabled in the map.

## Booking safety

Reservation creation locks the event row in PostgreSQL, checks the selected seat, and inserts the reservation within one transaction. A partial unique index prevents two active reservations for one seat; another prevents one audience account from holding more than one active reservation for an event. A full event or occupied seat returns HTTP 409. The V4 migration assigns seats to existing confirmed reservations.

Spring Security stores password hashes, issues same-site session cookies, checks Host and Audience roles on the server, and protects write requests with CSRF tokens. Public signup accepts only Host or Audience roles.

## Tests

```powershell
.\mvnw.cmd -B verify
```

By default, tests use Testcontainers and PostgreSQL 18. To use a local PostgreSQL database, set `BOOKING_TEST_DB_URL`, `BOOKING_TEST_DB_USER`, and `BOOKING_TEST_DB_PASSWORD`. Tests cover the existing appointment API, account validation, Host authorization and event management, Audience reservations, seat selection, and concurrent booking.
