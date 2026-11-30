package com.hotaro.brik.policy

import android.annotation.SuppressLint
import android.app.admin.DevicePolicyManager
import android.app.admin.IDevicePolicyManager
import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import com.hotaro.brik.admin.BrikAdminReceiver
import com.rosan.dhizuku.api.Dhizuku
import com.rosan.dhizuku.api.DhizukuBinderWrapper
import com.topjohnwu.superuser.Shell
import org.lsposed.hiddenapibypass.HiddenApiBypass
import rikka.shizuku.Shizuku
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.BufferedReader
import java.io.InputStreamReader

enum class BridgeType {
    DEVICE_OWNER,
    DHIZUKU,
    SHIZUKU,
    ROOT,
    NONE
}

data class BridgeStatus(
    val isDeviceOwner: Boolean = false,
    val isDhizukuInstalled: Boolean = false,
    val isDhizukuGranted: Boolean = false,
    val isShizukuRunning: Boolean = false,
    val isShizukuGranted: Boolean = false,
    val isRootGranted: Boolean = false,
    val activeBridge: BridgeType = BridgeType.NONE
)

object PolicyBridgeManager {

    private val _bridgeStatus = MutableStateFlow(BridgeStatus())
    val bridgeStatus: StateFlow<BridgeStatus> = _bridgeStatus.asStateFlow()

    fun updateStatus(context: Context): BridgeStatus {
        val status = getBridgeStatus(context)
        _bridgeStatus.value = status
        return status
    }

