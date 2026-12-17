package com.example.photoexifwatermark

import android.Manifest
import android.os.Build
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            MaterialTheme(colorScheme = darkColorScheme()) {
                PhotoWatermarkApp()
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PhotoWatermarkApp() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var photos by remember { mutableStateOf<List<PhotoItem>>(emptyList()) }
    var selectedIndex by remember { mutableIntStateOf(0) }
    var showMapDialog by remember { mutableStateOf(false) }
    var showDiagDialog by remember { mutableStateOf(false) }
    var isSaving by remember { mutableStateOf(false) }

    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { }

    LaunchedEffect(Unit) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            permissionLauncher.launch(Manifest.permission.ACCESS_MEDIA_LOCATION)
        }
    }

    val filePicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenMultipleDocuments()
    ) { uris ->
        if (uris.isEmpty()) return@rememberLauncherForActivityResult
        scope.launch {
            val loaded = uris.mapNotNull { ExifAndGalleryHelper.loadPhotoFromUri(context, it) }
            if (loaded.isNotEmpty()) {
                photos = photos + loaded
                Toast.makeText(context, "已載入 ${loaded.size} 張照片", Toast.LENGTH_SHORT).show()
            }
        }
    }

    fun updateCurrent(transform: (PhotoItem) -> PhotoItem) {
        if (selectedIndex !in photos.indices) return
        photos = photos.toMutableList().also { list ->
            list[selectedIndex] = transform(list[selectedIndex])
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("照片浮水印與定位") },
                actions = {
                    IconButton(onClick = { filePicker.launch(arrayOf("image/*")) }) {
                        Icon(Icons.Default.AddPhotoAlternate, contentDescription = "選取照片")
                    }
                    if (photos.isNotEmpty()) {
                        IconButton(onClick = { showDiagDialog = true }) {
                            Icon(Icons.Default.Info, contentDescription = "EXIF 診斷")
                        }
                        TextButton(
                            enabled = !isSaving,
                            onClick = {
                                isSaving = true
                                scope.launch {
                                    var okCount = 0
                                    photos.forEach { item ->
                                        val bmp = WatermarkRenderer.render(item)
                                        if (ExifAndGalleryHelper.saveBitmapToGallery(context, bmp, item.fileName)) {
                                            okCount++
                                        }
                                    }
                                    isSaving = false
                                    Toast.makeText(context, "已儲存 $okCount 張照片至相簿", Toast.LENGTH_LONG).show()
                                }
                            }
                        ) {
                            Text(if (isSaving) "儲存中..." else "全部儲存")
                        }
                    }
                }
            )
        }
    ) { innerPadding ->
        if (photos.isEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding),
                contentAlignment = Alignment.Center
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Icon(Icons.Default.PhotoLibrary, contentDescription = null, modifier = Modifier.size(64.dp))
                    Text("支援多張選取與 iPhone HEIC 原生 EXIF 讀取")
                    Button(onClick = { filePicker.launch(arrayOf("image/*")) }) {
                        Text("從手機選取照片")
                    }
                }
            }
        } else {
            val current = photos[selectedIndex]
            val previewBitmap = remember(current) { WatermarkRenderer.render(current) }

            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(250.dp)
                        .background(Color.Black),
                    contentAlignment = Alignment.Center
                ) {
                    Image(
                        bitmap = previewBitmap.asImageBitmap(),
                        contentDescription = "預覽",
                        modifier = Modifier.fillMaxSize(),
                        contentScale = ContentScale.Fit
                    )
                    Surface(
                        color = if (current.hasGPS) Color(0xCC10B981) else Color(0xDDF59E0B),
                        shape = RoundedCornerShape(50),
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .padding(8.dp)
                            .clickable { showDiagDialog = true }
                    ) {
                        Text(
                            text = "${current.exifSummary.ifEmpty { if (current.hasGPS) "GPS 正常" else "無 GPS" }} (點此診斷)",
                            style = MaterialTheme.typography.labelSmall,
                            color = Color.White,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                        )
                    }
                }

                LazyRow(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 8.dp),
                    contentPadding = PaddingValues(horizontal = 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    itemsIndexed(photos) { idx, item ->
                        Image(
                            bitmap = item.originalBitmap.asImageBitmap(),
                            contentDescription = item.fileName,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier
                                .size(58.dp)
                                .clip(RoundedCornerShape(8.dp))
                                .border(
                                    width = if (idx == selectedIndex) 3.dp else 1.dp,
                                    color = if (idx == selectedIndex) MaterialTheme.colorScheme.primary else Color.Gray,
                                    shape = RoundedCornerShape(8.dp)
                                )
                                .clickable { selectedIndex = idx }
                        )
                    }
                }

                Column(
                    modifier = Modifier
                        .weight(1f)
                        .verticalScroll(rememberScrollState())
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Button(
                        onClick = { showMapDialog = true },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(Icons.Default.Public, contentDescription = null)
                        Spacer(Modifier.width(8.dp))
                        Text(if (current.hasGPS) "在衛星影像上修改位置" else "在衛星影像上選取位置")
                    }

                    CheckableTextField("地點名稱", current.config.visible.showLocation, current.locationName,
                        onCheckedChange = { c -> updateCurrent { it.copy(config = it.config.copy(visible = it.config.visible.copy(showLocation = c))) } },
                        onValueChange = { v -> updateCurrent { it.copy(locationName = v) } }
                    )

                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(
                            checked = current.config.visible.showCoord,
                            onCheckedChange = { c -> updateCurrent { it.copy(config = it.config.copy(visible = it.config.visible.copy(showCoord = c))) } }
                        )
                        Text(
                            text = current.formattedCoordLines().joinToString("\n").ifEmpty { "尚無 GPS 座標" },
                            style = MaterialTheme.typography.bodySmall,
                            fontFamily = FontFamily.Monospace
                        )
                    }

                    CheckableTextField("拍攝時間", current.config.visible.showDateTime, current.dateTime,
                        onCheckedChange = { c -> updateCurrent { it.copy(config = it.config.copy(visible = it.config.visible.copy(showDateTime = c))) } },
                        onValueChange = { v -> updateCurrent { it.copy(dateTime = v) } }
                    )

                    CheckableTextField("相機參數", current.config.visible.showCamera, current.cameraInfo,
                        onCheckedChange = { c -> updateCurrent { it.copy(config = it.config.copy(visible = it.config.visible.copy(showCamera = c))) } },
                        onValueChange = { v -> updateCurrent { it.copy(cameraInfo = v) } }
                    )

                    CheckableTextField("自訂備註", current.config.visible.showNote, current.note,
                        onCheckedChange = { c -> updateCurrent { it.copy(config = it.config.copy(visible = it.config.visible.copy(showNote = c))) } },
                        onValueChange = { v -> updateCurrent { it.copy(note = v) } }
                    )

                    Text("顯示位置", style = MaterialTheme.typography.labelLarge)
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        itemsIndexed(WatermarkPosition.entries) { _, pos ->
                            FilterChip(
                                selected = current.config.position == pos,
                                onClick = { updateCurrent { it.copy(config = it.config.copy(position = pos)) } },
                                label = { Text(pos.label) }
                            )
                        }
                    }

                    Text("座標格式", style = MaterialTheme.typography.labelLarge)
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        itemsIndexed(CoordFormat.entries) { _, fmt ->
                            FilterChip(
                                selected = current.config.coordFormat == fmt,
                                onClick = { updateCurrent { it.copy(config = it.config.copy(coordFormat = fmt)) } },
                                label = { Text(fmt.label) }
                            )
                        }
                    }

                    Text("背景樣式", style = MaterialTheme.typography.labelLarge)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        WatermarkStyle.entries.forEach { st ->
                            FilterChip(
                                selected = current.config.style == st,
                                onClick = { updateCurrent { it.copy(config = it.config.copy(style = st)) } },
                                label = { Text(st.label) }
                            )
                        }
                    }

                    Text("字體大小：${(current.config.fontSizeScale * 100).toInt()}%")
                    Slider(
                        value = current.config.fontSizeScale,
                        onValueChange = { s -> updateCurrent { it.copy(config = it.config.copy(fontSizeScale = s)) } },
                        valueRange = 0.6f..1.6f
                    )

                    if (photos.size > 1) {
                        OutlinedButton(
                            onClick = {
                                val cfg = current.config
                                photos = photos.map { it.copy(config = cfg) }
                                Toast.makeText(context, "已套用位置、勾選與樣式至全部 ${photos.size} 張", Toast.LENGTH_SHORT).show()
                            },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text("套用目前設定至全部照片")
                        }
                    }
                }
            }
        }
    }

    if (showDiagDialog && selectedIndex in photos.indices) {
        AlertDialog(
            onDismissRequest = { showDiagDialog = false },
            title = { Text("檔案 EXIF 診斷結果") },
            text = {
                Text(
                    text = photos[selectedIndex].diagText.ifEmpty { "無診斷資訊" },
                    fontFamily = FontFamily.Monospace,
                    style = MaterialTheme.typography.bodySmall
                )
            },
            confirmButton = {
                TextButton(onClick = { showDiagDialog = false }) { Text("關閉") }
            }
        )
    }

    if (showMapDialog && selectedIndex in photos.indices) {
        val cur = photos[selectedIndex]
        SatelliteMapPickerDialog(
            initialLat = cur.latitude,
            initialLon = cur.longitude,
            onDismiss = { showMapDialog = false },
            onConfirm = { lat, lon, addr ->
                updateCurrent {
                    it.copy(
                        latitude = lat,
                        longitude = lon,
                        locationName = addr.ifBlank { it.locationName },
                        exifSummary = "已手動衛星定位"
                    )
                }
                showMapDialog = false
            }
        )
    }
}

@Composable
private fun CheckableTextField(
    label: String,
    checked: Boolean,
    value: String,
    onCheckedChange: (Boolean) -> Unit,
    onValueChange: (String) -> Unit
) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
        Checkbox(checked = checked, onCheckedChange = onCheckedChange)
        OutlinedTextField(
            value = value,
            onValueChange = onValueChange,
            label = { Text(label) },
            singleLine = true,
            modifier = Modifier.weight(1f)
        )
    }
}
