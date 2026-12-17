package com.example.photoexifwatermark

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.location.Geocoder
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import android.provider.OpenableColumns
import androidx.exifinterface.media.ExifInterface
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayInputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

object NativeExifScanner {
    data class NativeMeta(
        var foundTiffBlocks: Int = 0,
        var make: String = "",
        var model: String = "",
        var dateTimeOriginal: String = "",
        var focalLength35: Double? = null,
        var focalLength: Double? = null,
        var fNumber: Double? = null,
        var exposureTime: Double? = null,
        var iso: Int? = null,
        var latitude: Double? = null,
        var longitude: Double? = null
    )

    fun parse(bytes: ByteArray): NativeMeta {
        val tiffOffsets = mutableListOf<Int>()
        var i = 0
        while (i < bytes.size - 10) {
            if (bytes[i] == 0x45.toByte() && bytes[i + 1] == 0x78.toByte() &&
                bytes[i + 2] == 0x69.toByte() && bytes[i + 3] == 0x66.toByte() &&
                bytes[i + 4] == 0x00.toByte() && bytes[i + 5] == 0x00.toByte()
            ) {
                val t = i + 6
                if (isValidTiffHeader(bytes, t)) {
                    tiffOffsets.add(t)
                    i += 10
                    continue
                }
            }
            if (bytes[i] == 0x65.toByte() && bytes[i + 1] == 0x58.toByte() &&
                bytes[i + 2] == 0x49.toByte() && bytes[i + 3] == 0x66.toByte()
            ) {
                val t = i + 4
                if (isValidTiffHeader(bytes, t)) {
                    tiffOffsets.add(t)
                    i += 8
                    continue
                }
            }
            i++
        }

        if (tiffOffsets.isEmpty() && isValidTiffHeader(bytes, 0)) {
            tiffOffsets.add(0)
        }

        val merged = NativeMeta(foundTiffBlocks = tiffOffsets.size)
        for (tiffStart in tiffOffsets) {
            try {
                val parsed = parseSingleTiffBlock(bytes, tiffStart)
                if (merged.make.isEmpty() && parsed.make.isNotEmpty()) merged.make = parsed.make
                if (merged.model.isEmpty() && parsed.model.isNotEmpty()) merged.model = parsed.model
                if (merged.dateTimeOriginal.isEmpty() && parsed.dateTimeOriginal.isNotEmpty()) merged.dateTimeOriginal = parsed.dateTimeOriginal
                if (merged.focalLength35 == null && parsed.focalLength35 != null) merged.focalLength35 = parsed.focalLength35
                if (merged.focalLength == null && parsed.focalLength != null) merged.focalLength = parsed.focalLength
                if (merged.fNumber == null && parsed.fNumber != null) merged.fNumber = parsed.fNumber
                if (merged.exposureTime == null && parsed.exposureTime != null) merged.exposureTime = parsed.exposureTime
                if (merged.iso == null && parsed.iso != null) merged.iso = parsed.iso
                if (merged.latitude == null && parsed.latitude != null) merged.latitude = parsed.latitude
                if (merged.longitude == null && parsed.longitude != null) merged.longitude = parsed.longitude
            } catch (_: Exception) {
            }
        }
        return merged
    }

    private fun isValidTiffHeader(bytes: ByteArray, offset: Int): Boolean {
        if (offset + 8 > bytes.size) return false
        val isLE = bytes[offset] == 0x49.toByte() && bytes[offset + 1] == 0x49.toByte() &&
            bytes[offset + 2] == 0x2A.toByte() && bytes[offset + 3] == 0x00.toByte()
        val isBE = bytes[offset] == 0x4D.toByte() && bytes[offset + 1] == 0x4D.toByte() &&
            bytes[offset + 2] == 0x00.toByte() && bytes[offset + 3] == 0x2A.toByte()
        return isLE || isBE
    }

