package com.friday.diagnostics

import android.os.Bundle
import android.view.Choreographer
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            MaterialTheme(
                colorScheme = darkColorScheme(
                    primary = Color(0xFF22D3EE),
                    background = Color(0xFF060B16),
                    surface = Color(0xFF0F172A),
                    onBackground = Color(0xFFE2E8F0),
                    onSurface = Color(0xFFE2E8F0)
                )
            ) {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = MaterialTheme.colorScheme.background
                ) {
                    FridayApp()
                }
            }
        }
    }
}

private enum class FridayTab(val label: String) {
    OVERVIEW("Overview"),
    CPU("CPU & GPU"),
    THERMALS("Battery & Temps"),
    SYSTEM("Display & System"),
    SENSORS("Sensors")
}

@Composable
fun FridayApp() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var selectedTab by remember { mutableStateOf(FridayTab.OVERVIEW) }
    var snapshot by remember { mutableStateOf(FridayMetricsCollector.collect(context)) }
    var liveFps by remember { mutableIntStateOf(0) }
    var benchRunning by remember { mutableStateOf(false) }
    var benchProgress by remember { mutableFloatStateOf(0f) }
    var benchRounds by remember { mutableStateOf<List<Long>>(emptyList()) }
    var benchScore by remember { mutableStateOf<Long?>(null) }
    var benchStability by remember { mutableStateOf<Int?>(null) }

    DisposableEffect(Unit) {
        val choreographer = Choreographer.getInstance()
        var frameCount = 0
        var lastTimeNs = System.nanoTime()
        val callback = object : Choreographer.FrameCallback {
            override fun doFrame(frameTimeNanos: Long) {
                frameCount++
                val diff = frameTimeNanos - lastTimeNs
                if (diff >= 1_000_000_000L) {
                    liveFps = ((frameCount * 1_000_000_000L) / diff).toInt()
                    frameCount = 0
                    lastTimeNs = frameTimeNanos
                }
                choreographer.postFrameCallback(this)
            }
        }
        choreographer.postFrameCallback(callback)
        onDispose { choreographer.removeFrameCallback(callback) }
    }

    LaunchedEffect(Unit) {
        while (true) {
            snapshot = withContext(Dispatchers.Default) {
                FridayMetricsCollector.collect(context)
            }
            delay(1500L)
        }
    }

    val scoreColor = when {
        snapshot.healthScore >= 85 -> Color(0xFF22D3EE)
        snapshot.healthScore >= 65 -> Color(0xFFF59E0B)
        else -> Color(0xFFF43F5E)
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xFF060B16))
            .padding(top = 12.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    "F.R.I.D.A.Y.",
                    fontSize = 23.sp,
                    fontWeight = FontWeight.ExtraBold,
                    letterSpacing = 2.sp,
                    color = Color(0xFF22D3EE)
                )
                Text(
                    "${snapshot.manufacturer.uppercase(Locale.getDefault())} ${snapshot.modelName} · ${snapshot.androidVersion}",
                    fontSize = 11.sp,
                    color = Color(0xFF94A3B8)
                )
            }
            Surface(color = scoreColor.copy(alpha = 0.16f), shape = RoundedCornerShape(50)) {
                Text(
                    "${snapshot.healthScore} / 100",
                    color = scoreColor,
                    fontWeight = FontWeight.Bold,
                    fontSize = 13.sp,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                )
            }
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            FridayTab.entries.forEach { tab ->
                val active = tab == selectedTab
                Surface(
                    onClick = { selectedTab = tab },
                    shape = RoundedCornerShape(50),
                    color = if (active) Color(0xFF22D3EE) else Color(0xFF172033)
                ) {
                    Text(
                        tab.label,
                        color = if (active) Color(0xFF041C24) else Color(0xFFCBD5E1),
                        fontSize = 12.sp,
                        fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp)
                    )
                }
            }
        }

        Column(
            modifier = Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 6.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            when (selectedTab) {
                FridayTab.OVERVIEW -> {
                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        KpiTile(
                            "Live FPS",
                            if (liveFps > 0) "$liveFps" else "--",
                            "${snapshot.refreshRateHz.toInt()}Hz Panel",
                            Color(0xFF22D3EE),
                            Modifier.weight(1f)
                        )
                        KpiTile(
                            "Battery Temp",
                            String.format(Locale.getDefault(), "%.1f°C", snapshot.batteryTempC),
                            snapshot.thermalStatusLabel,
                            if (snapshot.batteryTempC >= 40f) Color(0xFFF59E0B) else Color(0xFF10B981),
                            Modifier.weight(1f)
                        )
                    }
                    FridayCard("System Diagnostics") {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(16.dp)
                        ) {
                            HealthArc(snapshot.healthScore, scoreColor)
                            Column(
                                modifier = Modifier.weight(1f),
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                if (snapshot.healthWarnings.isEmpty()) {
                                    Text(
                                        "All systems nominal",
                                        fontSize = 14.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = Color(0xFF22D3EE)
                                    )
                                } else {
                                    snapshot.healthWarnings.forEach {
                                        Text("• $it", fontSize = 12.sp, color = Color(0xFFFCD34D))
                                    }
                                }
                            }
                        }
                    }
                    FridayCard("Storage, Power & Network") {
                        val storagePct = if (snapshot.storageTotalGb > 0f) {
                            snapshot.storageUsedGb / snapshot.storageTotalGb
                        } else 0f
                        MetricRow(
                            "Internal Storage",
                            String.format(
                                Locale.getDefault(),
                                "%.1f / %.1f GB",
                                snapshot.storageUsedGb,
                                snapshot.storageTotalGb
                            )
                        )
                        LinearProgressIndicator(
                            progress = { storagePct.coerceIn(0f, 1f) },
                            modifier = Modifier.fillMaxWidth().height(6.dp),
                            color = Color(0xFF818CF8),
                            trackColor = Color(0xFF1E293B)
                        )
                        MetricRow("Network", snapshot.networkType)
                        MetricRow("Battery", "${snapshot.batteryPercent}% · ${snapshot.batteryStatusLabel}")
                        MetricRow("RAM", "${snapshot.ramAvailableMb} MB available")
                        MetricRow("Uptime", snapshot.uptimeFormatted)
                    }
                }

                FridayTab.CPU -> {
                    FridayCard("SoC & Graphics") {
                        MetricRow("SoC / Chipset", snapshot.socName)
                        MetricRow("Board / Hardware", snapshot.hardwareBoard)
                        MetricRow("CPU Cores", "${snapshot.cpuCores} logical cores")
                        MetricRow("Architecture", snapshot.abiList)
                        MetricRow("OpenGL ES", snapshot.glEsVersion)
                        MetricRow("Vulkan", if (snapshot.hasVulkan) "Supported" else "Not reported")
                    }
                    FridayCard("Per-Core Frequencies") {
                        if (snapshot.cpuCoresList.all { it.currentMhz == 0 }) {
                            Text(
                                "Per-core frequencies are restricted by Android.",
                                fontSize = 12.sp,
                                color = Color(0xFF94A3B8)
                            )
                        } else {
                            snapshot.cpuCoresList.forEach { core ->
                                val ratio = if (core.maxMhz > 0) {
                                    (core.currentMhz.toFloat() / core.maxMhz).coerceIn(0f, 1f)
                                } else 0f
                                Row(
                                    Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Text("Core ${core.index}", fontSize = 12.sp, color = Color(0xFFCBD5E1))
                                    Text(
                                        if (core.currentMhz > 0) "${core.currentMhz} MHz" else "Sleeping",
                                        fontSize = 12.sp,
                                        color = Color(0xFF22D3EE)
                                    )
                                }
                                LinearProgressIndicator(
                                    progress = { ratio },
                                    modifier = Modifier.fillMaxWidth().height(5.dp),
                                    color = Color(0xFF22D3EE),
                                    trackColor = Color(0xFF1E293B)
                                )
                            }
                        }
                    }
                    FridayCard("CPU Stress Test") {
                        Text(
                            "Runs 10 sustained compute rounds.",
                            fontSize = 12.sp,
                            color = Color(0xFF94A3B8)
                        )
                        if (benchRunning) {
                            LinearProgressIndicator(
                                progress = { benchProgress },
                                modifier = Modifier.fillMaxWidth().height(8.dp)
                            )
                        }
                        if (benchScore != null && benchStability != null) {
                            MetricRow("Average", "$benchScore ops/sec")
                            MetricRow("Stability", "$benchStability%")
                        }
                        Button(
                            onClick = {
                                benchRunning = true
                                benchProgress = 0f
                                benchRounds = emptyList()
                                scope.launch {
                                    val rounds = mutableListOf<Long>()
                                    for (i in 1..10) {
                                        val ops = withContext(Dispatchers.Default) {
                                            FridayMetricsCollector.runCpuBenchmarkRound(350L)
                                        }
                                        rounds.add(ops)
                                        benchRounds = rounds.toList()
                                        benchProgress = i / 10f
                                    }
                                    benchScore = rounds.average().toLong()
                                    val peak = rounds.maxOrNull()?.coerceAtLeast(1L) ?: 1L
                                    benchStability =
                                        ((rounds.takeLast(2).average() / peak) * 100.0)
                                            .toInt().coerceIn(0, 100)
                                    benchRunning = false
                                }
                            },
                            enabled = !benchRunning,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(if (benchRunning) "Running..." else "Run 10-Round Stress Test")
                        }
                    }
                }

                FridayTab.THERMALS -> {
                    FridayCard("Battery Telemetry") {
                        MetricRow("Charge", "${snapshot.batteryPercent}% · ${snapshot.batteryStatusLabel}")
                        MetricRow("Temperature", String.format(Locale.getDefault(), "%.1f °C", snapshot.batteryTempC))
                        MetricRow("Voltage", "${snapshot.batteryVoltageMv} mV")
                        snapshot.batteryCurrentMa?.let {
                            MetricRow("Live Current", "${kotlin.math.abs(it)} mA")
                        }
                        snapshot.batteryPowerWatts?.let {
                            MetricRow("Estimated Power", String.format(Locale.getDefault(), "%.2f W", it))
                        }
                        MetricRow("Power Source", snapshot.chargePlugType)
                        MetricRow("Health / Tech", "${snapshot.batteryHealth} · ${snapshot.batteryTech}")
                    }
                    FridayCard("Thermal Status") {
                        MetricRow("Android Status", snapshot.thermalStatusLabel)
                        snapshot.thermalHeadroomPct?.let {
                            MetricRow("Thermal Headroom", "$it% used")
                        }
                        if (snapshot.thermalZones.isEmpty()) {
                            Text(
                                "Raw thermal zone files are restricted on this firmware.",
                                fontSize = 12.sp,
                                color = Color(0xFF94A3B8)
                            )
                        } else {
                            snapshot.thermalZones.forEach {
                                Row(
                                    Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Text(it.name, fontSize = 12.sp, color = Color(0xFF94A3B8))
                                    Text("${it.tempC} °C", fontSize = 12.sp, color = Color.White)
                                }
                            }
                        }
                    }
                }

                FridayTab.SYSTEM -> {
                    FridayCard("Display") {
                        MetricRow("Resolution", snapshot.resolutionPx)
                        MetricRow("Estimated Size", String.format(Locale.getDefault(), "%.2f inches", snapshot.screenInchesEst))
                        MetricRow("Pixel Density", "${snapshot.densityDpi} dpi")
                        MetricRow("Refresh Rate", "${snapshot.refreshRateHz.toInt()} Hz")
                        MetricRow("Supported Modes", snapshot.supportedRefreshRates)
                        MetricRow("Live UI FPS", if (liveFps > 0) "$liveFps FPS" else "Measuring")
                        MetricRow("HDR", if (snapshot.hdrSupported) "Supported" else "Standard SDR")
                    }
                    FridayCard("System & Firmware") {
                        MetricRow("Model", "${snapshot.manufacturer} ${snapshot.modelName}")
                        MetricRow("Brand / Codename", "${snapshot.brand} / ${snapshot.deviceCode}")
                        MetricRow("OS", snapshot.androidVersion)
                        MetricRow("Security Patch", snapshot.securityPatch)
                        MetricRow("Build", snapshot.buildId)
                        MetricRow("Kernel", snapshot.kernelVersion)
                        MetricRow("Power Save", if (snapshot.isPowerSaveMode) "ON" else "OFF")
                        MetricRow("Uptime", snapshot.uptimeFormatted)
                    }
                    FridayCard("Connectivity") {
                        MetricRow("Active Network", snapshot.networkType)
                        snapshot.wifiFrequencyMhz?.let {
                            MetricRow("Wi-Fi Band", if (it >= 5000) "5 GHz" else "2.4 GHz")
                        }
                        snapshot.wifiLinkSpeedMbps?.let { MetricRow("Link Speed", "$it Mbps") }
                        snapshot.wifiRssiDbm?.let { MetricRow("Signal", "$it dBm") }
                        MetricRow("Bluetooth", if (snapshot.hasBluetooth) "Available" else "No")
                        MetricRow("NFC", if (snapshot.hasNfc) "Available" else "No")
                        MetricRow("Cellular", if (snapshot.hasCellular) "Present" else "Wi-Fi Only")
                    }
                }

                FridayTab.SENSORS -> {
                    FridayCard("Hardware Sensors (${snapshot.sensors.size})") {
                        snapshot.sensors.forEach { sensor ->
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .background(Color(0xFF060B16), RoundedCornerShape(10.dp))
                                    .padding(10.dp)
                            ) {
                                Text(
                                    sensor.name,
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = Color.White
                                )
                                Text(
                                    "${sensor.typeName} · ${sensor.vendor}",
                                    fontSize = 11.sp,
                                    color = Color(0xFF94A3B8)
                                )
                            }
                        }
                    }
                }
            }
            Spacer(modifier = Modifier.height(16.dp))
        }
    }
}

