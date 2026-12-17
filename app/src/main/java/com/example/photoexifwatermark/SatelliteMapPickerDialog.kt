package com.example.photoexifwatermark

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.launch
import org.osmdroid.config.Configuration
import org.osmdroid.events.MapEventsReceiver
import org.osmdroid.tileprovider.tilesource.OnlineTileSourceBase
import org.osmdroid.util.GeoPoint
import org.osmdroid.util.MapTileIndex
import org.osmdroid.views.MapView
import org.osmdroid.views.overlay.MapEventsOverlay
import org.osmdroid.views.overlay.Marker

private val EsriSatelliteSource = object : OnlineTileSourceBase(
    "EsriWorldImagery", 0, 19, 256, ".jpg",
    arrayOf("https://server.arcgisonline.com/ArcGIS/rest/services/World_Imagery/MapServer/tile/")
) {
    override fun getTileURLString(pMapTileIndex: Long): String {
        val z = MapTileIndex.getZoom(pMapTileIndex)
        val y = MapTileIndex.getY(pMapTileIndex)
        val x = MapTileIndex.getX(pMapTileIndex)
        return "$baseUrl$z/$y/$x"
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SatelliteMapPickerDialog(
    initialLat: Double?,
    initialLon: Double?,
    onDismiss: () -> Unit,
    onConfirm: (Double, Double, String) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var selectedLat by remember { mutableStateOf(initialLat) }
    var selectedLon by remember { mutableStateOf(initialLon) }
    var resolvedAddress by remember { mutableStateOf("") }
    var isGeocoding by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        Configuration.getInstance().userAgentValue = context.packageName
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Scaffold(
            topBar = {
                TopAppBar(
                    title = { Text("衛星影像選點") },
                    navigationIcon = {
                        TextButton(onClick = onDismiss) { Text("取消") }
                    }
                )
            }
        ) { innerPadding ->
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
            ) {
                AndroidView(
                    modifier = Modifier.fillMaxSize(),
                    factory = { ctx ->
                        MapView(ctx).apply {
                            setTileSource(EsriSatelliteSource)
                            setMultiTouchControls(true)
                            val startPoint = GeoPoint(initialLat ?: 23.571, initialLon ?: 119.579)
                            controller.setZoom(if (initialLat != null) 15.0 else 10.0)
                            controller.setCenter(startPoint)

                            val pin = Marker(this).apply {
                                setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_BOTTOM)
                            }
                            if (initialLat != null && initialLon != null) {
                                pin.position = startPoint
                                overlays.add(pin)
                            }

                            overlays.add(0, MapEventsOverlay(object : MapEventsReceiver {
                                override fun singleTapConfirmedHelper(p: GeoPoint): Boolean {
                                    selectedLat = p.latitude
                                    selectedLon = p.longitude
                                    pin.position = p
                                    if (!overlays.contains(pin)) overlays.add(pin)
                                    invalidate()

                                    isGeocoding = true
                                    scope.launch {
                                        resolvedAddress = ExifAndGalleryHelper.reverseGeocode(ctx, p.latitude, p.longitude)
                                        isGeocoding = false
                                    }
                                    return true
                                }

                                override fun longPressHelper(p: GeoPoint): Boolean = false
                            }))
                        }
                    }
                )

                Card(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .padding(16.dp),
                    elevation = CardDefaults.cardElevation(defaultElevation = 8.dp)
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        val lat = selectedLat
                        val lon = selectedLon
                        if (lat != null && lon != null) {
                            Text(
                                text = String.format("WGS84: %.6f, %.6f", lat, lon),
                                style = MaterialTheme.typography.bodySmall
                            )
                            Text(
                                text = CoordConverter.formatTwd97(lat, lon),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.primary
                            )
                            Text(
                                text = if (isGeocoding) "查詢地點名稱中..." else resolvedAddress.ifBlank { "已選取衛星位置" },
                                style = MaterialTheme.typography.titleSmall
                            )
                            Button(
                                onClick = { onConfirm(lat, lon, resolvedAddress) },
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text("套用此衛星位置")
                            }
                        } else {
                            Text("請直接點擊衛星影像選取拍攝地點", style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                }
            }
        }
    }
}