    private fun parseSingleTiffBlock(bytes: ByteArray, tiffStart: Int): NativeMeta {
        val isLE = bytes[tiffStart] == 0x49.toByte()
        val order = if (isLE) ByteOrder.LITTLE_ENDIAN else ByteOrder.BIG_ENDIAN
        val buf = ByteBuffer.wrap(bytes).order(order)

        fun u16(pos: Int): Int = buf.getShort(pos).toInt() and 0xFFFF
        fun u32(pos: Int): Long = buf.getInt(pos).toLong() and 0xFFFFFFFFL

        val typeSizes = mapOf(1 to 1, 2 to 1, 3 to 2, 4 to 4, 5 to 8, 7 to 1, 9 to 4, 10 to 8)

        fun readIfd(absOffset: Int): Map<Int, Any> {
            val tags = mutableMapOf<Int, Any>()
            if (absOffset < tiffStart || absOffset + 2 > bytes.size) return tags
            val count = u16(absOffset)
            if (count == 0 || count > 500) return tags

            for (idx in 0 until count) {
                val entry = absOffset + 2 + idx * 12
                if (entry + 12 > bytes.size) break

                val tag = u16(entry)
                val type = u16(entry + 2)
                val numValues = u32(entry + 4).toInt()
                val unitSize = typeSizes[type] ?: 1
                val totalBytes = unitSize * numValues
                if (totalBytes <= 0 || totalBytes > 65536) continue

                val valOffset = if (totalBytes <= 4) {
                    entry + 8
                } else {
                    tiffStart + u32(entry + 8).toInt()
                }
                if (valOffset < 0 || valOffset + totalBytes > bytes.size) continue

                when (type) {
                    2 -> {
                        val sb = StringBuilder()
                        for (k in 0 until numValues) {
                            val ch = bytes[valOffset + k].toInt() and 0xFF
                            if (ch == 0) break
                            sb.append(ch.toChar())
                        }
                        tags[tag] = sb.toString().trim()
                    }
                    3 -> {
                        tags[tag] = if (numValues == 1) u16(valOffset)
                        else List(numValues) { k -> u16(valOffset + k * 2) }
                    }
                    4 -> {
                        tags[tag] = if (numValues == 1) u32(valOffset).toInt()
                        else List(numValues) { k -> u32(valOffset + k * 4).toInt() }
                    }
                    5 -> {
                        val arr = List(numValues) { k ->
                            val num = u32(valOffset + k * 8).toDouble()
                            val den = u32(valOffset + k * 8 + 4).toDouble()
                            if (den != 0.0) num / den else 0.0
                        }
                        tags[tag] = if (numValues == 1) arr[0] else arr
                    }
                    10 -> {
                        val arr = List(numValues) { k ->
                            val num = buf.getInt(valOffset + k * 8).toDouble()
                            val den = buf.getInt(valOffset + k * 8 + 4).toDouble()
                            if (den != 0.0) num / den else 0.0
                        }
                        tags[tag] = if (numValues == 1) arr[0] else arr
                    }
                }
            }
            return tags
        }

        val firstIfdOffset = u32(tiffStart + 4).toInt()
        val ifd0 = readIfd(tiffStart + firstIfdOffset)
        val exifPtr = (ifd0[0x8769] as? Number)?.toInt()
        val gpsPtr = (ifd0[0x8825] as? Number)?.toInt()
        val exifIfd = if (exifPtr != null) readIfd(tiffStart + exifPtr) else emptyMap()
        val gpsIfd = if (gpsPtr != null) readIfd(tiffStart + gpsPtr) else emptyMap()

        fun dmsToDec(dmsObj: Any?, refObj: Any?): Double? {
            val list = dmsObj as? List<*> ?: return null
            if (list.size < 2) return null
            val d = (list[0] as? Number)?.toDouble() ?: 0.0
            val m = (list[1] as? Number)?.toDouble() ?: 0.0
            val s = if (list.size >= 3) (list[2] as? Number)?.toDouble() ?: 0.0 else 0.0
            var res = d + m / 60.0 + s / 3600.0
            val ref = refObj as? String
            if (ref == "S" || ref == "W") res = -abs(res)
            return if (res.isNaN()) null else res
        }

        val isoRaw = exifIfd[0x8827]
        val isoVal = when (isoRaw) {
            is Number -> isoRaw.toInt()
            is List<*> -> (isoRaw.firstOrNull() as? Number)?.toInt()
            else -> null
        }

        return NativeMeta(
            make = ifd0[0x010F] as? String ?: "",
            model = ifd0[0x0110] as? String ?: "",
            dateTimeOriginal = (exifIfd[0x9003] ?: exifIfd[0x9004] ?: ifd0[0x0132]) as? String ?: "",
            focalLength35 = (exifIfd[0xA405] as? Number)?.toDouble(),
            focalLength = (exifIfd[0x920A] as? Number)?.toDouble(),
            fNumber = (exifIfd[0x829D] as? Number)?.toDouble(),
            exposureTime = (exifIfd[0x829A] as? Number)?.toDouble(),
            iso = isoVal,
            latitude = dmsToDec(gpsIfd[0x0002], gpsIfd[0x0001]),
            longitude = dmsToDec(gpsIfd[0x0004], gpsIfd[0x0003])
        )
    }
}