@Composable
fun KpiTile(
    label: String,
    value: String,
    subtitle: String,
    accent: Color,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .background(Color(0xFF0F172A), RoundedCornerShape(16.dp))
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Text(label, fontSize = 11.sp, color = Color(0xFF94A3B8))
        Text(value, fontSize = 22.sp, fontWeight = FontWeight.ExtraBold, color = accent)
        Text(subtitle, fontSize = 11.sp, color = Color(0xFFCBD5E1))
    }
}

@Composable
fun HealthArc(score: Int, color: Color) {
    Box(modifier = Modifier.size(84.dp), contentAlignment = Alignment.Center) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val stroke = 9.dp.toPx()
            drawArc(
                color = Color(0xFF1E293B),
                startAngle = -90f,
                sweepAngle = 360f,
                useCenter = false,
                style = Stroke(width = stroke, cap = StrokeCap.Round),
                topLeft = Offset(stroke / 2, stroke / 2),
                size = Size(size.width - stroke, size.height - stroke)
            )
            drawArc(
                color = color,
                startAngle = -90f,
                sweepAngle = (score / 100f) * 360f,
                useCenter = false,
                style = Stroke(width = stroke, cap = StrokeCap.Round),
                topLeft = Offset(stroke / 2, stroke / 2),
                size = Size(size.width - stroke, size.height - stroke)
            )
        }
        Text("$score", fontSize = 22.sp, fontWeight = FontWeight.ExtraBold, color = Color.White)
    }
}

@Composable
fun FridayCard(
    title: String,
    content: @Composable ColumnScope.() -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(Color(0xFF0F172A), RoundedCornerShape(16.dp))
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Text(title, fontSize = 15.sp, fontWeight = FontWeight.Bold, color = Color.White)
        content()
    }
}

@Composable
fun MetricRow(label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(label, fontSize = 12.sp, color = Color(0xFF94A3B8), modifier = Modifier.weight(1f))
        Text(value, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = Color(0xFFF1F5F9))
    }
}
