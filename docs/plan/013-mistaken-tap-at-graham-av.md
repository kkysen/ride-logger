# Item 13: The mistaken tap at Graham Av

**State:** waiting on the rider.

At Graham Av on the L, the rider tapped "train started" by mistake for "train stopped".
It's on `20261023-193658` at 8:04:45 pm, 0.9 s before the "train stopped",
and it hasn't been deleted in the app.

Dropping it means appending a deletion to the session's `events` (`delete_mark`),
which agents don't do.
So it's left for the rider to delete in the app, under Past rides.
The only fix in the repo is `subway.py`'s own `CORRECTIONS`, which the Rust code doesn't read.
