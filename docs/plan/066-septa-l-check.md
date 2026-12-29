66. The SEPTA L (Sat Dec 26, 1:43 pm), the first ride there to check the speed underground (item 64) on.
    - "resumed from stopped speed at 45 mph" (at 1:53:59 pm). In 0.1.29, the speed reads 0 for the first seconds after leaving 40 St (tapped 1:53:33 pm), then 44 mph at once, and soon 55.
      Fixed since, not on the phone: now 3, 7, 11, 15, and 18 mph, 2 s apart. 0.1.29 also reads 0 for the whole leg from 34 St to 30 St.
    - Stops: 7 of the 8 tapped are found, all within 3 s. 5 St (2:02:54 pm), the last, isn't, and there are 2 false ones, at 17 and 32 mph.
      The stations are from the order of the taps and "skipped 11 St", as the app names none.
      Now they're named, on replay (item 65): 8 stops are listed, one of them false.
      Fixed (`88b0997`, `ebd20ec`, not on the phone): all 8 tapped are found, and no false one. 5 St and getting off there are 4 s before the taps.
    - Left: the live speed still drifts before a stop is known. At the "train stopped" taps it read 51 mph at 30 St, 42 mph at 8 St, and 13 mph at 5 St,
      and at 5 St it rose to 28 mph while the train stood there.
    - "I've been getting door opening a little late. on SEPTA L it seems basically simultaneous with train stopping" (2:00:05 pm)
      and "sometimes a slight door opening delay but very little" (2:03:19 pm): so the "doors open" taps here are late, by a median 1.2 s after "train stopped".
      Don't fit door times to them; on this line an opening can be taken at the stop itself.
    - The doors: of 8 openings, none was heard. Of the 2 door cycles listed, one is before boarding and one is 0:55 long, while riding. The chimes are learned from NYC's trains.
