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
}
