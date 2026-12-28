package dev.khyber.ride

import com.google.gson.JsonArray
import com.google.gson.JsonObject
import com.google.gson.JsonParser

/**
 * Railways kept in files, drawn with no network too: a region's physical tracks (`scripts/build-railways.py`),
 * and its colored corridors and stations, if it has them.
 */
internal data class RailRegion(val id: String, val tracks: String, val corridors: String?)

/** What comes with the app. */
internal val BUNDLED_RAILWAYS = listOf(RailRegion("bundled", "asset://railways.geojson", "asset://subway.geojson"))

private class MapColors(
    val land: String, val water: String, val park: String, val wood: String, val sand: String, val built: String,
    val civic: String, val building: String, val buildingEdge: String, val road: String, val roadEdge: String,
    val motorway: String, val boundary: String, val rail: String, val tunnel: String, val station: String, val stationFill: String,
    val halo: String, val place: String, val street: String, val waterName: String, val gap: String, val gps: String,
    /** Around the ride, so it stands out from the map and from the railways it follows. */
    val outline: String,
)

private val LIGHT = MapColors(
    land = "#f4f2eb", water = "#a8d9e9", park = "#c5e3b9", wood = "#98cda6", sand = "#f9ebc9", built = "#edeae4",
    civic = "#f3eadd", building = "#e7e4dc", buildingEdge = "#d0cec8", road = "#fffefb", roadEdge = "#dedbd2",
    motorway = "#f8e6bf", boundary = "#a9a8a2", rail = "#555c88", tunnel = "#6950b6", station = "#2b3440", stationFill = "#ffffff",
    halo = "#fffefb", place = "#3d514d", street = "#50595b", waterName = "#3e8198", gap = "#758397", gps = "#36465c",
    outline = "#142f52",
)

private val DARK = MapColors(
    land = "#17212e", water = "#0d3346", park = "#1d3a31", wood = "#1b4236", sand = "#35332b", built = "#1b2634",
    civic = "#252c3a", building = "#243040", buildingEdge = "#314053", road = "#3a4a5e", roadEdge = "#111a25",
    motorway = "#665a3f", boundary = "#5c6b7e", rail = "#b0bde9", tunnel = "#c7adff", station = "#e4ebf3", stationFill = "#17212e",
    halo = "#17212e", place = "#dbe5ee", street = "#b7c3d0", waterName = "#86bfd6", gap = "#93a1b5", gps = "#b8c6d8",
    outline = "#ffffff",
)

/** The map's background, for before its style has loaded. */
internal fun mapBackground(dark: Boolean): String = (if (dark) DARK else LIGHT).land

private fun json(text: String): JsonObject = JsonParser.parseString(text).asJsonObject

private fun JsonObject.paint(vararg colors: Pair<String, String>) = apply {
    val paint = getAsJsonObject("paint") ?: JsonObject().also { add("paint", it) }
    for ((name, color) in colors) paint.addProperty(name, color)
}

/** One of Liberty's layers in our colors, or null for one that a map of a ride is clearer without. */
private fun JsonObject.recolored(c: MapColors): JsonObject? {
    val id = get("id").asString
    val from = get("source-layer")?.asString
    // Shops and road signs crowd the ride. The railways have their own layers, drawn wherever they are.
    if (from == "poi" || from == "mountain_peak" || "shield" in id || "one_way" in id || "_rail" in id) return null
    return when (get("type").asString) {
        "background" -> paint("background-color" to c.land)
        "fill" -> {
            // Patterns come from the network, and have one color, for a light map.
            if (getAsJsonObject("paint")?.has("fill-pattern") == true) return null
            val color = when (id) {
                "water" -> c.water
                "building" -> c.building
                "landcover_wood" -> c.wood
                "landcover_sand" -> c.sand
                "landcover_ice" -> c.halo
                "landuse_residential" -> c.built
                "landuse_hospital", "landuse_school", "aeroway_fill" -> c.civic
                else -> c.park
            }
            paint("fill-color" to color)
            getAsJsonObject("paint").remove("fill-outline-color")
            if (id == "building") paint("fill-outline-color" to c.buildingEdge)
            this
        }
        "line" -> paint(
            "line-color" to when {
                from == "waterway" -> c.water
                from == "park" -> c.wood
                from == "boundary" -> c.boundary
                id.endsWith("_casing") -> c.roadEdge
                "motorway" in id -> c.motorway
                else -> c.road
            },
        )
        "symbol" -> {
            // Only the names, so nothing waits for icons.
            getAsJsonObject("layout")?.let { layout ->
                layout.keySet().filter { it.startsWith("icon-") }.forEach { layout.remove(it) }
            }
            when (from) {
                "water_name", "waterway" -> paint("text-color" to c.waterName, "text-halo-color" to c.water)
                "transportation_name" -> paint("text-color" to c.street, "text-halo-color" to c.halo)
                else -> paint("text-color" to c.place, "text-halo-color" to c.halo)
            }
        }
        // Buildings in 3D, and the shaded relief, which has no dark version.
        else -> null
    }
}

