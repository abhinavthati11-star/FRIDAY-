package com.friday.diagnostics

import android.app.ActivityManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.hardware.Sensor
import android.hardware.SensorManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.wifi.WifiManager
import android.os.BatteryManager
import android.os.Build
import android.os.Environment
import android.os.PowerManager
import android.os.StatFs
import android.os.SystemClock
import android.view.WindowManager
import java.io.File
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.sqrt

data class ThermalZoneReading(val name: String, val tempC: Float)
data class CpuCoreInfo(val index: Int, val currentMhz: Int, val minMhz: Int, val maxMhz: Int)
data class SensorSummary(val name: String, val vendor: String, val typeName: String, val powerMa: Float)

data class FridaySnapshot(
    val modelName: String,
    val manufacturer: String,
    val brand: String,
    val deviceCode: String,
    val androidVersion: String,
    val securityPatch: String,
    val buildId: String,
    val kernelVersion: String,
    val abiList: String,
    val uptimeFormatted: String,
    val isPowerSaveMode: Boolean,
    val socName: String,
    val hardwareBoard: String,
    val cpuCores: Int,
    val cpuCoresList: List<CpuCoreInfo>,
    val glEsVersion: String,
    val hasVulkan: Boolean,
    val batteryPercent: Int,
    val batteryTempC: Float,
    val batteryVoltageMv: Int,
    val batteryCurrentMa: Int?,
    val batteryPowerWatts: Float?,
    val batteryHealth: String,
    val batteryTech: String,
    val chargePlugType: String,
    val batteryStatusLabel: String,
    val isCharging: Boolean,
    val chargeCounterMah: Int?,
    val thermalStatusLabel: String,
    val thermalStatusCode: Int,
    val thermalHeadroomPct: Int?,
    val thermalZones: List<ThermalZoneReading>,
    val ramTotalMb: Long,
    val ramUsedMb: Long,
    val ramAvailableMb: Long,
    val isLowMemory: Boolean,
    val storageTotalGb: Float,
    val storageUsedGb: Float,
    val storageFreeGb: Float,
    val resolutionPx: String,
    val densityDpi: Int,
    val refreshRateHz: Float,
    val supportedRefreshRates: String,
    val screenInchesEst: Float,
    val hdrSupported: Boolean,
    val networkType: String,
    val wifiRssiDbm: Int?,
    val wifiLinkSpeedMbps: Int?,
    val wifiFrequencyMhz: Int?,
    val hasNfc: Boolean,
    val hasBluetooth: Boolean,
    val hasCellular: Boolean,
    val sensors: List<SensorSummary>,
    val healthScore: Int,
    val healthWarnings: List<String>
)

object FridayMetricsCollector {
    fun collect(context: Context): FridaySnapshot {
        val batteryIntent = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        val level = batteryIntent?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
        val scale = batteryIntent?.getIntExtra(BatteryManager.EXTRA_SCALE, 100) ?: 100
        val batteryPct = if (level >= 0 && scale > 0) ((level * 100f) / scale).roundToInt() else 0
        val rawTemp = batteryIntent?.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, 0) ?: 0
        val batteryTempC = rawTemp / 10f
        val voltageMv = batteryIntent?.getIntExtra(BatteryManager.EXTRA_VOLTAGE, 0) ?: 0
        val batteryTech = batteryIntent?.getStringExtra(BatteryManager.EXTRA_TECHNOLOGY) ?: "Li-Polymer"

