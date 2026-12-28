//! Regions built from real and made-up data.

use ride_rail::{
    ElementId, Kind, Member, Node, OsmData, Region, Relation, Report, Square, Tags, Way, build,
    join, meters, overpass_query, read_overpass, select, square_of, write_overpass,
};

const SEPTA: &[u8] = include_bytes!("fixtures/septa.json");

fn philadelphia() -> Square {
    square_of(39.95, -75.16).unwrap()
}

/// Each shape's stops by name, and the meters between them.
fn stops<'a>(region: &'a Region, line: &str) -> Vec<Vec<(&'a str, f64)>> {
    region
        .shapes
        .iter()
        .filter(|s| region.lines[s.line].name == line)
        .map(|s| {
            let mut last = 0.0;
            s.stops
                .iter()
                .map(|stop| {
                    let from = std::mem::replace(&mut last, s.along[stop.point]);
                    (&*region.stations[stop.station].name, last - from)
                })
                .collect()
        })
        .collect()
}

#[test]
fn septa() {
    let data = read_overpass(SEPTA).unwrap();
    let (region, report) = build(&data, philadelphia());
    assert_eq!(report.gaps + report.routes_broken, 0, "{report:?}");

    let shapes = stops(&region, "L");
    assert_eq!(shapes.len(), 1, "both directions are one shape");
    assert_eq!(shapes[0].len(), 25);
    let mut names: Vec<&str> = shapes[0].iter().map(|s| s.0).collect();
    if names[0].starts_with("Erie") {
        names.reverse();
    }
    let first = names.iter().position(|n| *n == "52nd Street").unwrap();
    let wanted = ["52", "46", "40", "34", "30", "15", "13", "11", "8", "5"];
    for (name, number) in names[first..].iter().zip(wanted) {
        let digits: String = name.chars().take_while(char::is_ascii_digit).collect();
        assert_eq!(digits, number);
    }
    for (name, meters) in &shapes[0][1..] {
        assert!((200.0..1700.0).contains(meters), "{name}: {meters}");
    }

    let line = region.lines.iter().find(|l| l.name == "T1").unwrap();
    assert_eq!(line.kind, Kind::Tram);
    assert_eq!(line.id, "tram/SEPTA/T1");
    let near = |s: &&ride_rail::Shape| {
        s.points
            .iter()
            .any(|&p| meters(p, (39.9558, -75.1943)) < 50.0)
    };
    assert!(region.shapes.iter().filter(near).count() > 0);
    // The T stops at the L's own station.
    let station = region.stations.iter().find(|s| s.name == "15th Street");
    assert_eq!(station.unwrap().lines.len(), 2);
    assert!(region.tracks.iter().any(|t| t.underground));
}

#[test]
fn the_same_however_it_is_read() {
    let data = read_overpass(SEPTA).unwrap();
    let selected = select(&data, philadelphia());
    assert_eq!(select(&selected, philadelphia()), selected);

    let mut json = Vec::new();
    write_overpass(&selected, &mut json).unwrap();
    let mut again = read_overpass(&json[..]).unwrap();
    assert_eq!(again, selected);
    // Overpass's order is its own.
    again.nodes.reverse();
    again.ways.reverse();
    again.relations.reverse();
    let file = |data: &OsmData| build(data, philadelphia()).0.encode().unwrap();
    assert_eq!(file(&data), file(&again));
    let region = build(&data, philadelphia()).0;
    assert_eq!(Region::decode(&file(&data)).unwrap(), region);
}

/// A line east along latitude 40.2, with a node each 0.01 degrees (about 850 m).
struct Made {
    data: OsmData,
}

impl Made {
    /// Ways of ten segments each, for `segments` in all from longitude `west`.
    fn new(west: f64, segments: i64) -> Made {
        let mut data = OsmData::default();
        for i in 0..=segments {
            data.nodes.push(Node {
                id: i + 1,
                at: (402_000_000, ((west + i as f64 * 0.01) * 1e7).round() as i32),
                tags: Tags::default(),
            });
        }
        for w in 0..segments / 10 {
            data.ways.push(Way {
                id: w + 1,
                nodes: (w * 10 + 1..=w * 10 + 11).collect(),
                tags: Tags::new([("railway", "rail"), ("maxspeed", "50 mph")]),
            });
        }
        Made { data }
    }

