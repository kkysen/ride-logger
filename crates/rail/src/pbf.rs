//! Reads the rail in `.osm.pbf` extracts, for prebuilding files on a computer.

use std::collections::HashSet;
use std::path::Path;

use anyhow::{Context, Result};
use osmpbf::{Element, ElementReader, RelMemberType};

use crate::osm::{ElementId, Member, Node, OsmData, ROUTES, Relation, STATIONS, TRACK, Tags, Way};

/// The rail in one extract, everywhere in it: at least what [`crate::select`] takes for any square.
///
/// Reads the file three times, since it lists nodes, then ways, then relations, and each is chosen by the next.
pub fn read_pbf(path: &Path) -> Result<OsmData> {
    let mut data = OsmData::default();
    let mut ways: HashSet<i64> = HashSet::new();
    let mut nodes: HashSet<i64> = HashSet::new();
    each(path, |element| {
        let Element::Relation(r) = element else {
            return Ok(());
        };
        let tags = Tags::new(r.tags());
        let route = tags.is("type", &["route"]) && tags.is("route", ROUTES);
        let outline = tags.platform_outline() || tags.is("railway", STATIONS);
        if !(route
            || outline
            || tags.is("type", &["route_master"])
            || tags.is("public_transport", &["stop_area"]))
        {
            return Ok(());
        }
        let mut members = Vec::new();
        for m in r.members() {
            let id = match m.member_type {
                RelMemberType::Node => ElementId::Node(m.member_id),
                RelMemberType::Way => ElementId::Way(m.member_id),
                RelMemberType::Relation => ElementId::Relation(m.member_id),
            };
            if route || outline {
                match id {
                    ElementId::Node(id) => nodes.insert(id),
                    ElementId::Way(id) => ways.insert(id),
                    ElementId::Relation(_) => false,
                };
            }
            members.push(Member {
                id,
                role: m.role()?.into(),
            });
        }
        data.relations.push(Relation {
            id: r.id(),
            members,
            tags,
        });
        Ok(())
    })?;
    each(path, |element| {
        let Element::Way(w) = element else {
            return Ok(());
        };
        let rail = |(key, value)| {
            key == "railway" && (TRACK.contains(&value) || STATIONS.contains(&value))
        };
        if ways.contains(&w.id()) || w.tags().any(rail) {
            nodes.extend(w.refs());
            data.ways.push(Way {
                id: w.id(),
                nodes: w.refs().collect(),
                tags: Tags::new(w.tags()),
            });
        }
        Ok(())
    })?;
    each(path, |element| {
        let station = |(key, value)| key == "railway" && STATIONS.contains(&value);
        let node = match element {
            Element::DenseNode(n) if nodes.contains(&n.id()) || n.tags().any(station) => Node {
                id: n.id(),
                at: (n.decimicro_lat(), n.decimicro_lon()),
                tags: Tags::new(n.tags()),
            },
            Element::Node(n) if nodes.contains(&n.id()) || n.tags().any(station) => Node {
                id: n.id(),
                at: (n.decimicro_lat(), n.decimicro_lon()),
                tags: Tags::new(n.tags()),
            },
            _ => return Ok(()),
        };
        data.nodes.push(node);
        Ok(())
    })?;
    data.normalize();
    Ok(data)
}

fn each(path: &Path, mut f: impl FnMut(Element) -> Result<()>) -> Result<()> {
    let mut result = Ok(());
    ElementReader::from_path(path)
        .and_then(|r| {
            r.for_each(|element| {
                if result.is_ok() {
                    result = f(element);
                }
            })
        })
        .with_context(|| path.display().to_string())?;
    result
}
