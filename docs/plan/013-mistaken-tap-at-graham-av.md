13. Taps: drop the mistaken train start at Graham Av if not deleted in the app. Checked: not deleted; on
    `20261023-193658` the "train started" at 8:04:45 pm, 0.9 s before the "train stopped".
    Dropping it means appending a deletion to the session's `events` (`delete_mark`), which agents don't do:
    left for the rider to delete in the app (Past rides). The only repo-side fixes are `subway.py`'s own `CORRECTIONS`, not read by the Rust.
