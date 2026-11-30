package com.hotaro.brik.data.repository

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import android.util.Log
import com.hotaro.brik.data.model.ActiveTimeBlockState
import com.hotaro.brik.data.model.AutomatedRoutine
import com.hotaro.brik.data.model.FocusMode
import com.hotaro.brik.data.model.KeyType
import com.hotaro.brik.data.model.TimeBlockType
import com.hotaro.brik.policy.DnsManager
import com.hotaro.brik.policy.DnsMode
import com.hotaro.brik.policy.PolicyBridgeManager
import com.hotaro.brik.receiver.TimeBlockAlarmReceiver
import com.hotaro.brik.service.TimeBlockService
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.util.Calendar


class TimeBlockRepository(private val context: Context) {
    private val prefs = context.getSharedPreferences("brik_time_block_pref", Context.MODE_PRIVATE)

    private val bagRepository = BagRepository(context)
    private val keyRepository = KeyRepository(context)

    val focusModes: StateFlow<List<FocusMode>> get() = _focusModes.asStateFlow()
    val routines: StateFlow<List<AutomatedRoutine>> get() = _routines.asStateFlow()
    val activeSession: StateFlow<ActiveTimeBlockState?> get() = _activeSession.asStateFlow()

    companion object {
        private val json = Json { ignoreUnknownKeys = true }

        private val _focusModes = MutableStateFlow<List<FocusMode>>(emptyList())
        val focusModes: StateFlow<List<FocusMode>> = _focusModes.asStateFlow()

        private val _routines = MutableStateFlow<List<AutomatedRoutine>>(emptyList())
        val routines: StateFlow<List<AutomatedRoutine>> = _routines.asStateFlow()

        private val _activeSession = MutableStateFlow<ActiveTimeBlockState?>(null)
        val activeSession: StateFlow<ActiveTimeBlockState?> = _activeSession.asStateFlow()

        @Volatile
        private var isLoaded = false

        @Volatile
        private var instance: TimeBlockRepository? = null

        fun getInstance(context: Context): TimeBlockRepository {
            return instance ?: synchronized(this) {
                instance ?: TimeBlockRepository(context.applicationContext).also { instance = it }
            }
        }
    }

    init {
        if (!isLoaded) {
            synchronized(TimeBlockRepository::class.java) {
                if (!isLoaded) {
                    loadData()
                    isLoaded = true
                }
            }
        }
    }

    private fun loadData() {
        // Load Focus Modes
        val serializedModes = prefs.getString("saved_focus_modes", null)
        if (!serializedModes.isNullOrBlank()) {
            try {
                val list = json.decodeFromString<List<FocusMode>>(serializedModes)
                // Filter out any uncustomized prebuilt templates
                val customModes = list.filterNot {
                    it.targetBagIds.isEmpty() && it.targetPackageNames.isEmpty() && it.keySecret.isNullOrBlank() && !it.isRunning &&
                        (it.name == "Deep Work" || it.name == "Study" || it.name == "Sleeping" || it.name == "Family Time")
                }
                _focusModes.value = customModes
                if (customModes.size != list.size) {
                    persistFocusModes(customModes)
                }
            } catch (e: Exception) {
                e.printStackTrace()
                _focusModes.value = emptyList()
            }
        } else {
            _focusModes.value = emptyList()
        }

        // Load Routines
        val serializedRoutines = prefs.getString("saved_routines", null)
        if (!serializedRoutines.isNullOrBlank()) {
            try {
                _routines.value = json.decodeFromString(serializedRoutines)
            } catch (e: Exception) {
                e.printStackTrace()
                _routines.value = emptyList()
            }
        } else {
            _routines.value = emptyList()
        }

        _focusModes.value.forEach { mode ->
            if (!mode.keySecret.isNullOrBlank()) {
                keyRepository.registerSystemKeyIfMissing(
                    id = "focus_mode_${mode.id}",
                    name = "Focus: ${mode.name}",
                    keyType = mode.keyType,
                    secretHash = com.hotaro.brik.util.QrUtils.sha256(mode.keySecret),
                    qrToken = if (mode.keyType == KeyType.QR_CODE) mode.keySecret else null
                )
            }
        }
        _routines.value.forEach { routine ->
            if (!routine.keySecret.isNullOrBlank()) {
                keyRepository.registerSystemKeyIfMissing(
                    id = "routine_${routine.id}",
                    name = "Routine: ${routine.name}",
                    keyType = routine.keyType,
                    secretHash = com.hotaro.brik.util.QrUtils.sha256(routine.keySecret),
                    qrToken = if (routine.keyType == KeyType.QR_CODE) routine.keySecret else null
                )
            }
        }

        syncActiveBlocks(context)
    }

