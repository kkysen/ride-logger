# Ride logger: the plan

Ride logger is a personal Android app that records train and bus rides with the highest-fidelity sensor data possible,
and works out the speed, stops, and lines from it, mostly offline.
This page lists what's left to do and what's done; each item's details are in its own file under `docs/plan/`,
and item numbers never change.

## Left to do

**Speed**

- 64. [Good speed underground](docs/plan/064-speed-underground.md): partly done
- 82. [Film out the window](docs/plan/082-film-out-the-window.md): not started
- 85. [Live speed late to reach 0 underground](docs/plan/085-live-speed-late-to-zero.md): not started
- 81. [Speed jumps between estimates](docs/plan/081-jumps-between-estimates.md): partly done
- 1. [Live speed underground with nothing holding it](docs/plan/001-live-speed-holds-underground.md): partly done
- 6. [Lorimer St dwell and Bedford Av's speed sign](docs/plan/006-lorimer-st-and-bedford-av.md): partly done
- 18. [The speed bound on trains](docs/plan/018-speed-bound.md): partly done
- 19. [Braking shows as accelerating](docs/plan/019-braking-reads-as-accelerating.md): partly done
- 27. [The live speed underground](docs/plan/027-live-speed-underground.md): partly done
- 28. [The trains' acceleration curves](docs/plan/028-acceleration-curves.md): partly done
- 33. [Walking speed far too high](docs/plan/033-walking-speed.md): partly done
- 43. [Live speed over 100 mph outdoors](docs/plan/043-runaway-speed-outdoors.md): partly done
- 49. [Speed rising before the pull is felt](docs/plan/049-speed-rising-before-pull.md): not started
- 52. [Live speed wrong, from notes](docs/plan/052-live-speed-from-notes.md): partly done

**Stops, stations, doors, and walking**

- 7. [Stops between stations](docs/plan/007-stops-between-stations.md): partly done
- 9. [Finding walks off trains](docs/plan/009-walk-offs.md): partly done
- 13. [The mistaken tap at Graham Av](docs/plan/013-mistaken-tap-at-graham-av.md): waiting on the rider
- 16. [Elevators and escalators](docs/plan/016-elevators-and-escalators.md): partly done
- 17. [Which entrance the rider used](docs/plan/017-station-entrances.md): waiting on the rider
- 24. [Wrong SMEE chime](docs/plan/024-wrong-smee-chime.md): partly done
- 26. [Labels from notes to learn from](docs/plan/026-labels-from-notes.md): unclear
- 30. [False stops between stations](docs/plan/030-false-stops-between-stations.md): partly done
- 31. [Stops above ground on the 5](docs/plan/031-elevated-stops-on-the-5.md): partly done
- 32. [Transfer held wrongly](docs/plan/032-transfer-held-wrongly.md): partly done
- 35. [Missing station cells](docs/plan/035-missing-station-cells.md): partly done
- 44. [Music playing and sound detection](docs/plan/044-music-and-sound-detection.md): not started
- 45. [Air brakes releasing as a departure cue](docs/plan/045-air-brake-release-cue.md): not started
- 46. [Wrong chime family](docs/plan/046-wrong-chime-family.md): not started
- 47. [Station cells gone for a stretch](docs/plan/047-station-cells-gone.md): unclear
- 53. [Stopped while moving, and GNSS ignored](docs/plan/053-stopped-while-moving.md): unclear
- 55. [Mid-tunnel stops missed or late](docs/plan/055-mid-tunnel-stops.md): partly done
- 56. [Tap and walk labels from notes](docs/plan/056-tap-and-walk-labels.md): partly done
- 62. [Stops with no station name above ground](docs/plan/062-stops-with-no-station.md): partly done
- 63. [168 St's missed departure](docs/plan/063-missed-departure-168-st.md): partly done
- 71. [Check that listing fewer stops isn't a regression](docs/plan/071-fewer-stops-regression-check.md): partly done

**Lines, routes, and transfers**

- 21. [Wrong lines and stations in the status](docs/plan/021-wrong-lines-and-stations.md): partly done
- 22. [Missed transfers and switches](docs/plan/022-missed-transfers.md): partly done
- 34. [The route from the feeds keeps being lost](docs/plan/034-route-lost-from-feeds.md): partly done
- 36. [Wrong car number and car model](docs/plan/036-wrong-car-number.md): unclear
- 37. [Lines from service patterns](docs/plan/037-lines-from-service-patterns.md): partly done
- 48. [The change to the D and the 1](docs/plan/048-change-to-the-d.md): not started

**Map and path**

- 8. [Track between stations](docs/plan/008-track-between-stations.md): partly done
- 20. [The live map underground](docs/plan/020-live-map-underground.md): partly done

**App screens and summaries**

- 51. [Times in the ride's own time zone](docs/plan/051-ride-time-zones.md): partly done
- 60. [The name and icon](docs/plan/060-name-and-icon.md): waiting on the rider
- 69. [The new screens and map](docs/plan/069-new-screens-and-map.md): waiting on the rider
- 75. [SEPTA L stops labeled on the graph](docs/plan/075-septa-stop-labels.md): partly done
- 77. [The map](docs/plan/077-map.md): waiting on the rider
- 83. [A summary of each ride](docs/plan/083-ride-summaries.md): being built
- 84. [Average speed and times](docs/plan/084-average-speed-and-times.md): built, not committed

**Recording, audio, storage, and performance**

- 14. [Past-ride replay, and its cost](docs/plan/014-past-ride-replay-speed.md): partly done
- 25. [Audio from every microphone](docs/plan/025-audio-recording.md): partly done
- 40. [A held train is a delay, and service alerts](docs/plan/040-held-train-and-alerts.md): partly done
- 41. [Live inputs arriving late](docs/plan/041-late-live-inputs.md): waiting on the rider
- 42. [Better lossless compression](docs/plan/042-compression.md): partly done
- 50. [Long rides' audio never recompressed](docs/plan/050-long-rides-recompression.md): partly done
- 57. [Speed, energy, and audio storage](docs/plan/057-speed-energy-storage.md): partly done
- 58. [A ride that can't be replayed](docs/plan/058-ride-that-cannot-replay.md): partly done
- 67. [Turning audio on and off mid-ride](docs/plan/067-audio-on-off.md): waiting on the rider

**Rides outside NYC, and the track**

- 65. [Rides outside the NYC subway](docs/plan/065-rides-outside-nyc.md): partly done
- 66. [The SEPTA L, first ride outside NYC](docs/plan/066-septa-l-check.md): partly done
- 68. [Finding switches in the track](docs/plan/068-switches.md): not started
- 70. [Stops from location and the live schedule](docs/plan/070-stops-from-location-and-schedule.md): partly done

### Older leftovers

These come from the older sessions' own lists, and nobody has rechecked whether they're still wanted.

- [2026-10-20 next steps 5 and 6](docs/plan/findings-2026-10-20-first-subway-rides.md): classify CBTC and automatic or manual driving, and add a pressure grade term.
- [2026-10-20 open list](docs/plan/findings-2026-10-20-first-subway-rides.md): check the GNSS bit positions and both frequencies on the phone's own log.
- [2026-10-21 item 6](docs/plan/session-2026-10-21.md): the rider's call on the position filter letting speed errors move the path.
- [2026-10-21 item 11](docs/plan/session-2026-10-21.md): update the app away from the computer with signed APKs from GitHub Releases.
- [2026-10-21 item 13](docs/plan/session-2026-10-21.md): ride the J or Z to see whether car beacons follow the car model or CBTC.
- [Verification](docs/plan/design.md): score the stop and door rules on newly tapped rides before retuning them.

## Completed

- 2. [Curves in the IMU's speed](docs/plan/002-curves-in-the-imu-speed.md)
- 3. [The line shown, and boarding from a platform](docs/plan/003-line-and-boarding-shown.md)
- 4. [The cars and chimes shown](docs/plan/004-cars-and-chimes-shown.md)
- 5. [Departures on the L](docs/plan/005-departures-on-the-l.md)
- 10. [86 St's cell on the 1](docs/plan/010-tag-86-st-cell.md)
- 11. [Cell service under the East River](docs/plan/011-east-river-cell-service.md)
- 12. [The L's car beacons](docs/plan/012-l-car-beacons.md)
- 15. [`just test-rust` passes again](docs/plan/015-test-rust-passes.md)
- 23. [Graph, map, and replay with taps](docs/plan/023-graph-map-replay-taps.md)
- 29. [GTFS-RT v2 feeds](docs/plan/029-gtfs-rt-v2.md)
- 38. [Line names in the MTA's order](docs/plan/038-line-name-order.md)
- 39. [More false stops on 0.1.18](docs/plan/039-more-false-stops.md)
- 54. [GNSS gone or wrong on the 4 and 2](docs/plan/054-gnss-wrong-on-4-and-2.md)
- 59. [The app's version with its date and time](docs/plan/059-version-with-date.md)
- 61. [Fixes the phone guessed at 191 St](docs/plan/061-dead-reckoned-fixes.md)
- 72. [The path underground](docs/plan/072-path-underground.md)
- 73. [A car ride labeled as the subway](docs/plan/073-car-ride-as-subway.md)
- 74. [No path from Penn Station](docs/plan/074-path-from-penn.md)
- 76. [The graph](docs/plan/076-graph.md)
- 78. [A ride's page](docs/plan/078-ride-page.md)
- 79. [The past rides list](docs/plan/079-past-rides-list.md)
- 80. [Speed jumps where a stop starts or ends](docs/plan/080-jumps-at-stops.md)

## Open items in detail

### Speed

#### [64. Good speed underground](docs/plan/064-speed-underground.md)
- **State:** Partly done.
- **Want:** Good speed underground.
- **Next:** Get something outside the IMU for long legs, and fix the filter's overconfidence.

#### [82. Film out the window](docs/plan/082-film-out-the-window.md)
- **State:** Not started.
- **Want:** Videos out the window, to calibrate the speed underground.
- **Next:** Add a record button, and film one clip to see whether the tunnel's columns show.

#### [85. Live speed late to reach 0 underground](docs/plan/085-live-speed-late-to-zero.md)
- **State:** Not started.
- **Want:** The live speed reaches 0 at a stop as fast as the finished one.
- **Next:** Find why the live speed is late.

#### [81. Speed jumps between estimates](docs/plan/081-jumps-between-estimates.md)
- **State:** Partly done.
- **Want:** The speed doesn't jump where one estimate takes over.
- **Next:** Work through the remaining jumps over 2.5 m/s.

#### [1. Live speed underground with nothing holding it](docs/plan/001-live-speed-holds-underground.md)
- **State:** Partly done.
- **Want:** Underground, the live speed should read 0 whenever the train stands.
- **Next:** Start the hold earlier: 73 of 107 tapped stops still reach over 10 mph during the dwell.

#### [6. Lorimer St dwell and Bedford Av's speed sign](docs/plan/006-lorimer-st-and-bedford-av.md)
- **State:** Partly done.
- **Want:** No early "stopped" at Lorimer St, and no speed rising while braking into Bedford Av.
- **Next:** Find what gets the travel axis's sign wrong; the live estimator was since replaced (item 64), so recheck.

#### [18. The speed bound on trains](docs/plan/018-speed-bound.md)
- **State:** Partly done.
- **Want:** Bound the speed by what trains can do, per segment, without cutting real coasting.
- **Next:** Add a grade term, and bound the speed off a leg too.

#### [19. Braking shows as accelerating](docs/plan/019-braking-reads-as-accelerating.md)
- **State:** Partly done.
- **Want:** Braking into a station should never show as speeding up.
- **Next:** Check on new rides, since the estimator was replaced; the travel axis at departures is still open.

#### [27. The live speed underground](docs/plan/027-live-speed-underground.md)
- **State:** Partly done.
- **Want:** A live speed underground that's right.
- **Next:** Recheck on new rides, since item 64 replaced the estimator.

#### [28. The trains' acceleration curves](docs/plan/028-acceleration-curves.md)
- **State:** Partly done.
- **Want:** Learn each train's acceleration and braking curves.
- **Next:** Ride more departures that separate CBTC from car model.

#### [33. Walking speed far too high](docs/plan/033-walking-speed.md)
- **State:** Partly done.
- **Want:** Walking never shows an absurd speed.
- **Next:** The rider decides whether offline should also hold the speed between trains.

#### [43. Live speed over 100 mph outdoors](docs/plan/043-runaway-speed-outdoors.md)
- **State:** Partly done.
- **Want:** No runaway speeds outdoors.
- **Next:** Look at the two rides that still read 30 to 51 mph over GNSS.

#### [49. Speed rising before the pull is felt](docs/plan/049-speed-rising-before-pull.md)
- **State:** Not started.
- **Want:** Answer why the speed starts climbing just before the pull is felt.
- **Next:** Trace what moves the live speed off 0 at that ride's departures.

#### [52. Live speed wrong, from notes](docs/plan/052-live-speed-from-notes.md)
- **State:** Partly done.
- **Want:** The live speed is believable, against the train's speedometer too.
- **Next:** Check the speedometer on another train, and the drift in steady running.

### Stops, stations, doors, and walking

#### [7. Stops between stations](docs/plan/007-stops-between-stations.md)
- **State:** Partly done.
- **Want:** Stops between stations should be told from station stops.
- **Next:** Try the time since the departure as one more cue, once more taps can check it.

#### [9. Finding walks off trains](docs/plan/009-walk-offs.md)
- **State:** Partly done.
- **Want:** Notice every time the rider walks off a train.
- **Next:** Look at the two misses that are left, and try using the car beacon fading.

#### [13. The mistaken tap at Graham Av](docs/plan/013-mistaken-tap-at-graham-av.md)
- **State:** Waiting on the rider.
- **Want:** The mistaken "train started" tap at Graham Av should be gone.
- **Next:** The rider deletes it in the app, under Past rides.

#### [16. Elevators and escalators](docs/plan/016-elevators-and-escalators.md)
- **State:** Partly done.
- **Want:** Elevators, stairs, and escalators are named only when real.
- **Next:** Stop the pressure noise showing as stairs, including on the 180 St platform.

#### [17. Which entrance the rider used](docs/plan/017-station-entrances.md)
- **State:** Waiting on the rider.
- **Want:** Say which station entrance was used.
- **Next:** The rider checks the prototype's results, then it moves into Rust.

#### [24. Wrong SMEE chime](docs/plan/024-wrong-smee-chime.md)
- **State:** Partly done.
- **Want:** The chime's car type should be right.
- **Next:** Add the N, Q, R, and W fleets, and find a better feature than pitch votes.

#### [26. Labels from notes to learn from](docs/plan/026-labels-from-notes.md)
- **State:** Unclear.
- **Want:** Learn from the things the rider noted, such as buses and parked trains.
- **Next:** Decide whether these labels are still to be used.

#### [30. False stops between stations](docs/plan/030-false-stops-between-stations.md)
- **State:** Partly done.
- **Want:** No false stops between stations.
- **Next:** Deal with door closings heard at speed.

#### [31. Stops above ground on the 5](docs/plan/031-elevated-stops-on-the-5.md)
- **State:** Partly done.
- **Want:** Stops above ground on the 5 are counted, with their dwell.
- **Next:** Check the 10:32 pm stop and the dwells, which the text doesn't say were fixed.

#### [32. Transfer held wrongly](docs/plan/032-transfer-held-wrongly.md)
- **State:** Partly done.
- **Want:** "Transfer" ends as soon as the rider is riding again.
- **Next:** Shorten the 20 to 50 s that remain after some departures.

#### [35. Missing station cells](docs/plan/035-missing-station-cells.md)
- **State:** Partly done.
- **Want:** Every station named, even where the cell is missing.
- **Next:** Name stations from other things when a whole run has no cell.

#### [44. Music playing and sound detection](docs/plan/044-music-and-sound-detection.md)
- **State:** Not started.
- **Want:** Music shouldn't upset the chime and door detectors.
- **Next:** Compare the detectors with the taps over the stretch with music.

#### [45. Air brakes releasing as a departure cue](docs/plan/045-air-brake-release-cue.md)
- **State:** Not started.
- **Want:** Use the air brakes releasing as a sign the train is about to move.
- **Next:** Find the sound before the tapped starts on Mon Nov 9, 4:16 pm.

#### [46. Wrong chime family](docs/plan/046-wrong-chime-family.md)
- **State:** Not started.
- **Want:** An R160 shouldn't be called a SMEE chime.
- **Next:** Use the two noted rides as labels for item 24.

#### [47. Station cells gone for a stretch](docs/plan/047-station-cells-gone.md)
- **State:** Unclear.
- **Want:** Stations still named when the cell is gone.
- **Next:** Nothing separate from item 35.

#### [53. Stopped while moving, and GNSS ignored](docs/plan/053-stopped-while-moving.md)
- **State:** Unclear.
- **Want:** Never show "stopped" while GNSS says the train is moving.
- **Next:** Nothing, unless it happens again; the replay no longer shows it.

#### [55. Mid-tunnel stops missed or late](docs/plan/055-mid-tunnel-stops.md)
- **State:** Partly done.
- **Want:** Mid-tunnel stops are found live.
- **Next:** Fix the live speed missing the first tunnel stop on Sun Nov 15.

#### [56. Tap and walk labels from notes](docs/plan/056-tap-and-walk-labels.md)
- **State:** Partly done.
- **Want:** Walking between cars doesn't look like getting off.
- **Next:** Handle walking through the train that begins before it leaves.

#### [62. Stops with no station name above ground](docs/plan/062-stops-with-no-station.md)
- **State:** Partly done.
- **Want:** Every stop has a station name.
- **Next:** Let the riding line choose between stations that are close together.

#### [63. 168 St's missed departure](docs/plan/063-missed-departure-168-st.md)
- **State:** Partly done.
- **Want:** No departure or stop missed, as at 168 St and 157 St.
- **Next:** Show such stops sooner, and time the late ones better.

#### [71. Check that listing fewer stops isn't a regression](docs/plan/071-fewer-stops-regression-check.md)
- **State:** Partly done.
- **Want:** Listing fewer stops isn't a regression.
- **Next:** Settle the four uncertain bus dwells.

### Lines, routes, and transfers

#### [21. Wrong lines and stations in the status](docs/plan/021-wrong-lines-and-stations.md)
- **State:** Partly done.
- **Want:** Only name lines that serve the station, and name the right station.
- **Next:** Stop the bus on Astoria Blvd counting as the subway, and fix stations named from a cell at speed.

#### [22. Missed transfers and switches](docs/plan/022-missed-transfers.md)
- **State:** Partly done.
- **Want:** Notice every transfer, including across a platform.
- **Next:** Find a sensor sign of a cross-platform change, and show it live.

#### [34. The route from the feeds keeps being lost](docs/plan/034-route-lost-from-feeds.md)
- **State:** Partly done.
- **Want:** Keep the route from the feeds instead of losing it.
- **Next:** Match at the whole station complex until the riding lines pick a platform.

#### [36. Wrong car number and car model](docs/plan/036-wrong-car-number.md)
- **State:** Unclear.
- **Want:** The car's number and model should be right.
- **Next:** Check the R62 shown on an R142 2 train, which the text doesn't say was fixed.

#### [37. Lines from service patterns](docs/plan/037-lines-from-service-patterns.md)
- **State:** Partly done.
- **Want:** Lines reflect what runs that day, local or express.
- **Next:** Without the feeds, the schedule only rules lines out; it could also add lines running off pattern.

#### [48. The change to the D and the 1](docs/plan/048-change-to-the-d.md)
- **State:** Not started.
- **Want:** The change to the D, then the 1, should show.
- **Next:** Check that ride's status and walking.

### Map and path

#### [8. Track between stations](docs/plan/008-track-between-stations.md)
- **State:** Partly done.
- **Want:** Use the track's shape between stations for the map, speed, and distance.
- **Next:** Hold the live speed to the track, draw it on the live map, and add the MTA data's licensing note.

#### [20. The live map underground](docs/plan/020-live-map-underground.md)
- **State:** Partly done.
- **Want:** The live map follows the train underground.
- **Next:** Check it on the phone, and fix the in-progress leg leading or lagging by up to 1 km.

### App screens and summaries

#### [51. Times in the ride's own time zone](docs/plan/051-ride-time-zones.md)
- **State:** Partly done.
- **Want:** Times in the ride's own time zone.
- **Next:** Test the time zone change receiver on the phone.

#### [60. The name and icon](docs/plan/060-name-and-icon.md)
- **State:** Waiting on the rider.
- **Want:** The project is called `ride-logger` everywhere.
- **Next:** The rider runs the move of the laptop's folder.

#### [69. The new screens and map](docs/plan/069-new-screens-and-map.md)
- **State:** Waiting on the rider.
- **Want:** Easier buttons and a prettier map with tracks.
- **Next:** Try it on the phone, and decide about the old saved tiles.

#### [75. SEPTA L stops labeled on the graph](docs/plan/075-septa-stop-labels.md)
- **State:** Partly done.
- **Want:** Stations named on the graph outside NYC.
- **Next:** Try the app downloading the map itself.

#### [77. The map](docs/plan/077-map.md)
- **State:** Waiting on the rider.
- **Want:** A readable map with draggable points and arrows.
- **Next:** Check dragging and the arrows on the phone.

#### [83. A summary of each ride](docs/plan/083-ride-summaries.md)
- **State:** Being built.
- **Want:** A summary of each ride with route bullets.
- **Next:** Finish it.

#### [84. Average speed and times](docs/plan/084-average-speed-and-times.md)
- **State:** Built, not committed.
- **Want:** Average speed on the vehicle by default, and times that add up.
- **Next:** Commit it.

### Recording, audio, storage, and performance

#### [14. Past-ride replay, and its cost](docs/plan/014-past-ride-replay-speed.md)
- **State:** Partly done.
- **Want:** Past rides replay quickly, and live smoothing doesn't get slow or memory hungry.
- **Next:** Fix the backward pass reaching 45 minutes back, then retry the cheaper live smoothing.

#### [25. Audio from every microphone](docs/plan/025-audio-recording.md)
- **State:** Partly done.
- **Want:** Record every microphone, losslessly.
- **Next:** Add a check for two channels that are one microphone.

#### [40. A held train is a delay, and service alerts](docs/plan/040-held-train-and-alerts.md)
- **State:** Partly done.
- **Want:** A held train shows as one delay, with its alert.
- **Next:** Check the recorded alerts on the next ride, then show them live.

#### [41. Live inputs arriving late](docs/plan/041-late-live-inputs.md)
- **State:** Waiting on the rider.
- **Want:** Live inputs shouldn't arrive late and differ from a replay.
- **Next:** Choose a longer settle time, or a shorter Bluetooth report delay, for the car beacons.

#### [42. Better lossless compression](docs/plan/042-compression.md)
- **State:** Partly done.
- **Want:** Smaller storage, bit for bit, plus a small lossy phone copy.
- **Next:** Repack the phone's rides when it's connected, and have the rider listen to the Opus clips.

#### [50. Long rides' audio never recompressed](docs/plan/050-long-rides-recompression.md)
- **State:** Partly done.
- **Want:** Every long ride's audio is recompressed.
- **Next:** Compute the content hash while recording, and time it on the phone.

#### [57. Speed, energy, and audio storage](docs/plan/057-speed-energy-storage.md)
- **State:** Partly done.
- **Want:** Less energy and storage use.
- **Next:** Measure battery on a ride, and decide on repacking older rides.

#### [58. A ride that can't be replayed](docs/plan/058-ride-that-cannot-replay.md)
- **State:** Partly done.
- **Want:** The ride with a cut-short orbit file solves its raw GNSS.
- **Next:** Download that day's orbits with `just orbits`.

#### [67. Turning audio on and off mid-ride](docs/plan/067-audio-on-off.md)
- **State:** Waiting on the rider.
- **Want:** Turn audio on and off during a recording.
- **Next:** Check it on the phone.

### Rides outside NYC, and the track

#### [65. Rides outside the NYC subway](docs/plan/065-rides-outside-nyc.md)
- **State:** Partly done.
- **Want:** Rides outside NYC, such as Amtrak, with their own stations and speed limits.
- **Next:** Pick the region's lines, feeds, chimes, and caps by where the ride is.

#### [66. The SEPTA L, first ride outside NYC](docs/plan/066-septa-l-check.md)
- **State:** Partly done.
- **Want:** Good speed and stops on the SEPTA L.
- **Next:** Fix the live speed drifting before a stop is known.

#### [68. Finding switches in the track](docs/plan/068-switches.md)
- **State:** Not started.
- **Want:** Find the switches, which tell which track the train is on.
- **Next:** Find switches from the jolt and the sideways shift together.

#### [70. Stops from location and the live schedule](docs/plan/070-stops-from-location-and-schedule.md)
- **State:** Partly done.
- **Want:** Estimate stops from location and the live schedule too.
- **Next:** Count a stop where the train slows at a mapped station on the track.

## Design and history

- [Design](docs/plan/design.md): what the app records, how it stores it, how it analyzes it, and future flights.
- [Findings from the first subway rides](docs/plan/findings-2026-10-20-first-subway-rides.md): what each sensor showed underground.
- [Session of 2026-10-21](docs/plan/session-2026-10-21.md): the rider's decisions, early app versions, gotchas, and that session's own list.
- [Notes from 2026-10-23 to 24](docs/plan/session-2026-10-23-notes.md): app versions of the time, rides pulled, and the laptop's memory limit.

The full original wording of the plan, before it was rewritten,
is in commit `572c999`, which moved it into `docs/plan/` verbatim.

## Keeping it this way

- **A new item** gets the next number, a file `docs/plan/NNN-short-name.md`,
  a line under "Left to do", and a short block under its area.
- **A new finding** goes in the item's file, not here. Say what it means for the item's state,
  and update its State, Want, and Next here.
- **A finished item** moves to "Completed": remove its line and block,
  and start its file with what fixed it and the result.