/**
 * The railways of [source], prominent everywhere, in tunnels too.
 * Main lines show as far out as the source has them.
 * Subways' and trams' own tracks fade in from zoom 14, where the colored corridors fade back.
 * [kind] is the property that says which is which.
 */
private fun trackLayers(id: String, source: String, kind: String, service: String, c: MapColors): List<JsonObject> {
    val main = """["==",["get","$kind"],"rail"]"""
    val transit = if (kind == "class") """["==",["get","$kind"],"transit"]""" else """["!",$main]"""
    val tunnel = if (kind == "class") """["==",["get","brunnel"],"tunnel"]""" else """["==",["get","tunnel"],true]"""
    val color = """["case",$tunnel,"${c.tunnel}","${c.rail}"]"""
    fun layer(name: String, filter: String, rest: String, width: String, opacity: String) = json(
        """{"id":"$id-$name","type":"line",$source,$rest"filter":["all",$filter],
        "layout":{"line-join":"round","line-cap":"round"},
        "paint":{"line-color":$color,"line-width":["interpolate",["linear"],["zoom"],$width],"line-opacity":$opacity}}""",
    )
    return listOf(
        layer(
            "service", """["any",$main,$transit],$service""", """"minzoom":14,""", "14,0.5,17,1.2,20,2",
            """["interpolate",["linear"],["zoom"],14,0,15,0.6]""",
        ),
        layer("rail", """$main,["!",$service]""", "", "7,0.8,12,1.6,14,2,17,2.8,20,4", "1"),
        layer(
            "transit", """$transit,["!",$service]""", """"minzoom":12,""", "12,0.7,14,1.1,17,1.9,20,3.5",
            """["interpolate",["linear"],["zoom"],12,0.24,14,0.56,15.5,0.9]""",
        ),
    )
}

/** Colors that share a corridor run side by side, each `slot` one line's width from the next. */
private val CORRIDOR_WIDTHS = listOf(9.0 to 1.3, 12.0 to 2.4, 14.0 to 3.0, 17.0 to 4.0, 20.0 to 6.0)

private fun corridorLayers(id: String, source: String, c: MapColors) = listOf(
    json(
        """{"id":"$id-corridor","type":"line","source":"$source","filter":["has","color"],
        "layout":{"line-join":"round","line-cap":"round"},
        "paint":{"line-color":["get","color"],
        "line-width":["interpolate",["linear"],["zoom"],${CORRIDOR_WIDTHS.joinToString(",") { (z, w) -> "$z,$w" }}],
        "line-offset":["interpolate",["linear"],["zoom"],${
            CORRIDOR_WIDTHS.joinToString(",") { (z, w) -> """$z,["*",["get","slot"],$w]""" }
        }],
        "line-opacity":["interpolate",["linear"],["zoom"],13,0.95,15,0.60,17,0.33]}}""",
    ),
    json(
        """{"id":"$id-station","type":"circle","source":"$source","minzoom":10.5,"filter":["has","routes"],
        "paint":{"circle-color":"${c.stationFill}","circle-stroke-color":"${c.station}",
        "circle-stroke-width":["interpolate",["linear"],["zoom"],10.5,0.6,14,1.8],
        "circle-radius":["interpolate",["linear"],["zoom"],10.5,0.8,12,1.6,14,3,17,5]}}""",
    ),
)

private const val NAME_LAYOUT = """"text-font":["Noto Sans Bold"],"text-max-width":10,"text-anchor":"bottom",
    "text-size":["interpolate",["linear"],["zoom"],13,10,16,12],"text-offset":[0,-0.78],"text-padding":6"""

private const val RAIL_STATION = """["all",["==",["get","class"],"railway"],["==",["get","subclass"],"station"]]"""
private const val TILES = "openmaptiles"

/** The map's sources for the recorded path's chunks (see [RouteChunks]), [underground] or not. */
internal fun routeSource(underground: Boolean, chunk: Int): String = (if (underground) "underground-" else "route-") + chunk

internal const val GPS_SOURCE = "gps-fixes"
internal const val PINS_SOURCE = "pins"

/** The arrow along the ride (see [directionArrow]). */
internal const val DIRECTION_ICON = "direction"