    fun updateFocusModeKey(id: String, keyType: KeyType, newSecret: String) {
        val mode = _focusModes.value.find { it.id == id } ?: return
        val updated = mode.copy(keyType = keyType, keySecret = newSecret)
        saveFocusMode(updated)
    }

    fun clearFocusModeKey(id: String) {
        val mode = _focusModes.value.find { it.id == id } ?: return
        val updated = mode.copy(keySecret = null)
        val existingIndex = _focusModes.value.indexOfFirst { it.id == id }
        val list = if (existingIndex >= 0) {
            _focusModes.value.toMutableList().apply { set(existingIndex, updated) }
        } else {
            _focusModes.value + updated
        }
        persistFocusModes(list)
        keyRepository.removeSystemSecurityKey("focus_mode_$id")
    }

    fun updateRoutineKey(id: String, keyType: KeyType, newSecret: String) {
        val routine = _routines.value.find { it.id == id } ?: return
        val updated = routine.copy(keyType = keyType, keySecret = newSecret)
        saveRoutine(updated)
    }

    fun clearRoutineKey(id: String) {
        val routine = _routines.value.find { it.id == id } ?: return
        val updated = routine.copy(keySecret = null)
        val existingIndex = _routines.value.indexOfFirst { it.id == id }
        val list = if (existingIndex >= 0) {
            _routines.value.toMutableList().apply { set(existingIndex, updated) }
        } else {
            _routines.value + updated
        }
        persistRoutines(list)
        keyRepository.removeSystemSecurityKey("routine_$id")
    }

    fun saveFocusMode(mode: FocusMode): FocusMode {
        val existingIndex = _focusModes.value.indexOfFirst { it.id == mode.id }
        val updated = if (existingIndex >= 0) {
            _focusModes.value.toMutableList().apply { set(existingIndex, mode) }
        } else {
            _focusModes.value + mode
        }
        persistFocusModes(updated)
        if (!mode.keySecret.isNullOrBlank()) {
            keyRepository.setSystemSecurityKey(
                id = "focus_mode_${mode.id}",
                name = "Focus: ${mode.name}",
                keyType = mode.keyType,
                secret = mode.keySecret
            )
        } else {
            keyRepository.removeSystemSecurityKey("focus_mode_${mode.id}")
        }
        return mode
    }

    fun deleteFocusMode(id: String, secretProvided: String?, onResult: (Boolean, String?) -> Unit) {
        val mode = _focusModes.value.find { it.id == id } ?: return onResult(false, "Focus Mode not found")
        if (mode.isRunning) {
            // Require key to abort and delete
            if (!validateSecret(mode.keyType, mode.keySecret, secretProvided)) {
                return onResult(false, "Invalid key secret. Key required to delete active mode.")
            }
            stopFocusMode(id, secretProvided ?: "", onResult)
        }
        val updated = _focusModes.value.filterNot { it.id == id }
        persistFocusModes(updated)
        keyRepository.removeSystemSecurityKey("focus_mode_$id")
        onResult(true, null)
    }

    fun startFocusMode(id: String, durationMinutes: Int, onResult: (Boolean, String?) -> Unit) {
        val mode = _focusModes.value.find { it.id == id } ?: return onResult(false, "Focus Mode not found")
        val now = System.currentTimeMillis()
        val endsAt = now + (durationMinutes * 60 * 1000L)

        val updatedMode = mode.copy(
            isRunning = true,
            sessionStartedAt = now,
            sessionEndsAt = endsAt
        )
        saveFocusMode(updatedMode)
        syncActiveBlocks(context)
        onResult(true, null)
    }

    fun stopFocusMode(id: String, secretProvided: String, onResult: (Boolean, String?) -> Unit) {
        val mode = _focusModes.value.find { it.id == id } ?: return onResult(false, "Focus Mode not found")
        if (!mode.isRunning) return onResult(true, null)

        if (!validateSecret(mode.keyType, mode.keySecret, secretProvided)) {
            return onResult(false, "Incorrect key. Valid key is required to stop session.")
        }

        val updatedMode = mode.copy(
            isRunning = false,
            sessionStartedAt = null,
            sessionEndsAt = null
        )
        saveFocusMode(updatedMode)
        syncActiveBlocks(context)
        onResult(true, null)
    }