    init {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            try {
                HiddenApiBypass.addHiddenApiExemptions("")
            } catch (e: Throwable) {
                e.printStackTrace()
            }
        }
    }

    fun getBridgeStatus(context: Context): BridgeStatus {
        val dpm = context.getSystemService(DevicePolicyManager::class.java)
        val isDeviceOwner = dpm?.isDeviceOwnerApp(context.packageName) == true

        var dhizukuInstalled = false
        var dhizukuGranted = false
        try {
            dhizukuInstalled = Dhizuku.init(context)
            dhizukuGranted = dhizukuInstalled && Dhizuku.isPermissionGranted()
        } catch (e: Throwable) {
            // Ignored
        }

        var shizukuRunning = false
        var shizukuGranted = false
        try {
            shizukuRunning = Shizuku.pingBinder()
            shizukuGranted = shizukuRunning && Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED
        } catch (e: Throwable) {
            // Ignored
        }

        var rootGranted = false
        try {
            rootGranted = Shell.isAppGrantedRoot() == true
        } catch (e: Throwable) {
            // Ignored
        }

        val active = when {
            isDeviceOwner -> BridgeType.DEVICE_OWNER
            dhizukuGranted -> BridgeType.DHIZUKU
            shizukuGranted -> BridgeType.SHIZUKU
            rootGranted -> BridgeType.ROOT
            else -> BridgeType.NONE
        }

        return BridgeStatus(
            isDeviceOwner = isDeviceOwner,
            isDhizukuInstalled = dhizukuInstalled,
            isDhizukuGranted = dhizukuGranted,
            isShizukuRunning = shizukuRunning,
            isShizukuGranted = shizukuGranted,
            isRootGranted = rootGranted,
            activeBridge = active
        )
    }

    fun clearDeviceOwner(context: Context): Result<Boolean> {
        return runCatching {
            val dpm = context.getSystemService(DevicePolicyManager::class.java)!!
            dpm.clearDeviceOwnerApp(context.packageName)
            true
        }
    }

    @SuppressLint("PrivateApi")
    fun getDhizukuDpm(context: Context): DevicePolicyManager {
        val ownerComponent = Dhizuku.getOwnerComponent()
        val pkgContext = context.createPackageContext(ownerComponent.packageName, Context.CONTEXT_IGNORE_SECURITY)
        val manager = pkgContext.getSystemService(Context.DEVICE_POLICY_SERVICE) as DevicePolicyManager
        val field = manager.javaClass.getDeclaredField("mService")
        field.isAccessible = true
        val oldInterface = field[manager] as IDevicePolicyManager
        if (oldInterface is DhizukuBinderWrapper) return manager
        val oldBinder = oldInterface.asBinder()
        val newBinder = Dhizuku.binderWrapper(oldBinder)
        val newInterface = IDevicePolicyManager.Stub.asInterface(newBinder)
        field[manager] = newInterface
        return manager
    }

    fun isPackageInstalled(pm: PackageManager, pkg: String): Boolean {
        return runCatching {
            val flags = PackageManager.MATCH_UNINSTALLED_PACKAGES
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                pm.getPackageInfo(pkg, PackageManager.PackageInfoFlags.of(flags.toLong()))
            } else {
                @Suppress("DEPRECATION")
                pm.getPackageInfo(pkg, flags)
            }
        }.isSuccess
    }

    /**
     * App Blocking: suspend or unsuspend packages.
     */
    fun suspendPackages(context: Context, packages: List<String>, suspend: Boolean): Result<Boolean> {
        val status = getBridgeStatus(context)
        val pm = context.packageManager
        val installed = packages.filter { pkg -> isPackageInstalled(pm, pkg) }
        if (installed.isEmpty()) return Result.success(true)
        return runCatching {
            when (status.activeBridge) {
                BridgeType.DEVICE_OWNER -> {
                    val dpm = context.getSystemService(DevicePolicyManager::class.java)!!
                    val dar = BrikAdminReceiver.getComponentName(context)
                    val failed = dpm.setPackagesSuspended(dar, installed.toTypedArray(), suspend)
                    failed.isEmpty()
                }
                BridgeType.DHIZUKU -> {
                    val dpm = getDhizukuDpm(context)
                    val dar = Dhizuku.getOwnerComponent()
                    val failed = dpm.setPackagesSuspended(dar, installed.toTypedArray(), suspend)
                    failed.isEmpty()
                }
                BridgeType.SHIZUKU -> {
                    // Shizuku bridge active: root fallback or inform user to activate Device Owner via Shizuku
                    for (pkg in installed) {
                        val cmd = if (suspend) "pm suspend $pkg" else "pm unsuspend $pkg"
                        executeShellCommand(cmd)
                    }
                    true
                }
                BridgeType.ROOT -> {
                    for (pkg in installed) {
                        val action = if (suspend) "suspend" else "unsuspend"
                        Shell.cmd("pm $action $pkg").exec()
                    }
                    true
                }
                BridgeType.NONE -> {
                    throw IllegalStateException("No privileged bridge active. Enable Device Owner, Dhizuku, Shizuku, or Root.")
                }
            }
        }
    }

    /**
     * App Anti-Uninstall: Block or allow uninstallation of packages.
     * Prevents bypassing suspension/blocking by uninstalling and reinstalling apps.
     */
    fun setUninstallBlocked(context: Context, packages: List<String>, blocked: Boolean): Result<Boolean> {
        val status = getBridgeStatus(context)
        return runCatching {
            when (status.activeBridge) {
                BridgeType.DEVICE_OWNER -> {
                    val dpm = context.getSystemService(DevicePolicyManager::class.java)!!
                    val dar = BrikAdminReceiver.getComponentName(context)
                    for (pkg in packages) {
                        try {
                            dpm.setUninstallBlocked(dar, pkg, blocked)
                        } catch (e: Throwable) {
                            e.printStackTrace()
                        }
                    }
                    true
                }
                BridgeType.DHIZUKU -> {
                    val dpm = getDhizukuDpm(context)
                    val dar = Dhizuku.getOwnerComponent()
                    for (pkg in packages) {
                        try {
                            dpm.setUninstallBlocked(dar, pkg, blocked)
                        } catch (e: Throwable) {
                            e.printStackTrace()
                        }
                    }
                    true
                }
                else -> {
                    false
                }
            }
        }
    }

    /**
     * Check if package uninstallation is blocked.
     */
    fun isUninstallBlocked(context: Context, packageName: String): Boolean {
        val status = getBridgeStatus(context)
        return try {
            when (status.activeBridge) {
                BridgeType.DEVICE_OWNER -> {
                    val dpm = context.getSystemService(DevicePolicyManager::class.java)!!
                    val dar = BrikAdminReceiver.getComponentName(context)
                    dpm.isUninstallBlocked(dar, packageName)
                }
                BridgeType.DHIZUKU -> {
                    val dpm = getDhizukuDpm(context)
                    val dar = Dhizuku.getOwnerComponent()
                    dpm.isUninstallBlocked(dar, packageName)
                }
                else -> false
            }
        } catch (e: Throwable) {
            false
        }
    }

    /**
     * App Hiding: hide or unhide package completely.
     * Includes dual-lock: suspends and protects package against uninstall so it
     * cannot be unhidden or enabled from phone Settings.
     */
    fun setApplicationHidden(context: Context, packageName: String, hidden: Boolean): Result<Boolean> {
        val status = getBridgeStatus(context)
        val res = runCatching {
            when (status.activeBridge) {
                BridgeType.DEVICE_OWNER -> {
                    val dpm = context.getSystemService(DevicePolicyManager::class.java)!!
                    val dar = BrikAdminReceiver.getComponentName(context)
                    if (hidden) {
                        try {
                            dpm.setPackagesSuspended(dar, arrayOf(packageName), true)
                        } catch (e: Throwable) {
                            e.printStackTrace()
                        }
                        // Cycle unhide -> hide to force PackageManagerService to trigger PACKAGE_REMOVED broadcast
                        try {
                            dpm.setApplicationHidden(dar, packageName, false)
                        } catch (_: Throwable) {}
                        val hideSuccess = dpm.setApplicationHidden(dar, packageName, true)
                        android.util.Log.d("BrikPolicy", "setApplicationHidden (DO): pkg=$packageName hidden=true success=$hideSuccess")
                        hideSuccess
                    } else {
                        val unhideSuccess = dpm.setApplicationHidden(dar, packageName, false)
                        try {
                            dpm.setPackagesSuspended(dar, arrayOf(packageName), false)
                        } catch (e: Throwable) {
                            e.printStackTrace()
                        }
                        android.util.Log.d("BrikPolicy", "setApplicationHidden (DO): pkg=$packageName hidden=false success=$unhideSuccess")
                        unhideSuccess
                    }
                }
                BridgeType.DHIZUKU -> {
                    val dpm = getDhizukuDpm(context)
                    val dar = Dhizuku.getOwnerComponent()
                    if (hidden) {
                        try {
                            dpm.setPackagesSuspended(dar, arrayOf(packageName), true)
                        } catch (e: Throwable) {
                            e.printStackTrace()
                        }
                        // Cycle unhide -> hide to force PackageManagerService to trigger PACKAGE_REMOVED broadcast
                        try {
                            dpm.setApplicationHidden(dar, packageName, false)
                        } catch (_: Throwable) {}
                        val hideSuccess = dpm.setApplicationHidden(dar, packageName, true)
                        android.util.Log.d("BrikPolicy", "setApplicationHidden (Dhizuku): pkg=$packageName hidden=true success=$hideSuccess")
                        hideSuccess
                    } else {
                        val unhideSuccess = dpm.setApplicationHidden(dar, packageName, false)
                        try {
                            dpm.setPackagesSuspended(dar, arrayOf(packageName), false)
                        } catch (e: Throwable) {
                            e.printStackTrace()
                        }
                        android.util.Log.d("BrikPolicy", "setApplicationHidden (Dhizuku): pkg=$packageName hidden=false success=$unhideSuccess")
                        unhideSuccess
                    }
                }
                BridgeType.SHIZUKU -> {
                    val action = if (hidden) "hide" else "unhide"
                    val suspAction = if (hidden) "suspend" else "unsuspend"
                    if (hidden) {
                        executeShellCommand("pm $suspAction $packageName")
                        executeShellCommand("pm unhide $packageName")
                        executeShellCommand("pm $action $packageName")
                    } else {
                        executeShellCommand("pm $action $packageName")
                        executeShellCommand("pm $suspAction $packageName")
                    }
                    true
                }
                BridgeType.ROOT -> {
                    val action = if (hidden) "hide" else "unhide"
                    val suspAction = if (hidden) "suspend" else "unsuspend"
                    if (hidden) {
                        Shell.cmd("pm $suspAction $packageName").exec()
                        Shell.cmd("pm unhide $packageName").exec()
                        Shell.cmd("pm $action $packageName").exec().isSuccess
                    } else {
                        Shell.cmd("pm $action $packageName").exec()
                        Shell.cmd("pm $suspAction $packageName").exec().isSuccess
                    }
                }
                BridgeType.NONE -> {
                    throw IllegalStateException("No privileged bridge active. Enable Device Owner, Dhizuku, Shizuku, or Root.")
                }
            }
        }
        if (res.isSuccess) {
            setUninstallBlocked(context, listOf(packageName), hidden)
        }
        return res
    }

    /**
     * App Hiding: hide or unhide a list of packages.
     */
    fun setPackagesHidden(context: Context, packageNames: List<String>, hidden: Boolean): Result<Boolean> {
        val pm = context.packageManager
        val installed = packageNames.filter { pkg -> isPackageInstalled(pm, pkg) }
        android.util.Log.d("BrikPolicy", "setPackagesHidden: hidden=$hidden, targets=$packageNames, installed=$installed")
        for (pkg in installed) {
            try {
                setApplicationHidden(context, pkg, hidden)
            } catch (e: Throwable) {
                e.printStackTrace()
            }
        }
        if (!hidden && installed.isNotEmpty()) {
            suspendPackages(context, installed, false)
            setUninstallBlocked(context, installed, false)
        }
        return Result.success(true)
    }

    /**
     * Check if package is hidden
     */
    fun isApplicationHidden(context: Context, packageName: String): Boolean {
        val status = getBridgeStatus(context)
        return try {
            when (status.activeBridge) {
                BridgeType.DEVICE_OWNER -> {
                    val dpm = context.getSystemService(DevicePolicyManager::class.java)!!
                    val dar = BrikAdminReceiver.getComponentName(context)
                    dpm.isApplicationHidden(dar, packageName)
                }
                BridgeType.DHIZUKU -> {
                    val dpm = getDhizukuDpm(context)
                    val dar = Dhizuku.getOwnerComponent()
                    dpm.isApplicationHidden(dar, packageName)
                }
                else -> false
            }
        } catch (e: Throwable) {
            false
        }
    }

    /**
     * Lock / Kiosk Mode: Set packages permitted to run in Lock Task Mode.
     */
    fun setLockTaskPackages(context: Context, packages: List<String>): Result<Boolean> {
        val status = getBridgeStatus(context)
        return runCatching {
            val defaultDialer = (context.getSystemService(Context.TELECOM_SERVICE) as? android.telecom.TelecomManager)?.defaultDialerPackage
            val systemPackages = listOfNotNull(
                context.packageName,
                "com.android.settings",
                defaultDialer,
                "com.google.android.dialer",
                "com.android.dialer",
                "com.android.phone",
                "com.android.server.telecom",
                "com.android.incallui",
                "com.samsung.android.dialer",
                "com.samsung.android.incallui",
                "com.samsung.android.app.telephonyui",
                "com.miui.telephony",
                "com.miui.phone",
                "com.qti.phone"
            )
            val fullPackages = (packages + systemPackages).distinct().toTypedArray()

            when (status.activeBridge) {
                BridgeType.DEVICE_OWNER -> {
                    val dpm = context.getSystemService(DevicePolicyManager::class.java)!!
                    val dar = BrikAdminReceiver.getComponentName(context)
                    dpm.setLockTaskPackages(dar, fullPackages)
                    true
                }
                BridgeType.DHIZUKU -> {
                    val dpm = getDhizukuDpm(context)
                    val dar = Dhizuku.getOwnerComponent()
                    dpm.setLockTaskPackages(dar, fullPackages)
                    true
                }
                else -> {
                    throw IllegalStateException("Lock Task / Kiosk configuration requires Device Owner or Dhizuku.")
                }
            }
        }
    }

    /**
     * Configure whether lock task mode allows system navigation gestures and panels or blocks them.
     */
    fun setLockTaskFeatures(
        context: Context,
        disableSystemGestures: Boolean,
        lockdownNotificationShade: Boolean = false
    ): Result<Boolean> {
        val status = getBridgeStatus(context)
        var flags = DevicePolicyManager.LOCK_TASK_FEATURE_NONE
        if (!disableSystemGestures) {
            flags = flags or
                DevicePolicyManager.LOCK_TASK_FEATURE_HOME or
                DevicePolicyManager.LOCK_TASK_FEATURE_OVERVIEW
        }
        if (!lockdownNotificationShade) {
            // Only enable SYSTEM_INFO so the status bar is visible without forcing LOCK_TASK_FEATURE_HOME (which enables the bottom home gesture).
            flags = flags or DevicePolicyManager.LOCK_TASK_FEATURE_SYSTEM_INFO
        }
        return runCatching {
            when (status.activeBridge) {
                BridgeType.DEVICE_OWNER -> {
                    val dpm = context.getSystemService(DevicePolicyManager::class.java)!!
                    val dar = BrikAdminReceiver.getComponentName(context)
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                        dpm.setLockTaskFeatures(dar, flags)
                    }
                    true
                }
                BridgeType.DHIZUKU -> {
                    val dpm = getDhizukuDpm(context)
                    val dar = Dhizuku.getOwnerComponent()
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                        dpm.setLockTaskFeatures(dar, flags)
                    }
                    true
                }
                else -> false
            }
        }
    }

    fun getLockTaskPackages(context: Context): List<String> {
        val status = getBridgeStatus(context)
        return try {
            when (status.activeBridge) {
                BridgeType.DEVICE_OWNER -> {
                    val dpm = context.getSystemService(DevicePolicyManager::class.java)!!
                    val dar = BrikAdminReceiver.getComponentName(context)
                    dpm.getLockTaskPackages(dar).toList()
                }
                BridgeType.DHIZUKU -> {
                    val dpm = getDhizukuDpm(context)
                    val dar = Dhizuku.getOwnerComponent()
                    dpm.getLockTaskPackages(dar).toList()
                }
                else -> emptyList()
            }
        } catch (e: Throwable) {
            emptyList()
        }
    }

    fun isLockTaskPermitted(context: Context, packageName: String): Boolean {
        val dpm = context.getSystemService(DevicePolicyManager::class.java)
        return dpm?.isLockTaskPermitted(packageName) == true
    }

    private fun executeShellCommand(command: String): Boolean {
        return try {
            if (Shell.isAppGrantedRoot() == true) {
                Shell.cmd(command).exec().isSuccess
            } else {
                false
            }
        } catch (e: Throwable) {
            e.printStackTrace()
            false
        }
    }
}