object ExifAndGalleryHelper {

    private fun formatRawExifDate(raw: String): String {
        val cleaned = raw.trim()
        if (cleaned.isEmpty()) return ""
        val parts = cleaned.split(" ")
        return if (parts.size == 2) {
            "${parts[0].replace(":", "/")} ${parts[1]}"
        } else cleaned.replace(":", "/")
    }

    suspend fun loadPhotoFromUri(context: Context, uri: Uri): PhotoItem? = withContext(Dispatchers.IO) {
        try {
            var originalName = "photo_${System.currentTimeMillis()}.jpg"
            context.contentResolver.query(uri, null, null, null, null)?.use { cursor ->
                val nameIdx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (cursor.moveToFirst() && nameIdx >= 0) {
                    originalName = cursor.getString(nameIdx) ?: originalName
                }
            }
            val fileName = originalName.substringBeforeLast(".")

            val rawBytes = context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
                ?: return@withContext null

            val diagLines = mutableListOf(
                "檔名：$originalName (${rawBytes.size / 1024} KB)"
            )
            val hexHeader = rawBytes.take(12).joinToString(" ") { String.format("%02X", it) }
            diagLines.add("檔頭 HEX：$hexHeader")

            val source = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                ImageDecoder.createSource(rawBytes)
            } else {
                ImageDecoder.createSource(context.contentResolver, uri)
            }
            val bitmap = ImageDecoder.decodeBitmap(source) { decoder, _, _ ->
                decoder.isMutableRequired = true
                decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            }

            val nativeMeta = NativeExifScanner.parse(rawBytes)
            diagLines.add("原生二進位掃描：找到 ${nativeMeta.foundTiffBlocks} 個 EXIF/TIFF 區段")

            var exifDate = ""
            var exifMake = ""
            var exifModel = ""
            var exifFocal: Double? = null
            var exifFNum: Double? = null
            var exifExp: Double? = null
            var exifIso: String? = null
            var exifLat: Double? = null
            var exifLon: Double? = null

            try {
                val exif = ExifInterface(ByteArrayInputStream(rawBytes))
                exifDate = exif.getAttribute(ExifInterface.TAG_DATETIME_ORIGINAL)
                    ?: exif.getAttribute(ExifInterface.TAG_DATETIME_DIGITIZED)
                    ?: exif.getAttribute(ExifInterface.TAG_DATETIME)
                    ?: ""
                exifMake = exif.getAttribute(ExifInterface.TAG_MAKE)?.trim() ?: ""
                exifModel = exif.getAttribute(ExifInterface.TAG_MODEL)?.trim() ?: ""
                val f35 = exif.getAttributeInt(ExifInterface.TAG_FOCAL_LENGTH_IN_35MM_FILM, -1)
                val fRaw = exif.getAttributeDouble(ExifInterface.TAG_FOCAL_LENGTH, -1.0)
                exifFocal = when {
                    f35 > 0 -> f35.toDouble()
                    fRaw > 0 -> fRaw
                    else -> null
                }
                val fn = exif.getAttributeDouble(ExifInterface.TAG_F_NUMBER, -1.0)
                if (fn > 0) exifFNum = fn
                val ex = exif.getAttributeDouble(ExifInterface.TAG_EXPOSURE_TIME, -1.0)
                if (ex > 0) exifExp = ex
                exifIso = exif.getAttribute(ExifInterface.TAG_PHOTOGRAPHIC_SENSITIVITY)
                exif.latLong?.let { coords ->
                    exifLat = coords[0]
                    exifLon = coords[1]
                }
            } catch (e: Exception) {
                diagLines.add("ExifInterface 輔助略過：${e.message}")
            }

            val finalDate = formatRawExifDate(nativeMeta.dateTimeOriginal.ifEmpty { exifDate })
            val finalMake = nativeMeta.make.ifEmpty { exifMake }
            val finalModel = nativeMeta.model.ifEmpty { exifModel }
            val finalFocal = nativeMeta.focalLength35 ?: nativeMeta.focalLength ?: exifFocal
            val finalFNum = nativeMeta.fNumber ?: exifFNum
            val finalExp = nativeMeta.exposureTime ?: exifExp
            val finalIso = nativeMeta.iso?.toString() ?: exifIso
            val finalLat = nativeMeta.latitude ?: exifLat
            val finalLon = nativeMeta.longitude ?: exifLon

            val camParts = mutableListOf<String>()
            if (finalMake.isNotEmpty() && finalModel.isNotEmpty()) {
                camParts.add(
                    if (finalModel.startsWith(finalMake, ignoreCase = true)) finalModel
                    else "$finalMake $finalModel"
                )
            } else if (finalModel.isNotEmpty() || finalMake.isNotEmpty()) {
                camParts.add(finalModel.ifEmpty { finalMake })
            }
            finalFocal?.let { camParts.add("${it.roundToInt()}mm") }
            finalFNum?.let { camParts.add(String.format("f/%.1f", it)) }
            finalExp?.let {
                if (it > 0) camParts.add(if (it < 1.0) "1/${(1.0 / it).roundToInt()}s" else String.format("%.1fs", it))
            }
            finalIso?.let { camParts.add("ISO $it") }
            val cameraInfo = camParts.joinToString(" · ")

            val hasGps = finalLat != null && finalLon != null
            val exifSummary = when {
                hasGps -> "已讀取 EXIF + GPS"
                finalDate.isNotEmpty() || cameraInfo.isNotEmpty() -> "已讀取 EXIF (無 GPS)"
                else -> "無 EXIF 資訊"
            }

            diagLines.add("拍攝時間：${finalDate.ifEmpty { "無" }}")
            diagLines.add("相機參數：${cameraInfo.ifEmpty { "無" }}")
            if (hasGps) {
                diagLines.add(String.format("GPS 座標：%.6f, %.6f", finalLat, finalLon))
            } else {
                diagLines.add("GPS 座標：無（檔案內不含 GPS 標籤，或經 LINE 傳輸已被清除）")
            }

            val locationName = if (hasGps) {
                reverseGeocode(context, finalLat!!, finalLon!!)
            } else ""

            PhotoItem(
                fileName = fileName,
                originalBitmap = bitmap,
                dateTime = finalDate,
                locationName = locationName,
                latitude = finalLat,
                longitude = finalLon,
                cameraInfo = cameraInfo,
                exifSummary = exifSummary,
                diagText = diagLines.joinToString("\n")
            )
        } catch (e: Exception) {
            e.printStackTrace()
            null
        }
    }

    @Suppress("DEPRECATION")
    suspend fun reverseGeocode(context: Context, lat: Double, lon: Double): String = withContext(Dispatchers.IO) {
        try {
            val geocoder = Geocoder(context, Locale.TRADITIONAL_CHINESE)
            val list = geocoder.getFromLocation(lat, lon, 1)
            val addr = list?.firstOrNull() ?: return@withContext ""
            listOfNotNull(addr.adminArea, addr.subAdminArea, addr.locality, addr.subLocality, addr.featureName)
                .distinct()
                .take(3)
                .joinToString(" ")
        } catch (_: Exception) {
            ""
        }
    }

    suspend fun saveBitmapToGallery(context: Context, bitmap: Bitmap, fileName: String): Boolean = withContext(Dispatchers.IO) {
        try {
            val values = ContentValues().apply {
                put(MediaStore.Images.Media.DISPLAY_NAME, "${fileName}_watermark.jpg")
                put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg")
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    put(MediaStore.Images.Media.RELATIVE_PATH, "Pictures/PhotoExifWatermark")
                    put(MediaStore.Images.Media.IS_PENDING, 1)
                }
            }
            val resolver = context.contentResolver
            val uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values) ?: return@withContext false

            resolver.openOutputStream(uri)?.use { out ->
                bitmap.compress(Bitmap.CompressFormat.JPEG, 94, out)
            }

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                values.clear()
                values.put(MediaStore.Images.Media.IS_PENDING, 0)
                resolver.update(uri, values, null, null)
            }
            true
        } catch (e: Exception) {
            e.printStackTrace()
            false
        }
    }
}