    fun isRoutineWithinTime(routine: AutomatedRoutine, calendar: Calendar = Calendar.getInstance()): Boolean {
        val currentDay = calendar.get(Calendar.DAY_OF_WEEK)
        if (!routine.daysOfWeek.contains(currentDay)) return false

        val currentHour = calendar.get(Calendar.HOUR_OF_DAY)
        val currentMinute = calendar.get(Calendar.MINUTE)
        val currentDayMinutes = currentHour * 60 + currentMinute

        val startMins = routine.startHour * 60 + routine.startMinute
        val endMins = routine.endHour * 60 + routine.endMinute
        return if (startMins <= endMins) {
            currentDayMinutes in startMins until endMins
        } else {
            currentDayMinutes >= startMins || currentDayMinutes < endMins
        }
    }

    fun isRoutineActive(routine: AutomatedRoutine, calendar: Calendar = Calendar.getInstance()): Boolean {
        if (!routine.isEnabled) return false
        val isWithinTime = isRoutineWithinTime(routine, calendar)
        if (!isWithinTime) return false

        val currentHour = calendar.get(Calendar.HOUR_OF_DAY)
        val currentMinute = calendar.get(Calendar.MINUTE)
        val currentDayMinutes = currentHour * 60 + currentMinute

        val isBreakActive = routine.breaks.any { b ->
            if (!b.isEnabled) return@any false
            val bStart = b.startHour * 60 + b.startMinute
            val bEnd = b.endHour * 60 + b.endMinute
            if (bStart <= bEnd) {
                currentDayMinutes in bStart until bEnd
            } else {
                currentDayMinutes >= bStart || currentDayMinutes < bEnd
            }
        }
        return !isBreakActive
    }

    fun saveRoutine(routine: AutomatedRoutine): AutomatedRoutine {
        val sanitizedRoutine = if (routine.isEnabled || !isRoutineWithinTime(routine)) {
            routine.copy(pausedAtMillis = null)
        } else {
            routine
        }
        val existingIndex = _routines.value.indexOfFirst { it.id == sanitizedRoutine.id }
        val updated = if (existingIndex >= 0) {
            _routines.value.toMutableList().apply { set(existingIndex, sanitizedRoutine) }
        } else {
            _routines.value + sanitizedRoutine
        }
        persistRoutines(updated)
        syncActiveBlocks(context)
        if (!sanitizedRoutine.keySecret.isNullOrBlank()) {
            keyRepository.setSystemSecurityKey(
                id = "routine_${sanitizedRoutine.id}",
                name = "Routine: ${sanitizedRoutine.name}",
                keyType = sanitizedRoutine.keyType,
                secret = sanitizedRoutine.keySecret
            )
        } else {
            keyRepository.removeSystemSecurityKey("routine_${sanitizedRoutine.id}")
        }
        return sanitizedRoutine
    }

    fun deleteRoutine(id: String, secretProvided: String?, onResult: (Boolean, String?) -> Unit) {
        val routine = _routines.value.find { it.id == id } ?: return onResult(false, "Routine not found")
        if (routine.isEnabled || routine.isActiveNow) {
            if (!validateSecret(routine.keyType, routine.keySecret, secretProvided)) {
                return onResult(false, "Key required to delete routine.")
            }
        }
        val updated = _routines.value.filterNot { it.id == id }
        persistRoutines(updated)
        syncActiveBlocks(context)
        keyRepository.removeSystemSecurityKey("routine_$id")
        onResult(true, null)
    }

    fun toggleRoutine(id: String, secretProvided: String?, onResult: (Boolean, String?) -> Unit) {
        val routine = _routines.value.find { it.id == id } ?: return onResult(false, "Routine not found")
        // "all routines must require their key to disable/activate"
        if (!validateSecret(routine.keyType, routine.keySecret, secretProvided)) {
            return onResult(false, "Key required to change routine status.")
        }

        val willBeEnabled = !routine.isEnabled
        val now = System.currentTimeMillis()
        val pausedAt = if (!willBeEnabled && isRoutineWithinTime(routine)) {
            now
        } else {
            null
        }

        val updated = routine.copy(
            isEnabled = willBeEnabled,
            pausedAtMillis = pausedAt,
            isActiveNow = false
        )

        if (!willBeEnabled) {
            val targetPackages = resolvePackages(routine.targetBagIds, routine.targetPackageNames)
            PolicyBridgeManager.setPackagesHidden(context, targetPackages, false)
            PolicyBridgeManager.suspendPackages(context, targetPackages, false)
            PolicyBridgeManager.setUninstallBlocked(context, targetPackages, false)
        }

        saveRoutine(updated)
        onResult(true, null)
    }

