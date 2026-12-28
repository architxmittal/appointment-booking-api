# Interview walkthrough

## Follow one request

Read BookingController.reserve, then BookingService.reserve, then the partial unique index in the Flyway migration. The controller validates the JSON. The service starts a transaction and asks PostgreSQL to insert a confirmed booking for a future slot. PostgreSQL either returns the new row or declines the specific unique-index conflict. Spring returns 201 or 409. The integration test uses independent HTTP requests and checks the final row count.

## Make one contribution yourself

Add an assertion that a successful booking is absent from the availability list and a cancelled future booking makes the same slot visible again, in one test. Reuse the existing helpers and check that the returned slot ID is the one you reserved. Run the new test against PostgreSQL and review the change before claiming it on your resume.

## Practice questions

1. How can two requests both see an available slot?
2. Why does the unique index apply only to confirmed bookings?
3. Where does the transaction begin and end, and what would a Java synchronized block protect?
4. What outcomes are possible when a booking request overlaps a cancellation?
5. What does your concurrency test verify in the HTTP responses and in PostgreSQL?

## 60-second explanation

The API handles availability, booking, and cancellation for fixed slots. Availability is a snapshot, so two clients can both see one slot as free. PostgreSQL enforces at most one confirmed booking with a partial unique index on the slot ID. The insert targets that conflict and returns no row when the slot is already confirmed, which the API turns into a 409. Cancellation preserves the row and removes it from the active index. To verify the behavior, the test sends two independent HTTP requests from a start barrier and checks for one 201, one 409, and one confirmed database row.

## Resume project description

Appointment Booking API | Java, Spring Boot, PostgreSQL, Flyway, JUnit

- REST API for availability, booking, and cancellation with a PostgreSQL partial unique index that enforces one confirmed booking per slot.
- HTTP integration suite verifies that two concurrent requests for the same slot produce one successful booking, one conflict, and one confirmed database row.

Describe your own change and how you verified it when you add this project to your resume.
