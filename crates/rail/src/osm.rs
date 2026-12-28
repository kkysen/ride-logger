//! OpenStreetMap elements as both readers fill them, and Overpass: its query and its JSON.

use std::borrow::Cow;
use std::fmt;
use std::io::{Read, Write};

use anyhow::{Context, Result, bail};
use serde::de::{IgnoredAny, MapAccess, SeqAccess, Visitor};
use serde::ser::SerializeMap;
use serde::{Deserialize, Deserializer, Serialize, Serializer};

use crate::geo::E7;
use crate::square::{Bounds, Square};

/// The only tags kept, so the rest take no memory.
const KEYS: &[&str] = &[
    "abandoned",
    "area",
    "colour",
    "construction",
    "disused",
    "location",
    "maxspeed",
    "name",
    "network",
    "operator",
    "planned",
    "proposed",
    "public_transport",
    "railway",
    "ref",
    "route",
    "route_master",
    "service",
    "state",
    "tunnel",
    "type",
    "uic_ref",
    "usage",
];

/// `railway` values that are track in use. `rail` and `narrow_gauge` are both trains.
pub(crate) const TRACK: &[&str] = &[
    "rail",
    "subway",
    "light_rail",
    "tram",
    "narrow_gauge",
    "monorail",
    "funicular",
];

/// `route` values that are rail.
pub(crate) const ROUTES: &[&str] = &[
    "subway",
    "light_rail",
    "tram",
    "train",
    "monorail",
    "funicular",
];

/// `railway` values that are a station by themselves.
pub(crate) const STATIONS: &[&str] = &["station", "halt", "tram_stop"];

/// More than any square needs (New York's has 0.2 million): past this, the answer isn't one square's.
const MAX_ELEMENTS: usize = 4_000_000;

