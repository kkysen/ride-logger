//! Builds the files of many squares from extracts, and looks into them.

use std::fs::File;
use std::io::BufWriter;
use std::path::PathBuf;
use std::time::Instant;

use anyhow::{Context, Result};
use clap::{Parser, Subcommand};
use ride_rail::{Bounds, OsmData, Region, Square, build, join, read_overpass, select};

#[derive(Parser)]
struct Args {
    #[command(subcommand)]
    command: Command,
}

#[derive(Subcommand)]
enum Command {
    /// Build every square touching the bounds, from one or more `.osm.pbf` extracts.
    Build {
        /// South, west, north, and east, in degrees.
        #[arg(long, num_args = 4, allow_negative_numbers = true, required = true)]
        bounds: Vec<f64>,
        #[arg(long)]
        out: PathBuf,
        /// Also write each square's elements as Overpass JSON.
        #[arg(long)]
        json: bool,
        #[arg(required = true)]
        extracts: Vec<PathBuf>,
    },
    /// Build one square's file from Overpass JSON.
    #[command(allow_negative_numbers = true)]
    FromJson {
        lat: f64,
        lon: f64,
        json: PathBuf,
        out: PathBuf,
    },
    /// Print the Overpass query for the square at a location.
    #[command(allow_negative_numbers = true)]
    Query { lat: f64, lon: f64 },
    /// Print stations and lines, of several squares joined.
    Show {
        /// Only lines whose ID contains this, with the distance between stops.
        #[arg(long)]
        line: Option<String>,
        #[arg(required = true)]
        files: Vec<PathBuf>,
    },
}

fn main() -> Result<()> {
    match Args::parse().command {
        Command::Build {
            bounds,
            out,
            json,
            extracts,
        } => build_all(&bounds, &out, json, &extracts),
        Command::FromJson {
            lat,
            lon,
            json,
            out,
        } => {
            let square = ride_rail::square_of(lat, lon).context("not a location")?;
            let start = Instant::now();
            let data = read_overpass(File::open(json)?)?;
            println!("read in {:.2} s", start.elapsed().as_secs_f64());
            let start = Instant::now();
            let (region, report) = build(&data, square);
            println!("built in {:.2} s", start.elapsed().as_secs_f64());
            let start = Instant::now();
            std::fs::write(out, region.encode()?)?;
            println!(
                "written in {:.2} s\n{report:?}",
                start.elapsed().as_secs_f64()
            );
            Ok(())
        }
        Command::Query { lat, lon } => {
            let square = ride_rail::square_of(lat, lon).context("not a location")?;
            print!("{}", ride_rail::overpass_query(square));
            Ok(())
        }
        Command::Show { line, files } => show(line.as_deref(), &files),
    }
}

fn build_all(
    bounds: &[f64],
    out: &std::path::Path,
    json: bool,
    extracts: &[PathBuf],
) -> Result<()> {
    let mut data = OsmData::default();
    for path in extracts {
        let start = Instant::now();
        let more = ride_rail::pbf::read_pbf(path)?;
        println!(
            "{}: {} nodes, {} ways, {} relations in {:.1} s",
            path.display(),
            more.nodes.len(),
            more.ways.len(),
            more.relations.len(),
            start.elapsed().as_secs_f64()
        );
        data.nodes.extend(more.nodes);
        data.ways.extend(more.ways);
        data.relations.extend(more.relations);
    }
    data.normalize();
    std::fs::create_dir_all(out)?;
    let bounds = Bounds {
        south: bounds[0],
        west: bounds[1],
        north: bounds[2],
        east: bounds[3],
    };
    for square in Square::covering(bounds) {
        let start = Instant::now();
        let (region, report) = build(&data, square);
        if region.stations.is_empty() && region.tracks.is_empty() {
            continue;
        }
        let file = region.encode()?;
        println!(
            "{}: raw {}, file {}, {} stations, {} lines, {} shapes ({} points), {} tracks ({} points), {:.2} s\n  {report:?}",
            square.file_name(),
            region.body()?.len(),
            file.len(),
            region.stations.len(),
            region.lines.len(),
            region.shapes.len(),
            region.shapes.iter().map(|s| s.points.len()).sum::<usize>(),
            region.tracks.len(),
            region.tracks.iter().map(|t| t.points.len()).sum::<usize>(),
            start.elapsed().as_secs_f64(),
        );
        std::fs::write(out.join(square.file_name()), file)?;
        if json {
            let name = square.file_name().replace(".bin", ".json");
            let file = BufWriter::new(File::create(out.join(name))?);
            ride_rail::write_overpass(&select(&data, square), file)?;
        }
    }
    Ok(())
}

fn show(line: Option<&str>, files: &[PathBuf]) -> Result<()> {
    let regions = files
        .iter()
        .map(|path| {
            Region::decode(&std::fs::read(path)?).with_context(|| path.display().to_string())
        })
        .collect::<Result<Vec<_>>>()?;
    let region = join(&regions);
    if line.is_none() {
        for s in &region.stations {
            let lines: Vec<&str> = s.lines.iter().map(|&l| &*region.lines[l].id).collect();
            println!(
                "station\t{}\t{:.6}\t{:.6}\t{}",
                s.name,
                s.at.0,
                s.at.1,
                lines.join(" ")
            );
        }
    }
    for (i, l) in region.lines.iter().enumerate() {
        if line.is_some_and(|wanted| !l.id.contains(wanted)) {
            continue;
        }
        println!(
            "line\t{}\t{}\t{:?}\t{:?}\t{}",
            l.id,
            l.name,
            l.kind,
            l.color,
            l.operator.as_deref().unwrap_or("")
        );
        for s in region.shapes.iter().filter(|s| s.line == i) {
            println!(
                "  shape: {} points, {:.0} m, {} stops, gaps {:?}, relations {:?}",
                s.points.len(),
                s.along.last().unwrap_or(&0.0),
                s.stops.len(),
                s.gaps,
                s.relations
            );
            if line.is_some() {
                let mut last = None;
                let mut last_at = None;
                for stop in &s.stops {
                    let along = s.along[stop.point];
                    let from = last.replace(along).unwrap_or(along);
                    let station = &region.stations[stop.station];
                    let straight = last_at
                        .replace(s.points[stop.point])
                        .map_or(0.0, |p| ride_rail::meters(p, s.points[stop.point]));
                    // A detour is likelier a fault in the data than where the train goes.
                    let detour = if along - from > straight * 1.6 + 500.0 {
                        format!("\t(detour: {straight:.0} m straight)")
                    } else {
                        String::new()
                    };
                    println!("    +{:.0} m\t{}{detour}", along - from, station.name);
                }
            }
        }
    }
    Ok(())
}
