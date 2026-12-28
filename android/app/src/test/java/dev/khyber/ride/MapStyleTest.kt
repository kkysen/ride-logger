package dev.khyber.ride

import com.google.gson.JsonObject
import com.google.gson.JsonParser
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MapStyleTest {
    private val liberty = File("src/main/assets/liberty.json").readText()

    private fun style(dark: Boolean, railways: List<RailRegion> = BUNDLED_RAILWAYS): JsonObject {
        val text = mapStyle(liberty, dark, railways)
        // For checking with MapLibre's own validator and renderer.
        if (railways === BUNDLED_RAILWAYS) File("build/map-${if (dark) "dark" else "light"}.json").writeText(text)
        return JsonParser.parseString(text).asJsonObject
    }

    private fun JsonObject.layers() = getAsJsonArray("layers").map { it.asJsonObject }
    private fun JsonObject.id() = get("id").asString

    @Test
    fun everyLayerHasItsSourceAndItsOwnName() {
        for (dark in listOf(false, true)) {
            val style = style(dark)
            val sources = style.getAsJsonObject("sources").keySet()
            val layers = style.layers()
            assertEquals(layers.size, layers.map { it.id() }.toSet().size)
            for (layer in layers) layer.get("source")?.let { assertTrue(layer.id(), it.asString in sources) }
            assertTrue(sources.containsAll(List(ROUTE_CHUNKS) { routeSource(false, it) } + GPS_SOURCE + PINS_SOURCE))
        }
    }

    @Test
    fun theRideIsOverTheNamesAndTheRailwaysAreUnderThem() {
        val layers = style(false).layers()
        val names = layers.withIndex().filter { it.value.get("type").asString == "symbol" && !it.value.id().startsWith("direction-") }.map { it.index }
        val ride = layers.indexOfFirst { it.get("source")?.asString == routeSource(true, 0) }
        assertTrue(names.max() < ride)
        for (id in listOf("tiles-rail", "tiles-transit", "bundled-rail", "bundled-corridor")) {
            assertTrue(id, layers.indexOfFirst { it.id() == id } in 0..<names.min())
        }
        // Outlines are under all of the path's colors.
        val route = layers.map { it.id() }.filter { it.startsWith("route-") && !it.endsWith("-gap") }
        assertEquals(List(ROUTE_CHUNKS) { "casing" } + List(ROUTE_CHUNKS) { "speed" }, route.map { it.substringAfterLast('-') })
    }

    @Test
    fun tunnelsAreNotLeftOut() {
        val rail = style(false).layers().filter { it.id().startsWith("tiles-") }
        assertEquals(3, rail.size)
        for (layer in rail) assertFalse("brunnel" in layer.get("filter").toString())
    }

    @Test
    fun localStationsAndRoutesNeedNoNetworkFonts() {
        val style = style(false)
        assertFalse(style.has("sprite"))
        val withNames = style.layers().filter { it.getAsJsonObject("layout")?.has("text-field") == true }.map { it.get("source").asString }.toSet()
        val drawn = style.layers().filter { it.get("type").asString != "symbol" }.mapNotNull { it.get("source")?.asString }.toSet()
        assertEquals(setOf("openmaptiles"), withNames intersect drawn)
        val local = style.layers().single { it.id() == "bundled-name" }
        assertTrue(local.getAsJsonObject("layout").get("icon-image").toString().contains("station:"))
        assertEquals("bundled-corridors", local.get("source").asString)
    }

    @Test
    fun darkIsDarkThroughout() {
        val light = style(false).layers()
        val dark = style(true).layers()
        assertEquals(light.map { it.id() }, dark.map { it.id() })
        for ((a, b) in light zip dark) {
            // The ride and the lines' colors are the same in both.
            if (a.id().startsWith("direction-") || a.id() == "bundled-name" || a.id() == "bundled-corridor" || a.id() == PINS_SOURCE || a.id().startsWith("route-") || a.id().startsWith("underground-")) continue
            assertTrue(a.id(), a.get("paint") != b.get("paint"))
        }
    }

    @Test
    fun regionsAreAddedBySource() {
        val style = style(false, listOf(RailRegion("ny", "asset://ny.geojson", null), RailRegion("dc", "asset://dc.geojson", null)))
        assertEquals("asset://dc.geojson", style.getAsJsonObject("sources").getAsJsonObject("dc-tracks").get("data").asString)
        assertTrue(style.layers().map { it.id() }.containsAll(listOf("ny-rail", "dc-rail")))
        assertFalse(style.getAsJsonObject("sources").has("dc-corridors"))
    }

    @Test
    fun theBundledFilesAreThere() {
        for (region in BUNDLED_RAILWAYS) for (uri in listOfNotNull(region.tracks, region.corridors)) {
            assertTrue(uri, File("src/main/assets", uri.removePrefix("asset://")).isFile)
        }
    }
}