        val status = batteryIntent?.getIntExtra(BatteryManager.EXTRA_STATUS, -1) ?: -1
        val isCharging = status == BatteryManager.BATTERY_STATUS_CHARGING ||
            status == BatteryManager.BATTERY_STATUS_FULL
        val batteryStatusLabel = when (status) {
            BatteryManager.BATTERY_STATUS_CHARGING -> "Charging"
            BatteryManager.BATTERY_STATUS_FULL -> "Full"
            BatteryManager.BATTERY_STATUS_DISCHARGING -> "Discharging"
            BatteryManager.BATTERY_STATUS_NOT_CHARGING -> "Not Charging"
            else -> "Unknown"
        }
        val plugged = batteryIntent?.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) ?: 0
        val chargePlugType = when (plugged) {
            BatteryManager.BATTERY_PLUGGED_AC -> "AC Wall Charger"
            BatteryManager.BATTERY_PLUGGED_USB -> "USB Port"
            BatteryManager.BATTERY_PLUGGED_WIRELESS -> "Wireless"
            else -> "Unplugged"
        }
        val healthInt = batteryIntent?.getIntExtra(
            BatteryManager.EXTRA_HEALTH,
            BatteryManager.BATTERY_HEALTH_UNKNOWN
        ) ?: BatteryManager.BATTERY_HEALTH_UNKNOWN
        val batteryHealth = when (healthInt) {
            BatteryManager.BATTERY_HEALTH_GOOD -> "Good"
            BatteryManager.BATTERY_HEALTH_OVERHEAT -> "Overheat"
            BatteryManager.BATTERY_HEALTH_DEAD -> "Dead"
            BatteryManager.BATTERY_HEALTH_OVER_VOLTAGE -> "Over Voltage"
            BatteryManager.BATTERY_HEALTH_COLD -> "Cold"
            else -> "Unknown"
        }

        val bm = context.getSystemService(Context.BATTERY_SERVICE) as? BatteryManager
        val rawCurrent = bm?.getIntProperty(BatteryManager.BATTERY_PROPERTY_CURRENT_NOW)
        val batteryCurrentMa = if (rawCurrent != null &&
            rawCurrent != Int.MIN_VALUE &&
            rawCurrent != 0
        ) {
            if (abs(rawCurrent) > 10000) rawCurrent / 1000 else rawCurrent
        } else null
        val batteryPowerWatts = if (batteryCurrentMa != null && voltageMv > 0) {
            (abs(batteryCurrentMa) * (voltageMv / 1000f)) / 1000f
        } else null
        val rawCounter = bm?.getIntProperty(BatteryManager.BATTERY_PROPERTY_CHARGE_COUNTER)
        val chargeCounterMah = if (rawCounter != null && rawCounter > 0) rawCounter / 1000 else null

        val powerManager = context.getSystemService(Context.POWER_SERVICE) as? PowerManager
        val isPowerSaveMode = powerManager?.isPowerSaveMode ?: false
        val thermalCode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && powerManager != null) {
            powerManager.currentThermalStatus
        } else 0
        val thermalLabel = when (thermalCode) {
            PowerManager.THERMAL_STATUS_NONE -> "Cool / Optimal"
            PowerManager.THERMAL_STATUS_LIGHT -> "Light Warmth"
            PowerManager.THERMAL_STATUS_MODERATE -> "Moderate Heat"
            PowerManager.THERMAL_STATUS_SEVERE -> "Severe (Throttling)"
            PowerManager.THERMAL_STATUS_CRITICAL -> "Critical Heat"
            PowerManager.THERMAL_STATUS_EMERGENCY, PowerManager.THERMAL_STATUS_SHUTDOWN -> "Emergency"
            else -> "Normal"
        }
        val thermalHeadroomPct = if (
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.R &&
            powerManager != null
        ) {
            try {
                val h = powerManager.getThermalHeadroom(1)
                if (!h.isNaN() && h >= 0f) (h * 100f).roundToInt().coerceIn(0, 150) else null
            } catch (_: Exception) {
                null
            }
        } else null
        val thermalZones = readThermalZones()

        val coreCount = Runtime.getRuntime().availableProcessors().coerceAtLeast(1)
        val cpuCoresList = readCpuCores(coreCount)
        val am = context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        val memInfo = ActivityManager.MemoryInfo()
        am.getMemoryInfo(memInfo)
        val ramTotalMb = memInfo.totalMem / (1024L * 1024L)
        val ramAvailableMb = memInfo.availMem / (1024L * 1024L)
        val ramUsedMb = (ramTotalMb - ramAvailableMb).coerceAtLeast(0L)

        val glEsVersion = try {
            am.deviceConfigurationInfo.glEsVersion
        } catch (_: Exception) {
            "Unknown"
        }
        val pm = context.packageManager
        val hasVulkan = Build.VERSION.SDK_INT >= Build.VERSION_CODES.N &&
            pm.hasSystemFeature(PackageManager.FEATURE_VULKAN_HARDWARE_LEVEL)

        val stat = StatFs(Environment.getDataDirectory().path)
        val gb = 1024f * 1024f * 1024f
        val storageTotalGb = stat.totalBytes.toFloat() / gb
        val storageFreeGb = stat.availableBytes.toFloat() / gb
        val storageUsedGb = (storageTotalGb - storageFreeGb).coerceAtLeast(0f)

        val wm = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
        @Suppress("DEPRECATION")
        val display = wm.defaultDisplay
        val metrics = android.util.DisplayMetrics()
        @Suppress("DEPRECATION")
        display.getRealMetrics(metrics)
        val widthPx = metrics.widthPixels
        val heightPx = metrics.heightPixels
        val xInches = widthPx / metrics.xdpi.coerceAtLeast(1f)
        val yInches = heightPx / metrics.ydpi.coerceAtLeast(1f)
        val screenInches = sqrt((xInches * xInches + yInches * yInches).toDouble()).toFloat()
        val refreshRateHz = display.refreshRate
        val supportedRates = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            display.supportedModes
                .map { it.refreshRate.roundToInt() }
                .distinct()
                .sorted()
                .joinToString(" / ") { "${it}Hz" }
        } else {
            "${refreshRateHz.roundToInt()}Hz"
        }
        val hdrSupported = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            display.hdrCapabilities?.supportedHdrTypes?.isNotEmpty() == true
        } else false

        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        val caps = cm.getNetworkCapabilities(cm.activeNetwork)
        val networkType = when {
            caps == null -> "Offline"
            caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> "Wi-Fi"
            caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> "Mobile Data"
            caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) -> "Ethernet"
            else -> "Connected"
        }
        var wifiRssi: Int? = null
        var wifiLinkSpeed: Int? = null
        var wifiFreq: Int? = null
        if (caps?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true) {
            try {
                val wifiManager =
                    context.applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
                @Suppress("DEPRECATION")
                val info = wifiManager?.connectionInfo
                if (info != null && info.rssi != -127) {
                    wifiRssi = info.rssi
                    wifiLinkSpeed = info.linkSpeed
                    wifiFreq = info.frequency
                }
            } catch (_: Exception) {
            }
        }

        val sm = context.getSystemService(Context.SENSOR_SERVICE) as SensorManager
        val sensors = sm.getSensorList(Sensor.TYPE_ALL).map { sensor ->
            SensorSummary(
                name = sensor.name ?: "Sensor",
                vendor = sensor.vendor ?: "Unknown",
                typeName = sensor.stringType
                    ?.substringAfterLast('.')
                    ?.replace('_', ' ')
                    ?.uppercase(Locale.getDefault()) ?: "GENERIC",
                powerMa = sensor.power
            )
        }

        val socName = if (
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
            Build.SOC_MODEL.isNotBlank()
        ) {
            "${Build.SOC_MANUFACTURER} ${Build.SOC_MODEL}".trim()
        } else {
            Build.HARDWARE ?: "Unknown SoC"
        }
        val uptimeSec = SystemClock.elapsedRealtime() / 1000L
        val days = uptimeSec / 86400L
        val hours = (uptimeSec % 86400L) / 3600L
        val mins = (uptimeSec % 3600L) / 60L
        val uptimeStr = if (days > 0) "${days}d ${hours}h ${mins}m" else "${hours}h ${mins}m"

        var score = 100
        val warnings = mutableListOf<String>()
        if (batteryTempC >= 44f) {
            score -= 25
            warnings.add("Battery is very hot (${batteryTempC}°C) — pause gaming or charging.")
        } else if (batteryTempC >= 40f) {
            score -= 12
            warnings.add("Battery is warm (${batteryTempC}°C) — typical under heavy load.")
        }
        if (thermalCode >= PowerManager.THERMAL_STATUS_SEVERE) {
            score -= 25
            warnings.add("System thermal throttling is active ($thermalLabel).")
        } else if (thermalCode == PowerManager.THERMAL_STATUS_MODERATE) {
            score -= 12
            warnings.add("Moderate device heat detected.")
        } else if (thermalCode == PowerManager.THERMAL_STATUS_LIGHT) {
            score -= 5
        }
        val ramPct = if (ramTotalMb > 0) ramUsedMb * 100f / ramTotalMb else 0f
        if (ramPct > 88f || memInfo.lowMemory) {
            score -= 12
            warnings.add("High RAM pressure (${ramPct.roundToInt()}% used) — close background apps.")
        }
        val storagePct = if (storageTotalGb > 0f) storageUsedGb * 100f / storageTotalGb else 0f
        if (storagePct > 90f) {
            score -= 10
            warnings.add("Internal storage is over 90% full — may slow down writes.")
        }
        if (batteryPct < 15 && !isCharging) {
            score -= 10
            warnings.add("Low battery ($batteryPct%) may limit peak performance.")
        }
        if (isPowerSaveMode) {
            warnings.add("Power Save Mode is ON (refresh rate and CPU clocks may be capped).")
        }

        return FridaySnapshot(
            modelName = Build.MODEL ?: "Android Device",
            manufacturer = Build.MANUFACTURER ?: "",
            brand = Build.BRAND ?: "",
            deviceCode = Build.DEVICE ?: "",
            androidVersion = "Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})",
            securityPatch = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                Build.VERSION.SECURITY_PATCH
            } else "N/A",
            buildId = Build.DISPLAY ?: Build.ID,
            kernelVersion = System.getProperty("os.version") ?: "Unknown",
            abiList = Build.SUPPORTED_ABIS.joinToString(", "),
            uptimeFormatted = uptimeStr,
            isPowerSaveMode = isPowerSaveMode,
            socName = socName,
            hardwareBoard = Build.HARDWARE ?: "Unknown",
            cpuCores = coreCount,
            cpuCoresList = cpuCoresList,
            glEsVersion = glEsVersion,
            hasVulkan = hasVulkan,
            batteryPercent = batteryPct,
            batteryTempC = batteryTempC,
            batteryVoltageMv = voltageMv,
            batteryCurrentMa = batteryCurrentMa,
            batteryPowerWatts = batteryPowerWatts,
            batteryHealth = batteryHealth,
            batteryTech = batteryTech,
            chargePlugType = chargePlugType,
            batteryStatusLabel = batteryStatusLabel,
            isCharging = isCharging,
            chargeCounterMah = chargeCounterMah,
            thermalStatusLabel = thermalLabel,
            thermalStatusCode = thermalCode,
            thermalHeadroomPct = thermalHeadroomPct,
            thermalZones = thermalZones,
            ramTotalMb = ramTotalMb,
            ramUsedMb = ramUsedMb,
            ramAvailableMb = ramAvailableMb,
            isLowMemory = memInfo.lowMemory,
            storageTotalGb = storageTotalGb,
            storageUsedGb = storageUsedGb,
            storageFreeGb = storageFreeGb,
            resolutionPx = "${widthPx} × ${heightPx} px",
            densityDpi = metrics.densityDpi,
            refreshRateHz = refreshRateHz,
            supportedRefreshRates = supportedRates,
            screenInchesEst = screenInches,
            hdrSupported = hdrSupported,
            networkType = networkType,
            wifiRssiDbm = wifiRssi,
            wifiLinkSpeedMbps = wifiLinkSpeed,
            wifiFrequencyMhz = wifiFreq,
            hasNfc = pm.hasSystemFeature(PackageManager.FEATURE_NFC),
            hasBluetooth = pm.hasSystemFeature(PackageManager.FEATURE_BLUETOOTH),
            hasCellular = pm.hasSystemFeature(PackageManager.FEATURE_TELEPHONY),
            sensors = sensors,
            healthScore = score.coerceIn(0, 100),
            healthWarnings = warnings
        )
    }

    private fun readCpuCores(count: Int): List<CpuCoreInfo> {
        return (0 until count).map { index ->
            val base = "/sys/devices/system/cpu/cpu$index/cpufreq"
            CpuCoreInfo(
                index = index,
                currentMhz = readFreqMhz("$base/scaling_cur_freq"),
                minMhz = readFreqMhz("$base/cpuinfo_min_freq"),
                maxMhz = readFreqMhz("$base/cpuinfo_max_freq")
            )
        }
    }

    private fun readFreqMhz(path: String): Int = try {
        val raw = File(path).readText().trim().toLongOrNull() ?: return 0
        (raw / 1000L).toInt()
    } catch (_: Exception) {
        0
    }

    private fun readThermalZones(): List<ThermalZoneReading> {
        val result = mutableListOf<ThermalZoneReading>()
        val entries = File("/sys/class/thermal")
            .listFiles { file -> file.name.startsWith("thermal_zone") }
            ?: return result
        for (dir in entries.sortedBy { it.name }) {
            try {
                val type = File(dir, "type").readText().trim()
                val raw = File(dir, "temp").readText().trim().toFloatOrNull() ?: continue
                val tempC = if (raw > 1000f) raw / 1000f else if (raw > 150f) raw / 10f else raw
                if (tempC in 5f..120f) {
                    result.add(ThermalZoneReading(type, (tempC * 10f).roundToInt() / 10f))
                }
            } catch (_: Exception) {
            }
            if (result.size >= 16) break
        }
        return result
    }

    fun runCpuBenchmarkRound(durationMs: Long = 350L): Long {
        val start = System.nanoTime()
        val limitNs = durationMs * 1_000_000L
        var operations = 0L
        var sink = 0.0
        while (System.nanoTime() - start < limitNs) {
            var n = 3
            while (n < 400) {
                var prime = true
                var divisor = 3
                while (divisor * divisor <= n) {
                    if (n % divisor == 0) {
                        prime = false
                        break
                    }
                    divisor += 2
                }
                if (prime) sink += sqrt(n.toDouble())
                operations++
                n += 2
            }
        }
        if (sink < 0.0) println(sink)
        val elapsedSeconds =
            ((System.nanoTime() - start) / 1_000_000_000.0).coerceAtLeast(0.001)
        return (operations / elapsedSeconds).toLong()
    }
}
