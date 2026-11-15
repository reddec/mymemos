package net.reddec.mymemos

import androidx.compose.ui.geometry.Offset
import net.reddec.mymemos.data.GeoPoint
import net.reddec.mymemos.data.geoLabel
import net.reddec.mymemos.data.geoUri
import net.reddec.mymemos.data.latOf
import net.reddec.mymemos.data.lonOf
import net.reddec.mymemos.data.rescale
import net.reddec.mymemos.data.worldX
import net.reddec.mymemos.data.worldY
import org.junit.Assert.assertEquals
import org.junit.Test

class GeoTest {

    /** A place picked on the map must survive the trip to coordinates and back. */
    @Test
    fun projectionRoundTrips() {
        for (spot in listOf(GeoPoint(52.5200, 13.4050, ""), GeoPoint(-33.8688, 151.2093, ""), GeoPoint(0.0, 0.0, ""))) {
            val x = worldX(spot.longitude, 15)
            val y = worldY(spot.latitude, 15)
            assertEquals(spot.longitude, lonOf(x, 15), 0.00001)
            assertEquals(spot.latitude, latOf(y, 15), 0.00001)
        }
    }

    @Test
    fun theCentreOfTheWorldIsZero() {
        assertEquals(0.0, lonOf(worldX(0.0, 0) , 0), 0.0001)
        assertEquals(0.0, latOf(worldY(0.0, 0), 0), 0.0001)
    }

    @Test
    fun zoomingKeepsTheCentre() {
        val centre = Offset(worldX(13.405, 15), worldY(52.52, 15))
        val deeper = rescale(centre, 15, 17)
        assertEquals(52.52, latOf(deeper.y, 17), 0.0001)
        assertEquals(13.405, lonOf(deeper.x, 17), 0.0001)
    }

    @Test
    fun labelsAndLinksUseCoordinates() {
        val spot = GeoPoint(52.52, 13.405, geoLabel(52.52, 13.405))
        assertEquals("52.52000, 13.40500", spot.place)
        assertEquals("geo:52.520000,13.405000?q=52.520000,13.405000(52.52000, 13.40500)", geoUri(spot))
    }
}