/// An element's tags, only those this crate uses.
#[derive(Clone, Debug, Default, PartialEq, Eq)]
pub struct Tags(Vec<(&'static str, Box<str>)>);

impl Tags {
    pub fn new<'a>(tags: impl IntoIterator<Item = (&'a str, &'a str)>) -> Tags {
        let mut out = Tags::default();
        for (key, value) in tags {
            out.add(key, value);
        }
        out.0.sort_unstable();
        out
    }

    fn add(&mut self, key: &str, value: &str) {
        if let Ok(i) = KEYS.binary_search(&key) {
            self.0.push((KEYS[i], value.into()));
        }
    }

    /// The value, unless it's missing or blank.
    pub fn get(&self, key: &str) -> Option<&str> {
        let (_, value) = self.0.iter().find(|(k, _)| *k == key)?;
        Some(value.trim()).filter(|v| !v.is_empty())
    }

    pub(crate) fn is(&self, key: &str, values: &[&str]) -> bool {
        self.get(key).is_some_and(|v| values.contains(&v))
    }

    /// Whether it's the outline of a platform.
    pub(crate) fn platform_outline(&self) -> bool {
        self.is("type", &["multipolygon"])
            && (self.is("railway", &["platform"]) || self.is("public_transport", &["platform"]))
    }

    /// Whether the key is there and isn't `no`.
    pub(crate) fn yes(&self, key: &str) -> bool {
        self.get(key).is_some_and(|v| v != "no")
    }

    /// Whether it's marked as not in use, or not yet.
    pub(crate) fn out_of_use(&self) -> bool {
        [
            "abandoned",
            "disused",
            "construction",
            "proposed",
            "planned",
        ]
        .iter()
        .any(|key| self.yes(key))
            || self.is(
                "state",
                &["proposed", "construction", "abandoned", "disused"],
            )
    }
}

/// An element, across the three kinds, which number theirs separately.
#[derive(Clone, Copy, Debug, PartialEq, Eq, Hash, PartialOrd, Ord)]
pub enum ElementId {
    Node(i64),
    Way(i64),
    Relation(i64),
}

#[derive(Clone, Debug, PartialEq, Eq)]
pub struct Node {
    pub id: i64,
    /// Latitude and longitude in 1e-7 degrees, OpenStreetMap's own precision.
    pub at: E7,
    pub tags: Tags,
}

#[derive(Clone, Debug, PartialEq, Eq)]
pub struct Way {
    pub id: i64,
    pub nodes: Vec<i64>,
    pub tags: Tags,
}

#[derive(Clone, Debug, PartialEq, Eq)]
pub struct Member {
    pub id: ElementId,
    pub role: Box<str>,
}

#[derive(Clone, Debug, PartialEq, Eq)]
pub struct Relation {
    pub id: i64,
    pub members: Vec<Member>,
    pub tags: Tags,
}

/// OpenStreetMap elements. References to elements that aren't here are fine: extracts are cut at borders.
#[derive(Clone, Debug, Default, PartialEq, Eq)]
pub struct OsmData {
    pub nodes: Vec<Node>,
    pub ways: Vec<Way>,
    pub relations: Vec<Relation>,
}

impl OsmData {
    /// Sorts by ID and drops repeats, which the lookups below need.
    pub fn normalize(&mut self) {
        self.nodes.sort_by_key(|n| n.id);
        self.nodes.dedup_by_key(|n| n.id);
        self.ways.sort_by_key(|w| w.id);
        self.ways.dedup_by_key(|w| w.id);
        self.relations.sort_by_key(|r| r.id);
        self.relations.dedup_by_key(|r| r.id);
    }

    pub(crate) fn node(&self, id: i64) -> Option<&Node> {
        let i = self.nodes.binary_search_by_key(&id, |n| n.id).ok()?;
        Some(&self.nodes[i])
    }

    pub(crate) fn way_index(&self, id: i64) -> Option<usize> {
        self.ways.binary_search_by_key(&id, |w| w.id).ok()
    }

    pub(crate) fn relation(&self, id: i64) -> Option<&Relation> {
        let i = self.relations.binary_search_by_key(&id, |r| r.id).ok()?;
        Some(&self.relations[i])
    }

    pub(crate) fn tags(&self, id: ElementId) -> Option<&Tags> {
        match id {
            ElementId::Node(id) => Some(&self.node(id)?.tags),
            ElementId::Way(id) => Some(&self.ways[self.way_index(id)?].tags),
            ElementId::Relation(id) => Some(&self.relation(id)?.tags),
        }
    }

    /// The middle of an element's bounds; none if no node of it is here.
    pub(crate) fn middle(&self, id: ElementId) -> Option<E7> {
        let mut nodes: Vec<E7> = Vec::new();
        let mut add_way = |id: i64| {
            if let Some(i) = self.way_index(id) {
                nodes.extend(
                    self.ways[i]
                        .nodes
                        .iter()
                        .filter_map(|&n| Some(self.node(n)?.at)),
                );
            }
        };
        match id {
            ElementId::Node(id) => return Some(self.node(id)?.at),
            ElementId::Way(id) => add_way(id),
            ElementId::Relation(id) => {
                for m in &self.relation(id)?.members {
                    if let ElementId::Way(id) = m.id {
                        add_way(id);
                    }
                }
            }
        }
        let middle = |values: &dyn Fn(&E7) -> i32| {
            let min = nodes.iter().map(values).min()?;
            let max = nodes.iter().map(values).max()?;
            Some(((i64::from(min) + i64::from(max)) / 2) as i32)
        };
        Some((middle(&|p| p.0)?, middle(&|p| p.1)?))
    }
}

/// The Overpass query for everything [`crate::build`] uses of a square.
/// [`crate::select`] makes the same choices from any larger data; change both together.
///
/// Track is the square's, with the routes on it, and those routes' track up to a margin past the square.
/// Routes' stops are all fetched, however far, since they're few and the next stop can be past the margin.
pub fn overpass_query(square: Square) -> String {
    let bbox = |b: Bounds| format!("({},{},{},{})", b.south, b.west, b.north, b.east);
    let inside = bbox(square.bounds());
    let near = bbox(square.bounds().padded());
    let track = TRACK.join("|");
    let routes = ROUTES.join("|");
    let stations = STATIONS.join("|");
    format!(
        r#"[out:json][timeout:180];
way["railway"~"^({track})$"]{inside}->.track;
rel(bw.track)["type"="route"]["route"~"^({routes})$"]->.routes;
way(r.routes){near}->.routeWays;
node(r.routes)->.stops;
nwr["railway"~"^({stations})$"]{near}->.stations;
(rel.stations;rel(r.routes)["type"="multipolygon"][~"^(railway|public_transport)$"~"^platform$"];)->.outlines;
way(r.outlines){near}->.outlineWays;
(way.stations;way.track;way.routeWays;way.outlineWays;)->.ways;
(node.stations;node.stops;)->.points;
(rel(bn.points)["public_transport"="stop_area"];rel(bw.ways)["public_transport"="stop_area"];rel(br.outlines)["public_transport"="stop_area"];)->.areas;
rel(br.routes)["type"="route_master"]->.masters;
node(w.ways)->.wayNodes;
(.wayNodes;.points;.ways;.routes;.outlines;.areas;.masters;);
out body qt;
"#
    )
}

/// Reads Overpass JSON (`out body`, with the ways' nodes).
/// An answer cut short by the server's time or memory limit is an error, though it comes as a success.
pub fn read_overpass(json: impl Read) -> Result<OsmData> {
    let answer: Answer = serde_json::from_reader(std::io::BufReader::with_capacity(1 << 16, json))
        .context("Overpass JSON")?;
    if let Some(remark) = answer.remark.filter(|r| r.contains("error")) {
        bail!("Overpass: {remark}");
    }
    let mut data = answer.elements.context("Overpass JSON: no elements")?.0;
    data.normalize();
    Ok(data)
}

/// Writes the data as Overpass would answer it, for fixtures and comparisons.
pub fn write_overpass(data: &OsmData, out: impl Write) -> Result<()> {
    let mut elements = Vec::new();
    for n in &data.nodes {
        elements.push(Element {
            lat: Some(f64::from(n.at.0) / 1e7),
            lon: Some(f64::from(n.at.1) / 1e7),
            tags: Cow::Borrowed(&n.tags),
            ..Element::new("node", n.id)
        });
    }
    for w in &data.ways {
        elements.push(Element {
            nodes: Cow::Borrowed(&w.nodes),
            tags: Cow::Borrowed(&w.tags),
            ..Element::new("way", w.id)
        });
    }
    for r in &data.relations {
        let members = r.members.iter().map(|m| {
            let (kind, id) = match m.id {
                ElementId::Node(id) => ("node", id),
                ElementId::Way(id) => ("way", id),
                ElementId::Relation(id) => ("relation", id),
            };
            JsonMember {
                kind: kind.into(),
                id,
                role: Cow::Borrowed(&m.role),
            }
        });
        elements.push(Element {
            members: members.collect(),
            tags: Cow::Borrowed(&r.tags),
            ..Element::new("relation", r.id)
        });
    }
    #[derive(Serialize)]
    struct Out<'a> {
        elements: Vec<Element<'a>>,
    }
    serde_json::to_writer(out, &Out { elements })?;
    Ok(())
}