/** The recorded ride, outlined, over everything else. */
private fun routeLayers(c: MapColors): List<JsonObject> {
    fun sources(underground: Boolean) = List(ROUTE_CHUNKS) { routeSource(underground, it) }
    fun lines(sources: List<String>, kind: String, cap: String, paint: String) = sources.map {
        json(
            """{"id":"$it-$kind","type":"line","source":"$it","filter":["==",["get","kind"],"$kind"],
            "layout":{"line-join":"round","line-cap":"$cap"},"paint":{$paint}}""",
        )
    }
    val casing = """"line-color":"${c.outline}","line-width":7.5"""
    val speed = """"line-color":["get","color"],"line-width":4.5"""
    return lines(sources(true) + sources(false), "gap", "butt", """"line-color":"${c.gap}","line-width":2,"line-dasharray":[2.5,2.5]""") +
        lines(sources(true), "casing", "round", casing) + lines(sources(true), "speed", "round", speed) +
        lines(sources(false), "casing", "round", casing) + lines(sources(false), "speed", "round", speed) +
        // Which way the ride went: its points are in time order.
        (sources(true) + sources(false)).map {
            json(
                """{"id":"direction-$it","type":"symbol","source":"$it","filter":["==",["get","kind"],"casing"],
                "layout":{"symbol-placement":"line","symbol-spacing":["interpolate",["linear"],["zoom"],10,60,15,110],
                "icon-image":"$DIRECTION_ICON","icon-size":1.25,"icon-rotation-alignment":"map","icon-keep-upright":false,
                "icon-allow-overlap":true,"icon-ignore-placement":true}}""",
            )
        } +
        json(
            """{"id":"$GPS_SOURCE","type":"line","source":"$GPS_SOURCE","layout":{"line-join":"round","line-cap":"round"},
            "paint":{"line-color":"${c.gps}","line-width":1.5}}""",
        ) +
        json(
            """{"id":"$PINS_SOURCE","type":"circle","source":"$PINS_SOURCE",
            "paint":{"circle-radius":["get","radius"],"circle-color":["get","color"],"circle-opacity":["get","opacity"]}}""",
        )
}

/**
 * The whole map as one MapLibre style: [liberty], OpenFreeMap's street map, in quieter colors, then [railways],
 * then empty sources for the ride. The style comes with the app, so with no network, all but the streets still shows.
 */
internal fun mapStyle(liberty: String, dark: Boolean, railways: List<RailRegion> = BUNDLED_RAILWAYS): String {
    val c = if (dark) DARK else LIGHT
    val style = json(liberty)
    val sources = JsonObject()
    sources.add(TILES, style.getAsJsonObject("sources").getAsJsonObject(TILES))
    fun geoJson(id: String, data: String) = sources.add(id, json("""{"type":"geojson","data":$data}"""))

    val (names, streets) = style.getAsJsonArray("layers").mapNotNull { it.asJsonObject.recolored(c) }
        .partition { it.get("type").asString == "symbol" }
    val lines = ArrayList<JsonObject>()
    val stations = ArrayList<JsonObject>()
    for (region in railways) {
        geoJson("${region.id}-tracks", "\"${region.tracks}\"")
        if (region.corridors != null) {
            geoJson("${region.id}-corridors", "\"${region.corridors}\"")
            lines += corridorLayers(region.id, "${region.id}-corridors", c)
            // Each station's label comes from Android, including the route badges.
            // As with the linework, the map can draw it without a connection.
            stations += json(
                """{"id":"${region.id}-name","type":"symbol","source":"${region.id}-corridors","minzoom":11.5,
                "filter":["has","routes"],"layout":{
                "icon-image":["concat","station:",["get","name"],"\u001f",["get","routes"],"\u001f",["coalesce",["get","colors"],""]],
                "icon-anchor":"bottom","icon-offset":[0,-9],"icon-padding":5,
                "icon-size":["interpolate",["linear"],["zoom"],11.5,0.82,14,1,18,1.15]}}""",
            )
        }
    }
    // Over the corridors, which are drawn along one path for all of a corridor's tracks.
    lines += trackLayers("tiles", """"source":"$TILES","source-layer":"transportation"""", "class", """["has","service"]""", c)
    for (region in railways) {
        lines += trackLayers(region.id, """"source":"${region.id}-tracks"""", "kind", """["==",["get","service"],true]""", c)
    }
    lines.sortBy { it.get("type").asString == "circle" }
    lines += json(
        """{"id":"rail-station","type":"circle","source":"$TILES","source-layer":"poi","minzoom":12,"filter":$RAIL_STATION,
        "paint":{"circle-color":"${c.stationFill}","circle-stroke-color":"${c.rail}","circle-stroke-width":2,
        "circle-radius":["interpolate",["linear"],["zoom"],12,1,14,3,17,5]}}""",
    )
    stations.add(
        0,
        json(
            """{"id":"rail-station-name","type":"symbol","source":"$TILES","source-layer":"poi","minzoom":13,"filter":$RAIL_STATION,
            "layout":{$NAME_LAYOUT,"text-field":["coalesce",["get","name_en"],["get","name"]]},
            "paint":{"text-color":"${c.rail}","text-halo-width":1.8,"text-halo-color":"${c.halo}"}}""",
        ),
    )
    for (underground in listOf(true, false)) for (chunk in 0..<ROUTE_CHUNKS) geoJson(routeSource(underground, chunk), EMPTY_GEOJSON)
    geoJson(GPS_SOURCE, EMPTY_GEOJSON)
    geoJson(PINS_SOURCE, EMPTY_GEOJSON)

    style.add("sources", sources)
    style.add("layers", JsonArray().apply { (streets + lines + names + stations + routeLayers(c)).forEach { add(it) } })
    style.remove("sprite")
    return style.toString()
}
