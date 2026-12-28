# Gather interview walkthrough

## One audience reservation

The audience page sends a reservation request for an event ID. The server loads that event with a PostgreSQL row lock, checks that it is published and upcoming, counts confirmed reservations, and inserts the audience member’s reservation inside one transaction. The row lock serializes competing requests for the same event. A partial unique index also prevents one audience account from reserving the same event twice. When capacity is reached, the API returns 409.

## Roles and ownership

Public signup accepts Host or Audience. Passwords are BCrypt hashed. Spring Security keeps a session and checks the role on every protected request. A Host can edit only events whose host_user_id matches their account. Audience reservation queries use the authenticated user ID, so an audience member cannot inspect another person’s reservations.

## Useful questions

1. Why is capacity checked inside a transaction?
2. Why lock the event row before counting and inserting reservations?
3. What happens if two audience requests arrive for the last place?
4. How does the database stop one person from making duplicate active reservations?
5. Why does cancelling an event preserve reservation history?
6. How does the server prevent an Audience account from calling Host routes?
7. What would change to support several hosts or ticket types?

## Next contribution

Add a test where two different audience accounts race for the last place, and assert one receives 201, the other receives 409, and the confirmed reservation count remains one.

The initial implementation was generated with Codex as a Java learning project. Understand the code and describe your own changes accurately before presenting the project.