#[derive(Deserialize)]
struct Answer {
    elements: Option<Elements>,
    remark: Option<String>,
}

#[derive(Serialize, Deserialize)]
struct Element<'a> {
    #[serde(rename = "type")]
    kind: Cow<'a, str>,
    #[serde(default)]
    id: i64,
    #[serde(skip_serializing_if = "Option::is_none")]
    lat: Option<f64>,
    #[serde(skip_serializing_if = "Option::is_none")]
    lon: Option<f64>,
    #[serde(default, skip_serializing_if = "<[i64]>::is_empty")]
    nodes: Cow<'a, [i64]>,
    #[serde(default, skip_serializing_if = "Vec::is_empty")]
    members: Vec<JsonMember<'a>>,
    #[serde(default, skip_serializing_if = "no_tags")]
    tags: Cow<'a, Tags>,
}

fn no_tags(tags: &Tags) -> bool {
    tags.0.is_empty()
}

impl<'a> Element<'a> {
    fn new(kind: &'a str, id: i64) -> Element<'a> {
        Element {
            kind: Cow::Borrowed(kind),
            id,
            lat: None,
            lon: None,
            nodes: Cow::Borrowed(&[]),
            members: Vec::new(),
            tags: Cow::Owned(Tags::default()),
        }
    }
}

#[derive(Serialize, Deserialize)]
struct JsonMember<'a> {
    #[serde(rename = "type")]
    kind: Cow<'a, str>,
    #[serde(rename = "ref")]
    id: i64,
    #[serde(default)]
    role: Cow<'a, str>,
}

