package com.akash.pocketmind.platform

import android.app.ActivityManager
import android.content.ComponentCallbacks2
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.res.Configuration
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.Uri
import android.os.BatteryManager
import android.os.Build
import android.os.StatFs
import com.akash.pocketmind.coremodel.Platform
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import java.io.File

class AndroidAppPaths(context: Context) : AppPaths {
    override val filesDir: String = context.filesDir.absolutePath
    override val databasePath: String = context.getDatabasePath("pocketmind.db").absolutePath
}

class AndroidStorageInfo : StorageInfo {
    override fun availableBytes(path: String): Long {
        var dir = File(path)
        while (!dir.exists()) dir = dir.parentFile ?: return 0
        return StatFs(dir.absolutePath).availableBytes
    }
}

class AndroidMemoryInfo(context: Context) : MemoryInfo {
    private val am = context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
    private fun info() = ActivityManager.MemoryInfo().also { am.getMemoryInfo(it) }
    override fun totalRamMb(): Int = (info().totalMem / (1024 * 1024)).toInt()
    override fun availableMb(): Int = (info().availMem / (1024 * 1024)).toInt()
}

/** onTrimMemory at RUNNING_LOW or worse (or UI_HIDDEN+) → unload the chat model. */
class AndroidMemoryPressureMonitor(private val context: Context) : MemoryPressureMonitor {
    override val events: Flow<Unit> = callbackFlow {
        val callbacks = object : ComponentCallbacks2 {
            @Suppress("DEPRECATION")
            override fun onTrimMemory(level: Int) {
                if (level >= ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW) trySend(Unit)
            }
            override fun onConfigurationChanged(newConfig: Configuration) = Unit
            @Deprecated("Deprecated in Java")
            override fun onLowMemory() { trySend(Unit) }
        }
        context.applicationContext.registerComponentCallbacks(callbacks)
        awaitClose { context.applicationContext.unregisterComponentCallbacks(callbacks) }
    }
}

/** Reads VmRSS from /proc/self/status (resident memory incl. mmapped model pages in use). */
class AndroidMemorySampler : MemorySampler {
    override val metricName = "peak RSS, sampled"
    override fun currentMb(): Int = try {
        File("/proc/self/status").useLines { lines ->
            lines.firstOrNull { it.startsWith("VmRSS:") }
                ?.filter { it.isDigit() }?.toLong()?.div(1024)?.toInt() ?: 0
        }
    } catch (e: Exception) { 0 }
}

class AndroidConnectivityMonitor(context: Context) : ConnectivityMonitor {
    private val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
    override val isUnmetered: Flow<Boolean> = callbackFlow {
        fun current(): Boolean {
            val caps = cm.getNetworkCapabilities(cm.activeNetwork) ?: return false
            return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED)
        }
        val cb = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) { trySend(current()) }
            override fun onLost(network: Network) { trySend(current()) }
            override fun onCapabilitiesChanged(network: Network, caps: NetworkCapabilities) { trySend(current()) }
        }
        trySend(current())
        cm.registerDefaultNetworkCallback(cb)
        awaitClose { cm.unregisterNetworkCallback(cb) }
    }.distinctUntilChanged()
}

class AndroidDeviceInfo(private val context: Context, private val memory: MemoryInfo) : DeviceInfo {
    override fun describe(): DeviceDescription {
        val chip = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) "${Build.SOC_MANUFACTURER} ${Build.SOC_MODEL}" else Build.HARDWARE
        val version = try {
            context.packageManager.getPackageInfo(context.packageName, 0).versionName ?: "?"
        } catch (e: Exception) { "?" }
        return DeviceDescription(
            platform = Platform.ANDROID,
            model = "${Build.MANUFACTURER} ${Build.MODEL}",
            chip = chip,
            osVersion = "Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})",
            totalRamMb = memory.totalRamMb(),
            appVersion = version,
        )
    }
}

class AndroidThermalInfo(private val context: Context) : ThermalInfo {
    override fun note(): String {
        val intent = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        val tenths = intent?.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, -1) ?: -1
        val plugged = (intent?.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) ?: 0) != 0
        val temp = if (tenths > 0) "battery ${tenths / 10.0} °C" else "battery temperature unknown"
        return temp + if (plugged) ", charging" else ", on battery"
    }
}

class AndroidSharer(private val context: Context) : Sharer {
    override fun shareText(subject: String, mimeType: String, text: String) {
        val send = Intent(Intent.ACTION_SEND).apply {
            type = mimeType
            putExtra(Intent.EXTRA_SUBJECT, subject)
            putExtra(Intent.EXTRA_TEXT, text)
        }
        context.startActivity(Intent.createChooser(send, subject).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }
}

class AndroidReportSender(private val context: Context) : ReportSender {
    override fun draftEmail(to: String, subject: String, body: String) {
        val intent = Intent(Intent.ACTION_SENDTO, Uri.parse("mailto:")).apply {
            putExtra(Intent.EXTRA_EMAIL, arrayOf(to))
            putExtra(Intent.EXTRA_SUBJECT, subject)
            putExtra(Intent.EXTRA_TEXT, body)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
    }
}