    private fun validateSecret(keyType: KeyType, storedSecret: String?, providedSecret: String?): Boolean {
        if (storedSecret.isNullOrBlank()) return true // No key configured
        if (providedSecret == null) return false
        return storedSecret.trim() == providedSecret.trim()
    }

    /**
     * Synchronizes all active focus modes and scheduled routines:
     * - Evaluates time windows
     * - Suspends/unsuspends packages
     * - Applies or clears DNS
     * - Starts or stops Foreground Service notification
     * - Schedules upcoming AlarmManager triggers
     */
    fun syncActiveBlocks(context: Context) {
        kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.SupervisorJob() + kotlinx.coroutines.Dispatchers.IO).launch {
            syncActiveBlocksInternal(context, isSuspendExecution = false)
        }
    }

    suspend fun syncActiveBlocksInternal(context: Context, isSuspendExecution: Boolean = true) {
        val now = System.currentTimeMillis()
        val calendar = Calendar.getInstance()
        val currentDay = calendar.get(Calendar.DAY_OF_WEEK) // 1=Sun .. 7=Sat
        val currentHour = calendar.get(Calendar.HOUR_OF_DAY)
        val currentMinute = calendar.get(Calendar.MINUTE)
        val currentDayMinutes = currentHour * 60 + currentMinute

        // 1. Evaluate Running Focus Modes
        var activeFocusMode: FocusMode? = null
        val updatedModes = _focusModes.value.map { mode ->
            if (mode.isRunning) {
                if (mode.sessionEndsAt != null && now >= mode.sessionEndsAt) {
                    // Session expired naturally
                    mode.copy(isRunning = false, sessionStartedAt = null, sessionEndsAt = null)
                } else {
                    activeFocusMode = mode
                    mode
                }
            } else {
                mode
            }
        }
        if (updatedModes != _focusModes.value) {
            persistFocusModes(updatedModes)
        }

        // 2. Evaluate Enabled Routines & Auto-Start Timers
        val routinesWithTimerProcessed = _routines.value.map { routine ->
            if (!routine.isEnabled && routine.pausedAtMillis != null) {
                val withinTime = isRoutineWithinTime(routine, calendar)
                if (!withinTime) {
                    // Schedule window ended while paused; clear pause
                    routine.copy(pausedAtMillis = null)
                } else if (routine.autoStartTimerMinutes > 0) {
                    val expireTime = routine.pausedAtMillis + (routine.autoStartTimerMinutes * 60 * 1000L)
                    if (now >= expireTime) {
                        // Timer expired while routine schedule is still active -> Auto-start!
                        routine.copy(isEnabled = true, pausedAtMillis = null)
                    } else {
                        routine
                    }
                } else {
                    routine
                }
            } else {
                routine
            }
        }

        var activeRoutine: AutomatedRoutine? = null
        val updatedRoutines = routinesWithTimerProcessed.map { routine ->
            if (routine.isEnabled && routine.daysOfWeek.contains(currentDay)) {
                val startMins = routine.startHour * 60 + routine.startMinute
                val endMins = routine.endHour * 60 + routine.endMinute
                val isWithinTime = if (startMins <= endMins) {
                    currentDayMinutes in startMins until endMins
                } else {
                    // Overnights (e.g. 22:00 to 06:00)
                    currentDayMinutes >= startMins || currentDayMinutes < endMins
                }

                // Check if current time falls into any scheduled break
                val isBreakActive = isWithinTime && routine.breaks.any { b ->
                    if (!b.isEnabled) return@any false
                    val bStart = b.startHour * 60 + b.startMinute
                    val bEnd = b.endHour * 60 + b.endMinute
                    if (bStart <= bEnd) {
                        currentDayMinutes in bStart until bEnd
                    } else {
                        currentDayMinutes >= bStart || currentDayMinutes < bEnd
                    }
                }

                val shouldEnforceRoutine = isWithinTime && !isBreakActive
                if (shouldEnforceRoutine && activeRoutine == null) {
                    activeRoutine = routine
                }
                routine.copy(isActiveNow = shouldEnforceRoutine)
            } else {
                routine.copy(isActiveNow = false)
            }
        }
        if (updatedRoutines != _routines.value) {
            persistRoutines(updatedRoutines)
        }

        // 3. Collect packages to suspend vs hide
        val allBags = bagRepository.bags.value
        val bagsById = allBags.associateBy { it.id }

        val packagesToSuspend = mutableSetOf<String>()
        val packagesToHide = mutableSetOf<String>()
        var needDnsBlocking = false
        var dnsHostToUse: String? = null

        // From manual active locks
        keyRepository.activeLocks.value.forEach { lock ->
            val bag = bagsById[lock.bagId]
            if (lock.actionType == com.hotaro.brik.data.model.BagAction.HIDE || bag?.actionType == com.hotaro.brik.data.model.BagAction.HIDE) {
                packagesToHide.addAll(lock.packageNames)
            } else {
                packagesToSuspend.addAll(lock.packageNames)
            }
        }

        // From active Focus Mode
        activeFocusMode?.let { mode ->
            val explicitPackages = mode.targetPackageNames
            if (mode.hideAppsInsteadOfSuspend) {
                packagesToHide.addAll(resolvePackages(mode.targetBagIds, explicitPackages))
            } else {
                mode.targetBagIds.forEach { bagId ->
                    val bag = bagsById[bagId]
                    if (bag != null) {
                        if (bag.actionType == com.hotaro.brik.data.model.BagAction.HIDE) {
                            packagesToHide.addAll(bag.packageNames)
                        } else {
                            packagesToSuspend.addAll(bag.packageNames)
                        }
                    }
                }
                packagesToSuspend.addAll(explicitPackages)
            }
            if (mode.enableDnsBlocking) {
                needDnsBlocking = true
                dnsHostToUse = mode.dnsHost
            }
        }

        // From active Routines (evaluate all active routines)
        val activeRoutines = updatedRoutines.filter { it.isActiveNow }
        activeRoutines.forEach { routine ->
            val explicitPackages = routine.targetPackageNames
            if (routine.hideAppsInsteadOfSuspend) {
                packagesToHide.addAll(resolvePackages(routine.targetBagIds, explicitPackages))
            } else {
                routine.targetBagIds.forEach { bagId ->
                    val bag = bagsById[bagId]
                    if (bag != null) {
                        if (bag.actionType == com.hotaro.brik.data.model.BagAction.HIDE) {
                            packagesToHide.addAll(bag.packageNames)
                        } else {
                            packagesToSuspend.addAll(bag.packageNames)
                        }
                    }
                }
                packagesToSuspend.addAll(explicitPackages)
            }
            if (routine.enableDnsBlocking) {
                needDnsBlocking = true
                dnsHostToUse = routine.dnsHost
            }
        }

        // 4. Enforce app suspension and hiding via PolicyBridgeManager
        val appLimitRestricted = AppLimitRepository(context).limits.value.values
            .filter { it.isRestricted || it.dailyLimitMinutes == 0 }
            .map { it.packageName }
            .toSet()
        val appLimitHidden = AppLimitRepository(context).limits.value.values
            .filter { (it.isRestricted || it.dailyLimitMinutes == 0) && it.blockMode == "hide" }
            .map { it.packageName }
        packagesToHide.addAll(appLimitHidden)
        val manualLockedPackages = keyRepository.activeLocks.value.flatMap { it.packageNames }.toSet()
        val allRoutinePackages = _routines.value.flatMap { resolvePackages(it.targetBagIds, it.targetPackageNames) }
        val allFocusPackages = _focusModes.value.flatMap { resolvePackages(it.targetBagIds, it.targetPackageNames) }
        val allKnownPackages = (allBags.flatMap { it.packageNames } + allRoutinePackages + allFocusPackages + packagesToSuspend + packagesToHide).toSet()
        val packagesToUnhide = allKnownPackages - packagesToHide
        val packagesToUnsuspend = allKnownPackages - packagesToSuspend - packagesToHide - appLimitRestricted - manualLockedPackages

        val suspendList = packagesToSuspend.toList()
        val unsuspendList = packagesToUnsuspend.toList()
        val hideList = packagesToHide.toList()
        val unhideList = packagesToUnhide.toList()
        val appCtx = context.applicationContext

        if (isSuspendExecution) {
            applyPoliciesInternal(appCtx, hideList, suspendList, unhideList, unsuspendList)
        } else {
            kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.SupervisorJob() + kotlinx.coroutines.Dispatchers.IO).launch {
                applyPoliciesInternal(appCtx, hideList, suspendList, unhideList, unsuspendList)
            }
        }

        // 5. Enforce DNS Blocking
        if (needDnsBlocking && !dnsHostToUse.isNullOrBlank()) {
            DnsManager.setDns(context, DnsMode.SPECIFIED_HOST, dnsHostToUse)
        }

        // 6. Update Active Session State & Foreground Notification
        val currentActiveState: ActiveTimeBlockState? = when {
            activeFocusMode != null -> {
                val mode = activeFocusMode
                ActiveTimeBlockState(
                    type = TimeBlockType.FOCUS_MODE,
                    id = mode.id,
                    title = mode.name,
                    endsAt = mode.sessionEndsAt,
                    packagesSuspended = resolvePackages(mode.targetBagIds, mode.targetPackageNames),
                    dnsBlocked = mode.enableDnsBlocking,
                    keyType = mode.keyType,
                    keySecret = mode.keySecret,
                    enableKioskMode = mode.enableKioskMode,
                    kioskAllowedPackages = mode.kioskAllowedPackages,
                    kioskDisableSystemGestures = mode.kioskDisableSystemGestures,
                    kioskEnableFloatingControls = mode.kioskEnableFloatingControls,
                    kioskFloatingAutoHideSeconds = mode.kioskFloatingAutoHideSeconds,
                    hideAppsInsteadOfSuspend = mode.hideAppsInsteadOfSuspend
                )
            }
            activeRoutine != null -> {
                val routine = activeRoutine
                val endCalendar = Calendar.getInstance().apply {
                    set(Calendar.HOUR_OF_DAY, routine.endHour)
                    set(Calendar.MINUTE, routine.endMinute)
                    set(Calendar.SECOND, 0)
                    if (timeInMillis <= now) {
                        add(Calendar.DAY_OF_YEAR, 1)
                    }
                }
                ActiveTimeBlockState(
                    type = TimeBlockType.ROUTINE,
                    id = routine.id,
                    title = routine.name,
                    endsAt = endCalendar.timeInMillis,
                    packagesSuspended = resolvePackages(routine.targetBagIds, routine.targetPackageNames),
                    dnsBlocked = routine.enableDnsBlocking,
                    keyType = routine.keyType,
                    keySecret = routine.keySecret,
                    hideAppsInsteadOfSuspend = routine.hideAppsInsteadOfSuspend
                )
            }
            else -> null
        }
        _activeSession.value = currentActiveState

        // Update Foreground Service
        if (currentActiveState != null) {
            TimeBlockService.start(context, currentActiveState.title, currentActiveState.endsAt ?: (now + 3600000L))
        } else {
            TimeBlockService.stop(context)
        }

        // 7. Schedule Next Transition Alarms
        scheduleNextAlarm(context)
    }

    private suspend fun applyPoliciesInternal(
        appCtx: Context,
        hideList: List<String>,
        suspendList: List<String>,
        unhideList: List<String>,
        unsuspendList: List<String>
    ) {
        if (hideList.isNotEmpty()) {
            PolicyBridgeManager.setPackagesHidden(appCtx, hideList, true)
        }
        if (suspendList.isNotEmpty()) {
            PolicyBridgeManager.suspendPackages(appCtx, suspendList, true)
            PolicyBridgeManager.setUninstallBlocked(appCtx, suspendList, true)
        }
        if (unhideList.isNotEmpty()) {
            PolicyBridgeManager.setPackagesHidden(appCtx, unhideList, false)
        }
        if (unsuspendList.isNotEmpty()) {
            kotlinx.coroutines.delay(100L)
            PolicyBridgeManager.suspendPackages(appCtx, unsuspendList, false)
            PolicyBridgeManager.setUninstallBlocked(appCtx, unsuspendList, false)
        }
    }

    private var lastScreenLockEnforced = 0L

    /**
     * Called strictly when the screen turns off / locks (Intent.ACTION_SCREEN_OFF).
     * Automatically resumes any paused routines that have autoStartOnScreenLock enabled
     * if their scheduled time is still active.
     */
    fun onScreenLocked(context: Context) {
        val appCtx = context.applicationContext
        kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.SupervisorJob() + kotlinx.coroutines.Dispatchers.IO).launch {
            onScreenLockedInternal(appCtx)
        }
    }

    suspend fun onScreenLockedInternal(context: Context) {
        val now = System.currentTimeMillis()
        if (now - lastScreenLockEnforced < 1000L) {
            Log.d("BrikLock", "onScreenLockedInternal: debounced (<1s)")
            return
        }
        lastScreenLockEnforced = now

        try {
            val nowCal = Calendar.getInstance()
            val updatedRoutines = _routines.value.map { routine ->
                if (!routine.isEnabled && routine.autoStartOnScreenLock && routine.pausedAtMillis != null) {
                    if (isRoutineWithinTime(routine, nowCal)) {
                        routine.copy(isEnabled = true, pausedAtMillis = null)
                    } else {
                        routine.copy(pausedAtMillis = null)
                    }
                } else {
                    routine
                }
            }
            if (updatedRoutines != _routines.value) {
                persistRoutines(updatedRoutines)
            }
            reEnforceLockedAndHiddenAppsInternal(context)
        } catch (e: Throwable) {
            e.printStackTrace()
        }
    }

    /**
     * Re-enforces hiding on all packages that should be hidden (from active bags, active routines, focus modes, limits).
     * Called when apps need hiding re-enforced (e.g. leaving settings, screen on).
     * Note: Does NOT resume paused routines.
     */
    fun reEnforceLockedAndHiddenApps(context: Context) {
        val appCtx = context.applicationContext
        kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.SupervisorJob() + kotlinx.coroutines.Dispatchers.IO).launch {
            reEnforceLockedAndHiddenAppsInternal(appCtx)
        }
    }

    suspend fun reEnforceLockedAndHiddenAppsInternal(context: Context) {
        val appCtx = context.applicationContext
        try {
            val nowCal = Calendar.getInstance()
            val allBags = bagRepository.bags.value
            val bagsById = allBags.associateBy { it.id }

            val keyRepo = keyRepository
            val hiddenFromBags = keyRepo.activeLocks.value
                .filter { lock ->
                    lock.actionType == com.hotaro.brik.data.model.BagAction.HIDE ||
                    bagsById[lock.bagId]?.actionType == com.hotaro.brik.data.model.BagAction.HIDE
                }
                .flatMap { it.packageNames }

            val appLimitHidden = AppLimitRepository(appCtx).limits.value.values
                .filter { (it.isRestricted || it.dailyLimitMinutes == 0) && it.blockMode == "hide" }
                .map { it.packageName }

            val routineOrFocusHidden = mutableSetOf<String>()
            _focusModes.value.filter { it.isRunning }.forEach { mode ->
                if (mode.hideAppsInsteadOfSuspend) {
                    routineOrFocusHidden.addAll(resolvePackages(mode.targetBagIds, mode.targetPackageNames))
                } else {
                    mode.targetBagIds.forEach { bagId ->
                        val bag = bagsById[bagId]
                        if (bag?.actionType == com.hotaro.brik.data.model.BagAction.HIDE) {
                            routineOrFocusHidden.addAll(bag.packageNames)
                        }
                    }
                }
            }

            _routines.value.filter { isRoutineActive(it, nowCal) }.forEach { routine ->
                if (routine.hideAppsInsteadOfSuspend) {
                    routineOrFocusHidden.addAll(resolvePackages(routine.targetBagIds, routine.targetPackageNames))
                } else {
                    routine.targetBagIds.forEach { bagId ->
                        val bag = bagsById[bagId]
                        if (bag?.actionType == com.hotaro.brik.data.model.BagAction.HIDE) {
                            routineOrFocusHidden.addAll(bag.packageNames)
                        }
                    }
                }
            }

            val allToHide = (hiddenFromBags + appLimitHidden + routineOrFocusHidden).distinct()
            Log.d("BrikLock", "reEnforceLockedAndHiddenAppsInternal: enforcing hide on $allToHide")
            if (allToHide.isNotEmpty()) {
                PolicyBridgeManager.setPackagesHidden(appCtx, allToHide, true)
            }

            syncActiveBlocksInternal(appCtx, isSuspendExecution = true)
        } catch (e: Throwable) {
            e.printStackTrace()
        }
    }

    private fun resolvePackages(bagIds: List<String>, explicitPackages: List<String>): List<String> {
        val bagPackages = bagRepository.bags.value
            .filter { bagIds.contains(it.id) }
            .flatMap { it.packageNames }
        return (bagPackages + explicitPackages).distinct()
    }

    private fun scheduleNextAlarm(context: Context) {
        val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
        val now = System.currentTimeMillis()

        // Find nearest future event timestamp
        var nearestTime: Long? = null

        // 1. Running Focus Mode end
        _focusModes.value.filter { it.isRunning && it.sessionEndsAt != null && it.sessionEndsAt > now }.forEach {
            val end = it.sessionEndsAt ?: return@forEach
            val currentMin = nearestTime
            if (currentMin == null || end < currentMin) nearestTime = end
        }

        // 1.5. Paused Routine Auto-Start Timer Expirations
        _routines.value.filter { !it.isEnabled && it.pausedAtMillis != null && it.autoStartTimerMinutes > 0 }.forEach { routine ->
            val pausedAt = routine.pausedAtMillis ?: return@forEach
            val expireTime = pausedAt + (routine.autoStartTimerMinutes * 60 * 1000L)
            if (expireTime > now && (nearestTime == null || expireTime < nearestTime!!)) {
                nearestTime = expireTime
            }
        }

        // 2. Routine start / end / break transitions within next 7 days
        _routines.value.filter { it.isEnabled }.forEach { routine ->
            for (dayOffset in 0..7) {
                val checkCal = Calendar.getInstance().apply {
                    add(Calendar.DAY_OF_YEAR, dayOffset)
                }
                val checkDay = checkCal.get(Calendar.DAY_OF_WEEK)
                if (routine.daysOfWeek.contains(checkDay)) {
                    // Routine start
                    val start = checkCal.clone() as Calendar
                    start.set(Calendar.HOUR_OF_DAY, routine.startHour)
                    start.set(Calendar.MINUTE, routine.startMinute)
                    start.set(Calendar.SECOND, 0)
                    start.set(Calendar.MILLISECOND, 0)
                    val startMs = start.timeInMillis
                    if (startMs > now && (nearestTime == null || startMs < nearestTime)) {
                        nearestTime = startMs
                    }

                    // Routine end
                    val end = checkCal.clone() as Calendar
                    end.set(Calendar.HOUR_OF_DAY, routine.endHour)
                    end.set(Calendar.MINUTE, routine.endMinute)
                    end.set(Calendar.SECOND, 0)
                    end.set(Calendar.MILLISECOND, 0)
                    val endMs = end.timeInMillis
                    if (endMs > now && (nearestTime == null || endMs < nearestTime)) {
                        nearestTime = endMs
                    }

                    // Break start and end transitions (so app-lock toggles during breaks)
                    routine.breaks.filter { it.isEnabled }.forEach { b ->
                        val bStart = checkCal.clone() as Calendar
                        bStart.set(Calendar.HOUR_OF_DAY, b.startHour)
                        bStart.set(Calendar.MINUTE, b.startMinute)
                        bStart.set(Calendar.SECOND, 0)
                        bStart.set(Calendar.MILLISECOND, 0)
                        val bStartMs = bStart.timeInMillis
                        if (bStartMs > now && (nearestTime == null || bStartMs < nearestTime!!)) {
                            nearestTime = bStartMs
                        }

                        val bEnd = checkCal.clone() as Calendar
                        bEnd.set(Calendar.HOUR_OF_DAY, b.endHour)
                        bEnd.set(Calendar.MINUTE, b.endMinute)
                        bEnd.set(Calendar.SECOND, 0)
                        bEnd.set(Calendar.MILLISECOND, 0)
                        val bEndMs = bEnd.timeInMillis
                        if (bEndMs > now && (nearestTime == null || bEndMs < nearestTime!!)) {
                            nearestTime = bEndMs
                        }
                    }
                }
            }
        }

        val targetAlarmTime = nearestTime
        if (targetAlarmTime != null) {
            val intent = Intent(context, TimeBlockAlarmReceiver::class.java).apply {
                action = TimeBlockAlarmReceiver.ACTION_TIME_BLOCK_TRIGGER
            }
            val pendingIntent = PendingIntent.getBroadcast(
                context,
                1001,
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )

            try {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                    alarmManager.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, targetAlarmTime, pendingIntent)
                } else {
                    alarmManager.setExact(AlarmManager.RTC_WAKEUP, targetAlarmTime, pendingIntent)
                }
            } catch (e: SecurityException) {
                alarmManager.set(AlarmManager.RTC_WAKEUP, targetAlarmTime, pendingIntent)
            }
        }
    }

    private fun persistFocusModes(list: List<FocusMode>) {
        _focusModes.value = list
        prefs.edit().putString("saved_focus_modes", json.encodeToString(list)).apply()
    }

    private fun persistRoutines(list: List<AutomatedRoutine>) {
        _routines.value = list
        prefs.edit().putString("saved_routines", json.encodeToString(list)).apply()
    }
}
