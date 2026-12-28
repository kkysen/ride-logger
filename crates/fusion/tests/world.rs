//! A square outside New York, loaded beside New York's own stations and tracks: the SEPTA L's, from OpenStreetMap.
//! In its own process, since what's loaded is loaded for all of it.

use ride_fusion::stations::{Station, nearest, same_complex};
use ride_fusion::{track, world};

const SEPTA: &[u8] = include_bytes!("../../rail/tests/fixtures/septa.json");

fn at(lat: f64, lon: f64) -> &'static Station {
    nearest(lat, lon).unwrap().0
}

#[test]
fn stations_and_track_outside_new_york() {
    let columbus = at(40.768_25, -73.981_93);
    let square = ride_rail::square_of(39.95, -75.16).unwrap();
    let data = ride_rail::read_overpass(SEPTA).unwrap();
    let file = ride_rail::build(&data, square).0.encode().unwrap();
    world::load_files([file]).unwrap();

    let (st11, st13) = (at(39.9517, -75.1583), at(39.9524, -75.1625));
    assert_eq!([&st11.name, &st13.name], ["11th Street", "13th Street"]);
    assert_eq!(st11.lines, ["L"]);
    // Close enough to be one complex in New York, but they aren't.
    assert!(!same_complex(st11, st13) && same_complex(st11, st11));
    let between = track::between(st11, st13).unwrap().length_m();
    assert!((200.0..500.0).contains(&between), "{between}");

    // New York's are as they were, and one from before the square was loaded is still that station.
    assert_eq!(at(40.768_25, -73.981_93), columbus);
    assert!(same_complex(columbus, at(40.768_25, -73.981_93)));
    // A damaged file leaves what's loaded as it is.
    assert!(world::load_files([b"RIDERAIL".to_vec()]).is_err());
    assert_eq!(at(39.9517, -75.1583).name, "11th Street");

    // As the phone gets it: asked for in Philadelphia but not in New York, then kept, then not asked for again.
    let dir = tempfile::tempdir().unwrap();
    let (ride, cache) = (dir.path().join("ride"), dir.path().join("cache"));
    let philadelphia = (39.7517, -75.2583);
    assert_eq!(
        world::load_near(&ride, &cache, (40.75, -73.98)).unwrap(),
        []
    );
    assert_eq!(
        world::load_near(&ride, &cache, philadelphia).unwrap(),
        [square]
    );
    let answer = dir.path().join("answer.json");
    std::fs::write(&answer, SEPTA).unwrap();
    world::keep_answer(&ride, &cache, square, &answer).unwrap();
    assert_eq!(world::load_near(&ride, &cache, philadelphia).unwrap(), []);
    // The next ride takes it from the cache, and keeps its own copy to replay with.
    let next = dir.path().join("next");
    assert_eq!(world::load_near(&next, &cache, philadelphia).unwrap(), []);
    assert!(
        next.join(world::SESSION_RAIL_DIR)
            .join(square.file_name())
            .exists()
    );
    assert!(world::load_session(&next).is_empty());

    let map = world::map_files(&cache).unwrap();
    let read = |p| serde_json::from_slice::<serde_json::Value>(&std::fs::read(p).unwrap()).unwrap();
    let (tracks, lines) = (read(&map[0].tracks), read(&map[0].lines));
    assert_eq!(map.len(), 1);
    assert!(
        tracks["features"]
            .as_array()
            .unwrap()
            .iter()
            .any(|f| f["properties"]["tunnel"] == true)
    );
    let features = lines["features"].as_array().unwrap();
    assert!(
        features
            .iter()
            .any(|f| f["properties"]["color"].is_string())
    );
    assert!(
        features
            .iter()
            .any(|f| f["properties"]["name"] == "11th Street" && f["properties"]["routes"] == "L")
    );
}
