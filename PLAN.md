# Ride Logger: the plan

Ride Logger is a personal Android app that records train and bus rides with every sensor the phone has,
and works out the speed, stops, and lines from them.

- [Next](#next): what to work on first.
- [Left to do](#left-to-do): all 57 open items, each with its next step.
- [Completed](#completed): the 29 finished ones.

Each item's file has what the rider asked, what's been tried, and the results.

## Next

1. Install the app and film one clip out the window (82), to measure the speed underground against something.
2. The live speed reaching 0 on time at stops (85).
3. The lines and changes the ride summaries get wrong (86).
4. The speed jumps that are left (81).

## Left to do

### Waiting on the rider

- **33. [Walking speed far too high](docs/plan/033-walking-speed.md)**
  Decide whether past rides should also hold the speed between trains.
- **13. [The mistaken tap at Graham Av](docs/plan/013-mistaken-tap-at-graham-av.md)**
  The rider deletes it in the app, under Past rides.
- **17. [Which entrance the rider used](docs/plan/017-station-entrances.md)**
  The rider checks the prototype's results, then it moves into Rust.
- **60. [The name and icon](docs/plan/060-name-and-icon.md)**
  The rider runs the move of the laptop's folder.
- **69. [The new screens and map](docs/plan/069-new-screens-and-map.md)**
  Try it on the phone, and decide about the old saved tiles.
- **77. [The map](docs/plan/077-map.md)**
  Check dragging and the arrows on the phone.
- **41. [Live inputs arriving late](docs/plan/041-late-live-inputs.md)**
  Choose a longer settle time, or a shorter Bluetooth report delay, for the car beacons.
- **67. [Turning audio on and off mid-ride](docs/plan/067-audio-on-off.md)**
  Check it on the phone.

### Speed

- **64. [Good speed underground](docs/plan/064-speed-underground.md)**
  Get something outside the IMU for long legs, fix the filter's overconfidence, and recheck the live speed on new rides.
- **82. [Film out the window](docs/plan/082-film-out-the-window.md)**
  Install it and film one clip, to check the recording and see whether the tunnel's columns and lights can be made out.
- **85. [Live speed late to reach 0 underground](docs/plan/085-live-speed-late-to-zero.md)**
  Find why the live speed is late.
- **81. [Speed jumps between estimates](docs/plan/081-jumps-between-estimates.md)**
  Look at Thu Oct 29, 11:37 am first, then at GPS speeds that contradict each other, the cause of most of the 73 left.
- **1. [Live speed underground with nothing holding it](docs/plan/001-live-speed-holds-underground.md)**
  Start the hold earlier: 73 of 107 tapped stops still reach over 10 mph during the dwell.
- **6. [Lorimer St dwell and Bedford Av's speed sign](docs/plan/006-lorimer-st-and-bedford-av.md)**
  Find what gets the travel axis's sign wrong; the live estimator was since replaced (item 64), so recheck.
- **18. [The speed bound on trains](docs/plan/018-speed-bound.md)**
  Add a grade term, and bound the speed off a leg too.
- **19. [Braking shows as accelerating](docs/plan/019-braking-reads-as-accelerating.md)**
  Check on new rides, since the estimator was replaced; the travel axis at departures is still open.
- **28. [The trains' acceleration curves](docs/plan/028-acceleration-curves.md)**
  Ride more departures that separate CBTC from car model.
- **43. [Live speed over 100 mph outdoors](docs/plan/043-runaway-speed-outdoors.md)**
  Look at the two rides that still read 30 to 51 mph over GNSS.
- **49. [Speed rising before the pull is felt](docs/plan/049-speed-rising-before-pull.md)**
  Trace what moves the live speed off 0 at that ride's departures.
- **52. [Live speed wrong, from notes](docs/plan/052-live-speed-from-notes.md)**
  Check the speedometer on another train, and the drift in steady running.

### Stops, stations, doors, and walking

- **7. [Stops between stations](docs/plan/007-stops-between-stations.md)**
  Try the time since the departure as one more cue, once more taps can check it.
- **9. [Finding walks off trains](docs/plan/009-walk-offs.md)**
  Look at the two misses that are left, and try using the car beacon fading.
- **16. [Elevators and escalators](docs/plan/016-elevators-and-escalators.md)**
  Stop the pressure noise showing as stairs, including on the 180 St platform.
- **24. [Wrong SMEE chime](docs/plan/024-wrong-smee-chime.md)**
  Add the N, Q, R, and W fleets, and find a better feature than pitch votes. Item 46's noted chimes are labels for it.
- **26. [Labels from notes to learn from](docs/plan/026-labels-from-notes.md)**
  Decide whether these labels are still to be used.
- **30. [False stops between stations](docs/plan/030-false-stops-between-stations.md)**
  Deal with door closings heard at speed.
- **31. [Stops above ground on the 5](docs/plan/031-elevated-stops-on-the-5.md)**
  Check the 10:32 pm stop and the dwells, which the text doesn't say were fixed.
- **32. [Transfer held wrongly](docs/plan/032-transfer-held-wrongly.md)**
  Shorten the 20 to 50 s that remain after some departures.
- **35. [Missing station cells](docs/plan/035-missing-station-cells.md)**
  Name stations from other things when a whole run has no cell.
- **44. [Music playing and sound detection](docs/plan/044-music-and-sound-detection.md)**
  Compare the detectors with the taps over the stretch with music.
- **45. [Air brakes releasing as a departure cue](docs/plan/045-air-brake-release-cue.md)**
  Find the sound before the tapped starts on Mon Nov 9, 4:16 pm.
- **55. [Mid-tunnel stops missed or late](docs/plan/055-mid-tunnel-stops.md)**
  Fix the live speed missing the first tunnel stop on Sun Nov 15.
- **56. [Tap and walk labels from notes](docs/plan/056-tap-and-walk-labels.md)**
  Handle walking through the train that begins before it leaves.
- **62. [Stops with no station name above ground](docs/plan/062-stops-with-no-station.md)**
  Let the riding line choose between stations that are close together.
- **63. [168 St's missed departure](docs/plan/063-missed-departure-168-st.md)**
  Show such stops sooner, and time the late ones better.

### Lines, routes, and transfers

- **86. [Wrong lines and changes in the ride summaries](docs/plan/086-summary-lines-and-changes.md)**
  Start with the express called a 1 between Times Sq and 96 St, on two rides.
- **21. [Wrong lines and stations in the status](docs/plan/021-wrong-lines-and-stations.md)**
  Stop the bus on Astoria Blvd counting as the subway, and fix stations named from a cell at speed.
- **22. [Missed transfers and switches](docs/plan/022-missed-transfers.md)**
  Find a sensor sign of a cross-platform change, and show it live.
- **34. [The route from the feeds keeps being lost](docs/plan/034-route-lost-from-feeds.md)**
  Match at the whole station complex until the riding lines pick a platform.
- **36. [Wrong car number and car model](docs/plan/036-wrong-car-number.md)**
  Check the R62 shown on an R142 2 train, which the text doesn't say was fixed.
- **37. [Lines from service patterns](docs/plan/037-lines-from-service-patterns.md)**
  Without the feeds, the schedule only rules lines out; it could also add lines running off pattern.
- **48. [The change to the D and the 1](docs/plan/048-change-to-the-d.md)**
  Check that ride's status and walking.

### Map and path

- **8. [Track between stations](docs/plan/008-track-between-stations.md)**
  Hold the live speed to the track, draw it on the live map, and add the MTA data's licensing note.
- **20. [The live map underground](docs/plan/020-live-map-underground.md)**
  Check it on the phone, and fix the in-progress leg leading or lagging by up to 1 km.

### App screens and summaries

- **51. [Times in the ride's own time zone](docs/plan/051-ride-time-zones.md)**
  Test the time zone change receiver on the phone.
- **75. [SEPTA L stops labeled on the graph](docs/plan/075-septa-stop-labels.md)**
  Try the app downloading the map itself.

### Recording, audio, storage, and performance

- **14. [Past-ride replay, and its cost](docs/plan/014-past-ride-replay-speed.md)**
  Fix the backward pass reaching 45 minutes back, then retry the cheaper live smoothing.
- **25. [Audio from every microphone](docs/plan/025-audio-recording.md)**
  Add a check for two channels that are one microphone.
- **40. [A held train is a delay, and service alerts](docs/plan/040-held-train-and-alerts.md)**
  Check the recorded alerts on the next ride, then show them live.
- **42. [Better lossless compression](docs/plan/042-compression.md)**
  Repack the phone's rides when it's connected, and have the rider listen to the Opus clips.
- **50. [Long rides' audio never recompressed](docs/plan/050-long-rides-recompression.md)**
  Compute the content hash while recording, and time it on the phone.
- **57. [Speed, energy, and audio storage](docs/plan/057-speed-energy-storage.md)**
  Measure battery on a ride, and decide on repacking older rides.
- **58. [A ride that can't be replayed](docs/plan/058-ride-that-cannot-replay.md)**
  Download that day's orbits with `just orbits`.

### Rides outside NYC, and the track

- **65. [Rides outside the NYC subway](docs/plan/065-rides-outside-nyc.md)**
  Pick the region's lines, feeds, chimes, and caps by where the ride is.
- **66. [The SEPTA L, first ride outside NYC](docs/plan/066-septa-l-check.md)**
  Fix the live speed drifting before a stop is known.
- **68. [Finding switches in the track](docs/plan/068-switches.md)**
  Find switches from the jolt and the sideways shift together.
- **70. [Stops from location and the live schedule](docs/plan/070-stops-from-location-and-schedule.md)**
  Count a stop where the train slows at a mapped station on the track.

### From before the numbered items

These come from the older sessions' own lists, and nobody has rechecked whether they're still wanted.

- [2026-10-20 next steps 5 and 6](docs/plan/findings-2026-10-20-first-subway-rides.md): classify CBTC and automatic or manual driving, and add a pressure grade term.
- [2026-10-20 open list](docs/plan/findings-2026-10-20-first-subway-rides.md): check the GNSS bit positions and both frequencies on the phone's own log.
- [2026-10-21 item 6](docs/plan/session-2026-10-21.md): the rider's call on the position filter letting speed errors move the path.
- [2026-10-21 item 11](docs/plan/session-2026-10-21.md): update the app away from the computer with signed APKs from GitHub Releases.
- [2026-10-21 item 13](docs/plan/session-2026-10-21.md): ride the J or Z to see whether car beacons follow the car model or CBTC.
- [Verification](docs/plan/design.md): score the stop and door rules on newly tapped rides before retuning them.

## Completed

- **2.** [Curves in the IMU's speed](docs/plan/002-curves-in-the-imu-speed.md)
- **3.** [The line shown, and boarding from a platform](docs/plan/003-line-and-boarding-shown.md)
- **4.** [The cars and chimes shown](docs/plan/004-cars-and-chimes-shown.md)
- **5.** [Departures on the L](docs/plan/005-departures-on-the-l.md)
- **10.** [86 St's cell on the 1](docs/plan/010-tag-86-st-cell.md)
- **11.** [Cell service under the East River](docs/plan/011-east-river-cell-service.md)
- **12.** [The L's car beacons](docs/plan/012-l-car-beacons.md)
- **15.** [`just test-rust` passes again](docs/plan/015-test-rust-passes.md)
- **23.** [Graph, map, and replay with taps](docs/plan/023-graph-map-replay-taps.md)
- **27.** [The live speed underground](docs/plan/027-live-speed-underground.md)
- **29.** [GTFS-RT v2 feeds](docs/plan/029-gtfs-rt-v2.md)
- **38.** [Line names in the MTA's order](docs/plan/038-line-name-order.md)
- **39.** [More false stops on 0.1.18](docs/plan/039-more-false-stops.md)
- **46.** [Wrong chime family](docs/plan/046-wrong-chime-family.md)
- **47.** [Station cells gone for a stretch](docs/plan/047-station-cells-gone.md)
- **53.** [Stopped while moving, and GNSS ignored](docs/plan/053-stopped-while-moving.md)
- **54.** [GNSS gone or wrong on the 4 and 2](docs/plan/054-gnss-wrong-on-4-and-2.md)
- **59.** [The app's version with its date and time](docs/plan/059-version-with-date.md)
- **61.** [Fixes the phone guessed at 191 St](docs/plan/061-dead-reckoned-fixes.md)
- **71.** [Check that listing fewer stops isn't a regression](docs/plan/071-fewer-stops-regression-check.md)
- **72.** [The path underground](docs/plan/072-path-underground.md)
- **73.** [A car ride labeled as the subway](docs/plan/073-car-ride-as-subway.md)
- **74.** [No path from Penn Station](docs/plan/074-path-from-penn.md)
- **76.** [The graph](docs/plan/076-graph.md)
- **78.** [A ride's page](docs/plan/078-ride-page.md)
- **79.** [The past rides list](docs/plan/079-past-rides-list.md)
- **80.** [Speed jumps where a stop starts or ends](docs/plan/080-jumps-at-stops.md)
- **83.** [A summary of each ride](docs/plan/083-ride-summaries.md)
- **84.** [Average speed and times](docs/plan/084-average-speed-and-times.md)

## Design and history

- [Design](docs/plan/design.md): what the app records, how it stores it, how it analyzes it, and future flights.
- [Findings from the first subway rides](docs/plan/findings-2026-10-20-first-subway-rides.md): what each sensor showed underground.
- [Session of 2026-10-21](docs/plan/session-2026-10-21.md): the rider's decisions, early app versions, gotchas, and that session's own list.
- [Notes from 2026-10-23 to 24](docs/plan/session-2026-10-23-notes.md): app versions of the time, rides pulled, and the laptop's memory limit.

The full original wording of the plan, before it was rewritten,
is in commit `08449d8`, which moved it into `docs/plan/` verbatim.

## Keeping it this way

- **A new item** gets the next number, a file in `docs/plan/`, and a line under "Left to do" with its next step.
- **A new finding** goes in the item's file. Change the line here only if the next step changes.
- **A finished item**'s line moves to "Completed", without its next step. Its file starts with what fixed it, and the result.
