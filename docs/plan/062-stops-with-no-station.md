62. Stops with no station above ground (rider, 2026-12-24: "a bunch of stops seemed to be missed in the graph (it just says stop)").
    On Wed Dec 23, 5:33 pm: 231 St, Marble Hill-225 St, 215 St, and 207 St, replayed the same.
    A stop is decided 40 s after it, and `on_train_stop` named it by where the train is then, not where it stopped.
    By then the train has left, over 100 m away, so nothing is named, though the status had each station right.
    238 St and Dyckman St were named only because the train was still near.
    Underground it works because the last station named lingers.
    Done (`db5867b`, in 0.1.29): named by the station named 20 s into the stop, or at its departure if sooner.
    With item 63, over all 84 sessions, 396 of the 518 tapped stops are found with a name, from 313; the 2 up the Concourse line
    (Tue Oct 27, 10:04 pm) has all of its names.
    Stops the radio names nothing at, underground with no cell, are named by the distance along the track (`db8ba71`, 2026-12-26),
    not on the phone: 450 to 460 of the 518 tapped stops found with a name; Sat Nov 14, 7:01 pm has all of its F stops from York St to 14 St.
    Left: 39 Av-Dutch Kills is named 36 St now (Mon Nov 23, 2:47 pm), another line's station 400 m away:
    the riding line should choose between stations that near.