    /// Stops at nodes, named by them, on every way in the order given.
    fn route(mut self, id: i64, nodes: &[i64], ways: &[i64]) -> Made {
        for &n in nodes {
            let name = format!("Stop {n}");
            self.data.nodes[n as usize - 1].tags =
                Tags::new([("railway", "stop"), ("name", &*name)]);
        }
        let member = |id: ElementId, role: &str| Member {
            id,
            role: role.into(),
        };
        self.data.relations.push(Relation {
            id,
            members: nodes
                .iter()
                .map(|&n| member(ElementId::Node(n), "stop"))
                .chain(ways.iter().map(|&w| member(ElementId::Way(w), "")))
                .collect(),
            tags: Tags::new([
                ("type", "route"),
                ("route", "train"),
                ("network", "Made"),
                ("ref", "M"),
            ]),
        });
        self
    }

    fn build(&self, lon: f64) -> (Region, Report) {
        build(&self.data, square_of(40.2, lon).unwrap())
    }
}

fn names<'a>(region: &'a Region, line: &str) -> Vec<Vec<&'a str>> {
    let shapes = stops(region, line);
    shapes
        .into_iter()
        .map(|s| s.into_iter().map(|s| s.0).collect())
        .collect()
}

#[test]
fn ways_in_any_order() {
    let made = Made::new(-74.45, 40).route(1, &[3, 14, 25, 38], &[3, 1, 4, 2, 2]);
    let (region, report) = made.build(-74.3);
    assert_eq!(
        names(&region, "M"),
        [["Stop 3", "Stop 14", "Stop 25", "Stop 38"]]
    );
    assert_eq!(report.gaps, 0);
    let track = &region.tracks[..];
    assert_eq!(track.len(), 1, "one straight track");
    assert_eq!(track[0].points.len(), 2);
    assert_eq!(track[0].max_speed, Some(22.35));
    let length = region.shapes[0].along.last().unwrap();
    assert!((length - 35.0 * 849.3).abs() < 20.0, "{length}");
}

#[test]
fn missing_from_the_route_but_not_the_map() {
    let made = Made::new(-74.45, 40).route(1, &[3, 38], &[1, 2, 4]);
    let (region, report) = made.build(-74.3);
    assert_eq!(report.gaps, 0);
    assert!(region.shapes[0].gaps.is_empty());
}

#[test]
fn reversed_and_shorter_routes_are_the_same_shape() {
    let made = Made::new(-74.45, 40)
        .route(1, &[3, 14, 25, 38], &[1, 2, 3, 4])
        .route(2, &[38, 25, 14, 3], &[4, 3, 2, 1])
        .route(3, &[25, 14], &[2, 3])
        .route(4, &[3, 25], &[1, 2, 3]);
    let (region, _) = made.build(-74.3);
    assert_eq!(region.shapes.len(), 2);
    assert_eq!(region.shapes[0].relations, [1, 2, 3]);
    assert_eq!(names(&region, "M")[1], ["Stop 3", "Stop 25"]);
}

#[test]
fn squares_join() {
    // Four squares: from -75.0 to -73.0, with the stops in the middle over 100 km apart.
    let stops = [3, 20, 170, 195];
    let ways: Vec<i64> = (1..=20).collect();
    let made = Made::new(-75.0, 200).route(1, &stops, &ways);
    let regions: Vec<Region> = [-74.9, -74.4, -73.9, -73.4]
        .iter()
        .map(|&lon| made.build(lon).0)
        .collect();
    let inside = names(&regions[1], "M");
    assert_eq!(
        inside,
        [["Stop 20", "Stop 170"]],
        "the train passes through"
    );
    assert!(!regions[0].shapes[0].gaps.is_empty());
    // In any order.
    for order in [[0, 1, 2, 3], [3, 1, 0, 2], [2, 0, 3, 1]] {
        let region = join(&order.map(|i| regions[i].clone()));
        assert_eq!(region.shapes.len(), 1);
        let shape = &region.shapes[0];
        assert_eq!(shape.stops.len(), 4);
        assert!(shape.gaps.is_empty(), "{order:?}");
        let length = shape.along.last().unwrap();
        assert!((length - 192.0 * 849.3).abs() < 50.0, "{length}");
        assert_eq!(region.stations.len(), 4);
        assert_eq!(region.squares.len(), 4);
    }
}

