package com.example.photoexifwatermark

import android.graphics.Bitmap
import android.graphics.Color
import java.util.UUID
import kotlin.math.*

enum class WatermarkPosition(val label: String) {
    BOTTOM_LEFT("左下角"),
    BOTTOM_RIGHT("右下角"),
    TOP_LEFT("左上角"),
    TOP_RIGHT("右上角"),
    BOTTOM_CENTER("底部置中")
}

enum class WatermarkStyle(val label: String) {
    CARD("毛玻璃卡片"),
    GRADIENT("邊緣漸層"),
    SHADOW("純文字陰影")
}

enum class CoordFormat(val label: String) {
    DECIMAL("WGS84 十進位"),
    DMS("WGS84 度分秒"),
    TWD97_AUTO("TWD97 自動 (台/澎)"),
    TWD97_121("TWD97 台灣 (121°)"),
    TWD97_119("TWD97 澎湖 (119°)"),
    BOTH_AUTO("WGS84 + TWD97")
}

data class VisibilityConfig(
    val showLocation: Boolean = true,
    val showCoord: Boolean = true,
    val showDateTime: Boolean = true,
    val showCamera: Boolean = true,
    val showNote: Boolean = true
)

data class WatermarkConfig(
    val position: WatermarkPosition = WatermarkPosition.BOTTOM_LEFT,
    val style: WatermarkStyle = WatermarkStyle.CARD,
    val coordFormat: CoordFormat = CoordFormat.BOTH_AUTO,
    val fontSizeScale: Float = 1.0f,
    val textColor: Int = Color.WHITE,
    val visible: VisibilityConfig = VisibilityConfig()
)

data class PhotoItem(
    val id: String = UUID.randomUUID().toString(),
    val fileName: String,
    val originalBitmap: Bitmap,
    val dateTime: String = "",
    val locationName: String = "",
    val latitude: Double? = null,
    val longitude: Double? = null,
    val cameraInfo: String = "",
    val note: String = "",
    val exifSummary: String = "",
    val diagText: String = "",
    val config: WatermarkConfig = WatermarkConfig()
) {
    val hasGPS: Boolean get() = latitude != null && longitude != null

    fun formattedCoordLines(): List<String> {
        val lat = latitude ?: return emptyList()
        val lon = longitude ?: return emptyList()
        val dec = String.format("%.6f, %.6f", lat, lon)
        return when (config.coordFormat) {
            CoordFormat.DECIMAL -> listOf(dec)
            CoordFormat.DMS -> listOf("${toDMS(lat, "N", "S")}  ${toDMS(lon, "E", "W")}")
            CoordFormat.TWD97_AUTO -> listOf(CoordConverter.formatTwd97(lat, lon))
            CoordFormat.TWD97_121 -> listOf(CoordConverter.formatTwd97(lat, lon, 121))
            CoordFormat.TWD97_119 -> listOf(CoordConverter.formatTwd97(lat, lon, 119))
            CoordFormat.BOTH_AUTO -> listOf(dec, CoordConverter.formatTwd97(lat, lon))
        }
    }

    private fun toDMS(value: Double, pos: String, neg: String): String {
        val dir = if (value >= 0) pos else neg
        val absVal = abs(value)
        val deg = absVal.toInt()
        val minFloat = (absVal - deg) * 60.0
        val min = minFloat.toInt()
        val sec = (minFloat - min) * 60.0
        return String.format("%d°%02d'%04.1f\"%s", deg, min, sec, dir)
    }
}

object CoordConverter {
    fun wgs84ToTwd97(lat: Double, lon: Double, centralMeridianDeg: Int): Pair<Int, Int> {
        val a = 6378137.0
        val b = 6356752.314140356
        val lon0 = Math.toRadians(centralMeridianDeg.toDouble())
        val k0 = 0.9999
        val dx = 250000.0

        val e = sqrt(1.0 - (b * b) / (a * a))
        val e2 = (e * e) / (1.0 - e * e)

        val phi = Math.toRadians(lat)
        val lam = Math.toRadians(lon)

        val n = (a - b) / (a + b)
        val nu = a / sqrt(1.0 - e * e * sin(phi).pow(2))
        val p = lam - lon0

        val aCoeff = a * (1 - n + (5.0 / 4.0) * (n.pow(2) - n.pow(3)) + (81.0 / 64.0) * (n.pow(4) - n.pow(5)))
        val bCoeff = (3.0 * a * n / 2.0) * (1 - n + (7.0 / 8.0) * (n.pow(2) - n.pow(3)) + (55.0 / 64.0) * (n.pow(4) - n.pow(5)))
        val cCoeff = (15.0 * a * n.pow(2) / 16.0) * (1 - n + (3.0 / 4.0) * (n.pow(2) - n.pow(3)))
        val dCoeff = (35.0 * a * n.pow(3) / 48.0) * (1 - n + (11.0 / 16.0) * (n.pow(2) - n.pow(3)))
        val eCoeff = (315.0 * a * n.pow(4) / 512.0) * (1 - n)

        val s = aCoeff * phi - bCoeff * sin(2 * phi) + cCoeff * sin(4 * phi) - dCoeff * sin(6 * phi) + eCoeff * sin(8 * phi)

        val k1 = s * k0
        val k2 = k0 * nu * sin(2 * phi) / 4.0
        val k3 = (k0 * nu * sin(phi) * cos(phi).pow(3) / 24.0) *
            (5.0 - tan(phi).pow(2) + 9.0 * e2 * cos(phi).pow(2) + 4.0 * e2 * e2 * cos(phi).pow(4))
        val y = k1 + k2 * p.pow(2) + k3 * p.pow(4)

        val k4 = k0 * nu * cos(phi)
        val k5 = (k0 * nu * cos(phi).pow(3) / 6.0) *
            (1.0 - tan(phi).pow(2) + e2 * cos(phi).pow(2))
        val x = dx + k4 * p + k5 * p.pow(3)

        return Pair(x.roundToInt(), y.roundToInt())
    }

    fun formatTwd97(lat: Double, lon: Double, zoneOverride: Int? = null): String {
        val zone = zoneOverride ?: if (lon < 120.0) 119 else 121
        val (e, n) = wgs84ToTwd97(lat, lon, zone)
        val tag = if (zone == 119) "澎湖119°" else "台灣121°"
        return "TWD97($tag) E $e, N $n"
    }
}
