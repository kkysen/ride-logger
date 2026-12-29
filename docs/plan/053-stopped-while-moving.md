# Item 53: "Stopped" while moving, and GNSS ignored

**State:** closed. Replaying these rides no longer shows it, though why it happened isn't known.

## The reports

- "says stopped while gnss shows non trivial movement (eg 13 mph on subway)" (Mon Nov 23, 2:47 pm, at 3:15:51 pm).
- "stop detection while elevated should also use gnss" (Mon Nov 16, 1:53 pm, at 2:34:30 pm, on the J).

The rule is that fresh, plausible GNSS should end a stop, since GNSS beats the IMU.

## Status (checked 2026-12-26)

Replayed, at both notes the live speed now follows GNSS to within a few mph.
What the app showed then wasn't recorded.