#[test]
fn broken_data() {
    let made = Made::new(-74.45, 40)
        .route(1, &[3, 14], &[99])
        .route(2, &[], &[1])
        .route(3, &[3, 14, 38], &[1, 2, 4]);
    let mut data = made.data;
    // A way that's gone, one of nodes that are gone, one of a single node, and one that's abandoned.
    data.ways.remove(2);
    for (id, nodes, tags) in [
        (50, vec![1000, 1001], vec![("railway", "rail")]),
        (51, vec![5], vec![("railway", "rail")]),
        (52, vec![], vec![("railway", "rail")]),
        (
            53,
            vec![21, 31],
            vec![("railway", "rail"), ("abandoned", "yes")],
        ),
        (
            54,
            vec![21, 31],
            vec![("railway", "construction"), ("construction", "rail")],
        ),
    ] {
        data.ways.push(Way {
            id,
            nodes,
            tags: Tags::new(tags),
        });
    }
    // A relation of itself.
    data.relations.push(Relation {
        id: 9,
        members: vec![Member {
            id: ElementId::Relation(9),
            role: "".into(),
        }],
        tags: Tags::new([("type", "route"), ("route", "train")]),
    });
    let (region, report) = build(&data, square_of(40.2, -74.3).unwrap());
    // Stop 38 is past the missing way, over a kilometer on.
    assert_eq!(names(&region, "M"), [["Stop 3", "Stop 14"]]);
    assert_eq!(report.routes, 2);
    assert_eq!(report.routes_without_stops, 1);
    assert_eq!(report.routes_broken, 1);
    assert_eq!(region.tracks.len(), 2);
    let empty = build(&OsmData::default(), square_of(0.0, 0.0).unwrap()).0;
    assert_eq!(Region::decode(&empty.encode().unwrap()).unwrap(), empty);
}

#[test]
fn bad_answers() {
    let cut_short = r#"{"elements": [], "remark": "runtime error: Query timed out in \"query\""}"#;
    let error = read_overpass(cut_short.as_bytes()).unwrap_err();
    assert!(error.to_string().contains("timed out"));
    for bad in ["", "<html>", "{}", r#"{"elements": 3}"#] {
        assert!(read_overpass(bad.as_bytes()).is_err(), "{bad}");
    }
    // Unknown kinds and places that aren't on Earth are left out.
    let odd = r#"{"version": 0.6, "elements": [{"type": "area", "id": 1}, {"type": "node", "id": 2, "lat": 200, "lon": 0},
        {"type": "node", "id": 3, "lat": 1.5, "lon": -2.25, "tags": {"name": "Caf\u00e9", "height": "3"}}]}"#;
    let data = read_overpass(odd.as_bytes()).unwrap();
    assert_eq!(data.nodes.len(), 1);
    assert_eq!(data.nodes[0].at, (15_000_000, -22_500_000));
    assert_eq!(data.nodes[0].tags, Tags::new([("name", "Caf\u{e9}")]));
}

#[test]
fn squares() {
    let square = square_of(40.7, -73.9).unwrap();
    assert_eq!(square.file_name(), "rail-n4050w07400.bin");
    let b = square.bounds();
    assert_eq!(
        (b.south, b.west, b.north, b.east),
        (40.5, -74.0, 41.0, -73.5)
    );
    assert_eq!(square_of(b.south, b.west), Some(square), "its own corner");
    assert_eq!(
        square_of(-33.9, 151.2).unwrap().file_name(),
        "rail-s3400e15100.bin"
    );
    assert_eq!(square_of(0.0, 180.0), square_of(0.0, -180.0));
    assert_eq!(square_of(90.0, 0.0), square_of(89.9, 0.0));
    assert_eq!(square_of(f64::NAN, 0.0), None);
    assert_eq!(square_of(91.0, 0.0), None);
    assert!(overpass_query(square).contains("(40.5,-74,41,-73.5)"));
}
