@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.akash.pocketmind.platform

import com.akash.pocketmind.coremodel.Platform
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.alloc
import kotlinx.cinterop.allocArray
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.ptr
import kotlinx.cinterop.reinterpret
import kotlinx.cinterop.sizeOf
import kotlinx.cinterop.toKString
import kotlinx.cinterop.value
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import platform.Foundation.NSApplicationSupportDirectory
import platform.Foundation.NSBundle
import platform.Foundation.NSFileManager
import platform.Foundation.NSNotificationCenter
import platform.Foundation.NSNumber
import platform.Foundation.NSOperationQueue
import platform.Foundation.NSProcessInfo
import platform.Foundation.NSProcessInfoThermalState
import platform.Foundation.NSURL
import platform.Foundation.NSURLIsExcludedFromBackupKey
import platform.Foundation.NSURLVolumeAvailableCapacityForImportantUsageKey
import platform.Foundation.NSUserDomainMask
import platform.Network.nw_path_get_status
import platform.Network.nw_path_is_expensive
import platform.Network.nw_path_monitor_cancel
import platform.Network.nw_path_monitor_create
import platform.Network.nw_path_monitor_set_queue
import platform.Network.nw_path_monitor_set_update_handler
import platform.Network.nw_path_monitor_start
import platform.Network.nw_path_status_satisfied
import platform.UIKit.UIActivityViewController
import platform.UIKit.UIApplication
import platform.UIKit.UIApplicationDidReceiveMemoryWarningNotification
import platform.UIKit.UIDevice
import platform.UIKit.UIWindow
import platform.darwin.KERN_SUCCESS
import platform.darwin.TASK_VM_INFO
import platform.darwin.dispatch_get_main_queue
import platform.darwin.integer_tVar
import platform.darwin.mach_msg_type_number_tVar
import platform.darwin.mach_task_self_
import platform.darwin.task_info
import platform.darwin.task_vm_info_data_t
import platform.posix.size_tVar
import platform.darwin.sysctlbyname
import platform.Foundation.thermalState
import platform.Foundation.NSString
import platform.Foundation.NSCharacterSet
import platform.Foundation.URLQueryAllowedCharacterSet
import platform.Foundation.stringByAddingPercentEncodingWithAllowedCharacters

/** Application Support (not Documents: nothing here is user-visible in the Files app). */
class IosAppPaths : AppPaths {
    override val filesDir: String = run {
        val fm = NSFileManager.defaultManager
        val url = fm.URLsForDirectory(NSApplicationSupportDirectory, NSUserDomainMask).first() as NSURL
        val path = url.path!! + "/PocketMind"
        fm.createDirectoryAtPath(path, withIntermediateDirectories = true, attributes = null, error = null)
        path
    }
    override val databasePath: String = "$filesDir/pocketmind.db"

    /** Model files are large and re-downloadable: keep them out of iCloud backups (design §7). */
    fun excludeFromBackup(path: String) {
        NSURL.fileURLWithPath(path).setResourceValue(true, forKey = NSURLIsExcludedFromBackupKey, error = null)
    }
}

class IosStorageInfo : StorageInfo {
    override fun availableBytes(path: String): Long {
        var dir = path
        while (!NSFileManager.defaultManager.fileExistsAtPath(dir) && dir.contains('/')) dir = dir.substringBeforeLast('/')
        val values = NSURL.fileURLWithPath(dir).resourceValuesForKeys(listOf(NSURLVolumeAvailableCapacityForImportantUsageKey), null)
        return (values?.get(NSURLVolumeAvailableCapacityForImportantUsageKey) as? NSNumber)?.longLongValue ?: 0L
    }
}

@OptIn(ExperimentalForeignApi::class)
class IosMemoryInfo : MemoryInfo {
    override fun totalRamMb(): Int = (NSProcessInfo.processInfo.physicalMemory / (1024u * 1024u)).toInt()

    /**
     * iOS kills apps above a per-device limit (jetsam). os_proc_available_memory() is not exposed
     * to Kotlin/Native, so estimate the headroom as limit-ish (60% of RAM) minus our footprint.
     * Swap for os_proc_available_memory via a tiny Swift helper if measurements show this is off.
     */
    override fun availableMb(): Int {
        val budget = totalRamMb() * 6 / 10
        return (budget - IosMemorySampler().currentMb()).coerceAtLeast(0)
    }
}