/// The elements, sorted by kind as they're read, so the JSON's own shape is never held whole.
struct Elements(OsmData);

impl<'de> Deserialize<'de> for Elements {
    fn deserialize<D: Deserializer<'de>>(deserializer: D) -> Result<Self, D::Error> {
        struct Reader;
        impl<'de> Visitor<'de> for Reader {
            type Value = Elements;

            fn expecting(&self, f: &mut fmt::Formatter) -> fmt::Result {
                f.write_str("a list of elements")
            }

            fn visit_seq<A: SeqAccess<'de>>(self, mut seq: A) -> Result<Elements, A::Error> {
                let mut data = OsmData::default();
                let mut count = 0;
                while let Some(e) = seq.next_element::<Element>()? {
                    count += 1;
                    if count > MAX_ELEMENTS {
                        return Err(serde::de::Error::custom("too many elements"));
                    }
                    add(&mut data, e);
                }
                Ok(Elements(data))
            }
        }
        deserializer.deserialize_seq(Reader)
    }
}

/// Elements of other kinds (`count`, `area`) and nodes without a valid place are left out.
fn add(data: &mut OsmData, e: Element) {
    let tags = e.tags.into_owned();
    match &*e.kind {
        "node" => {
            let (Some(lat), Some(lon)) = (e.lat, e.lon) else {
                return;
            };
            if !(-90.0..=90.0).contains(&lat) || !(-180.0..=180.0).contains(&lon) {
                return;
            }
            data.nodes.push(Node {
                id: e.id,
                at: ((lat * 1e7).round() as i32, (lon * 1e7).round() as i32),
                tags,
            });
        }
        "way" => data.ways.push(Way {
            id: e.id,
            nodes: e.nodes.into_owned(),
            tags,
        }),
        "relation" => data.relations.push(Relation {
            id: e.id,
            members: e
                .members
                .into_iter()
                .filter_map(|m| {
                    let id = match &*m.kind {
                        "node" => ElementId::Node(m.id),
                        "way" => ElementId::Way(m.id),
                        "relation" => ElementId::Relation(m.id),
                        _ => return None,
                    };
                    Some(Member {
                        id,
                        role: m.role.into(),
                    })
                })
                .collect(),
            tags,
        }),
        _ => {}
    }
}

impl Serialize for Tags {
    fn serialize<S: Serializer>(&self, serializer: S) -> Result<S::Ok, S::Error> {
        let mut map = serializer.serialize_map(Some(self.0.len()))?;
        for (key, value) in &self.0 {
            map.serialize_entry(key, value)?;
        }
        map.end()
    }
}

impl<'de> Deserialize<'de> for Tags {
    fn deserialize<D: Deserializer<'de>>(deserializer: D) -> Result<Self, D::Error> {
        struct Reader;
        impl<'de> Visitor<'de> for Reader {
            type Value = Tags;

            fn expecting(&self, f: &mut fmt::Formatter) -> fmt::Result {
                f.write_str("tags")
            }

            fn visit_map<A: MapAccess<'de>>(self, mut map: A) -> Result<Tags, A::Error> {
                let mut tags = Tags::default();
                while let Some(key) = map.next_key::<Cow<str>>()? {
                    if KEYS.binary_search(&&*key).is_ok() {
                        tags.add(&key, &map.next_value::<Cow<str>>()?);
                    } else {
                        map.next_value::<IgnoredAny>()?;
                    }
                }
                tags.0.sort_unstable();
                Ok(tags)
            }
        }
        deserializer.deserialize_map(Reader)
    }
}