class IosMemoryPressureMonitor : MemoryPressureMonitor {
    override val events: Flow<Unit> = callbackFlow {
        val observer = NSNotificationCenter.defaultCenter.addObserverForName(
            UIApplicationDidReceiveMemoryWarningNotification, null, NSOperationQueue.mainQueue,
        ) { _ -> trySend(Unit) }
        awaitClose { NSNotificationCenter.defaultCenter.removeObserver(observer) }
    }
}

/** phys_footprint from task_info(TASK_VM_INFO): the number jetsam uses. */
@OptIn(ExperimentalForeignApi::class)
class IosMemorySampler : MemorySampler {
    override val metricName = "peak footprint, sampled"
    override fun currentMb(): Int = memScoped {
        val info = alloc<task_vm_info_data_t>()
        val count = alloc<mach_msg_type_number_tVar>()
        count.value = (sizeOf<task_vm_info_data_t>() / sizeOf<integer_tVar>()).toUInt()
        val kr = task_info(mach_task_self_, TASK_VM_INFO.toUInt(), info.ptr.reinterpret(), count.ptr)
        if (kr != KERN_SUCCESS) 0 else (info.phys_footprint / (1024u * 1024u)).toInt()
    }
}

@OptIn(ExperimentalForeignApi::class)
class IosConnectivityMonitor : ConnectivityMonitor {
    override val isUnmetered: Flow<Boolean> = callbackFlow {
        val monitor = nw_path_monitor_create()
        nw_path_monitor_set_update_handler(monitor) { path ->
            trySend(nw_path_get_status(path) == nw_path_status_satisfied && !nw_path_is_expensive(path))
        }
        nw_path_monitor_set_queue(monitor, dispatch_get_main_queue())
        nw_path_monitor_start(monitor)
        awaitClose { nw_path_monitor_cancel(monitor) }
    }.distinctUntilChanged()
}

@OptIn(ExperimentalForeignApi::class)
class IosDeviceInfo(private val memory: MemoryInfo) : DeviceInfo {
    override fun describe(): DeviceDescription {
        val machine = memScoped {
            val size = alloc<size_tVar>()
            sysctlbyname("hw.machine", null, size.ptr, null, 0u)
            val buf = allocArray<kotlinx.cinterop.ByteVar>(size.value.toInt())
            sysctlbyname("hw.machine", buf, size.ptr, null, 0u)
            buf.toKString()
        }
        val version = NSBundle.mainBundle.objectForInfoDictionaryKey("CFBundleShortVersionString") as? String ?: "?"
        return DeviceDescription(
            platform = Platform.IOS,
            model = machine, // e.g. "iPhone15,2"
            chip = machine,
            osVersion = "${UIDevice.currentDevice.systemName} ${UIDevice.currentDevice.systemVersion}",
            totalRamMb = memory.totalRamMb(),
            appVersion = version,
        )
    }
}

class IosThermalInfo : ThermalInfo {
    override fun note(): String = "thermal state " + when (NSProcessInfo.processInfo.thermalState) {
        NSProcessInfoThermalState.NSProcessInfoThermalStateNominal -> "nominal"
        NSProcessInfoThermalState.NSProcessInfoThermalStateFair -> "fair"
        NSProcessInfoThermalState.NSProcessInfoThermalStateSerious -> "serious"
        NSProcessInfoThermalState.NSProcessInfoThermalStateCritical -> "critical"
        else -> "unknown"
    }
}

private fun topViewController() = (UIApplication.sharedApplication.keyWindow ?: UIApplication.sharedApplication.windows.firstOrNull() as? UIWindow)
    ?.rootViewController?.let { var vc = it; while (vc.presentedViewController != null) vc = vc.presentedViewController!!; vc }

class IosSharer : Sharer {
    override fun shareText(subject: String, mimeType: String, text: String) {
        val controller = UIActivityViewController(listOf(text), null)
        topViewController()?.presentViewController(controller, animated = true, completion = null)
    }
}

class IosReportSender : ReportSender {
    override fun draftEmail(to: String, subject: String, body: String) {
        @Suppress("CAST_NEVER_SUCCEEDS")
        fun enc(s: String) = (s as NSString).stringByAddingPercentEncodingWithAllowedCharacters(NSCharacterSet.URLQueryAllowedCharacterSet) ?: ""
        val url = NSURL.URLWithString("mailto:$to?subject=${enc(subject)}&body=${enc(body)}") ?: return
        UIApplication.sharedApplication.openURL(url, options = emptyMap<Any?, Any>(), completionHandler = null)
    }
}
