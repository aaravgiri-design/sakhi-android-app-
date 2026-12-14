package com.sakhi.app.ui

import android.app.Application
import android.content.ActivityNotFoundException
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.sakhi.app.data.Contact
import com.sakhi.app.data.ContactWriteResult
import com.sakhi.app.data.PreparedMessage
import com.sakhi.app.data.SakhiDefaults
import com.sakhi.app.data.SakhiRepository
import com.sakhi.app.data.SosRecord
import com.sakhi.app.data.SosUserState
import com.sakhi.app.location.LocationProvider
import com.sakhi.app.location.SosMessageBuilder
import com.sakhi.app.location.SosMessenger
import com.sakhi.app.notifications.SakhiNotifications
import com.sakhi.app.permissions.SakhiPermissions
import com.sakhi.app.ring.ConnectionState
import com.sakhi.app.ring.RingAdapterStatus
import com.sakhi.app.ring.RingRuntime
import com.sakhi.app.ring.ScanDevice
import com.sakhi.app.ring.SosUiEvent
import com.sakhi.app.util.TimeFormat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Holds UI state and orchestrates the ring adapter, storage, notifications and
 * location. Screens only ever talk to this class, and this class only talks to
 * the ring through the single RingAdapter interface.
 */
class SakhiViewModel(application: Application) : AndroidViewModel(application) {

    private val appContext = application.applicationContext

    // The repository, the adapter and the SOS pipeline belong to RingRuntime, which is
    // process-wide. Clearing this ViewModel no longer tears down the BLE connection.
    private val repository: SakhiRepository get() = RingRuntime.repository
    private val notifications = SakhiNotifications(appContext)
    private val locationProvider = LocationProvider(appContext)

    /** Stable reference so the listener can be removed again in onCleared(). */
    private val statusListener: (RingAdapterStatus) -> Unit = { status -> onRingStatus(status) }

    private val _state = MutableStateFlow(UiState())
    val state: StateFlow<UiState> = _state.asStateFlow()

    private val backStack = ArrayDeque<Screen>().apply { add(Screen.Dashboard) }

    /** Every stored event, including demo ones. The UI list is filtered from this. */
    private var allHistory: List<SosRecord> = emptyList()

    init {
        RingRuntime.init(appContext)
        notifications.ensureChannels()

        _state.update { it.copy(ringStatus = RingRuntime.currentStatus()) }
        RingRuntime.addStatusListener(statusListener)

        collectStores()
        refreshPermissions()

        viewModelScope.launch {
            withContext(Dispatchers.IO) { repository.refreshAll() }
            val settings = repository.settings.value
            if (settings.demoMode) {
                if (!RingRuntime.isDemoActive) {
                    val startSequence = withContext(Dispatchers.IO) { repository.maxSequence() + 1 }
                    // Demo mode was left on by the user in a previous session.
                    RingRuntime.setDemoMode(true, startSequence)
                }
            } else {
                // Try the saved ring once on launch so the app reconnects next time.
                settings.pairedAddress?.let { address -> RingRuntime.connect(address) }
            }
            RingRuntime.syncService()
        }
    }

    // ------------------------------------------------------------------- stores

    private fun collectStores() {
        viewModelScope.launch {
            repository.contacts.collect { contacts ->
                _state.update { it.copy(contacts = contacts) }
            }
        }
        viewModelScope.launch {
            repository.history.collect { history ->
                allHistory = history
                publishHistory()
            }
        }
        viewModelScope.launch {
            repository.settings.collect { settings ->
                _state.update {
                    it.copy(
                        settings = settings,
                        demoMode = settings.demoMode,
                        onboardingVisible = !settings.onboardingSeen,
                    )
                }
                publishHistory()
            }
        }
        viewModelScope.launch {
            RingRuntime.rejectedPackets.entries.collect { entries ->
                _state.update { it.copy(rejectedPackets = entries) }
            }
        }
        viewModelScope.launch {
            RingRuntime.scanResults.collect { devices ->
                _state.update { it.copy(scanResults = devices) }
            }
        }
        viewModelScope.launch {
            RingRuntime.sosEvents.collect { event -> onSosEvent(event) }
        }
    }

    /**
     * Simulated events are listed only while demo mode is on, so real mode never shows an
     * SOS that did not come from the ring. A real active SOS stays visible in either mode.
     */
    private fun publishHistory() {
        val demo = _state.value.demoMode
        val visible = if (demo) allHistory else allHistory.filterNot { it.isSimulated }
        val newest = allHistory.firstOrNull()
        _state.update {
            it.copy(
                history = if (demo) allHistory else visible,
                activeSos = newest?.takeIf { record -> record.userState == SosUserState.NEW },
                acknowledgedSos = newest?.takeIf { record ->
                    record.userState == SosUserState.ACKNOWLEDGED && (!record.isSimulated || demo)
                },
            )
        }
    }

    private fun onRingStatus(status: RingAdapterStatus) {
        _state.update {
            it.copy(
                ringStatus = status,
                scanning = status.connection == ConnectionState.SCANNING,
            )
        }
        // Pairing persistence and the SOS pipeline live in RingRuntime, which keeps
        // running whether or not this ViewModel exists.
    }

    /**
     * The event was already validated, deduplicated, saved, notified and acknowledged by
     * RingRuntime. This only reflects it in whatever UI happens to be attached.
     */
    private fun onSosEvent(event: SosUiEvent) {
        when (event) {
            is SosUiEvent.Received -> {
                _state.update {
                    it.copy(snackbar = "SOS received at ${TimeFormat.clock(event.record.arrivalTime)}.")
                }
                navigateToTab(Screen.Dashboard)
            }
            is SosUiEvent.Duplicate -> _state.update {
                it.copy(
                    snackbar = "SOS ${event.record.sequence} was already saved. " +
                        "Ack re-sent to the ring.",
                )
            }
        }
    }

    // -------------------------------------------------------------- permissions

    fun refreshPermissions() {
        val notificationsAvailable = notifications.areNotificationsEnabled()
        _state.update {
            it.copy(
                blePermissionsGranted = SakhiPermissions.hasBlePermissions(appContext),
                locationPermissionGranted = SakhiPermissions.hasLocationPermission(appContext),
                notificationsAvailable = notificationsAvailable,
            )
        }
    }

    fun onAppResumed() {
        refreshPermissions()
        // The app is visible here, which is the only safe moment to start the service.
        RingRuntime.syncService()
    }

    fun onBlePermissionDenied() {
        refreshPermissions()
        snackbar("Bluetooth permission was denied. SAKHI cannot scan or connect without it.")
    }

    fun onLocationPermissionDenied() {
        refreshPermissions()
        snackbar("Without location permission the message is prepared without a location link.")
    }

    fun onNotificationPermissionDenied() {
        refreshPermissions()
        snackbar("Notifications stay off. The SOS is still shown in the app when it is open.")
    }

    fun onNotificationsBlockedInSystem() {
        snackbar("Notifications are turned off for SAKHI in system settings.")
    }

    fun onSmsAppMissing() {
        snackbar("No messaging app is available to compose the message.")
    }

    // -------------------------------------------------------------- navigation

    fun navigateToTab(screen: Screen) {
        if (screen == Screen.Pairing || screen == Screen.HistoryDetail) return
        backStack.clear()
        backStack.addLast(screen)
        _state.update { it.copy(screen = screen, canGoBack = false, openHistoryId = null) }
    }

    fun navigate(screen: Screen) {
        backStack.addLast(screen)
        _state.update { it.copy(screen = screen, canGoBack = backStack.size > 1) }
    }

    fun openHistoryDetail(record: SosRecord) {
        backStack.addLast(Screen.HistoryDetail)
        _state.update {
            it.copy(
                screen = Screen.HistoryDetail,
                canGoBack = true,
                openHistoryId = record.id,
            )
        }
    }

    fun back() {
        if (backStack.size <= 1) return
        backStack.removeLast()
        val screen = backStack.last()
        _state.update {
            it.copy(
                screen = screen,
                canGoBack = backStack.size > 1,
                openHistoryId = if (screen == Screen.HistoryDetail) it.openHistoryId else null,
            )
        }
    }

    // -------------------------------------------------------------------- ring

    fun connectRing() {
        if (_state.value.demoMode) {
            RingRuntime.connectDemoRing()
            return
        }
        val address = _state.value.settings.pairedAddress
        if (address == null) {
            navigate(Screen.Pairing)
            return
        }
        RingRuntime.connect(address)
    }

    fun disconnectRing() {
        RingRuntime.disconnect()
    }

    fun forgetRing() {
        if (_state.value.demoMode) {
            snackbar("Turn demo mode off to manage your real ring.")
            return
        }
        RingRuntime.forgetDevice()
        viewModelScope.launch(Dispatchers.IO) { repository.clearPairing() }
        navigateToTab(Screen.Dashboard)
    }

    fun startScan() {
        if (!SakhiPermissions.hasBlePermissions(appContext)) {
            refreshPermissions()
            snackbar("Grant Bluetooth permission to scan for your ring.")
            return
        }
        RingRuntime.startScan()
    }

    fun stopScan() {
        RingRuntime.stopScan()
    }

    fun pairWith(device: ScanDevice) {
        if (_state.value.demoMode) {
            snackbar("Turn demo mode off to pair a real ring.")
            return
        }
        viewModelScope.launch(Dispatchers.IO) {
            repository.savePairing(device.address, device.name)
        }
        RingRuntime.stopScan()
        RingRuntime.connect(device.address)
        navigateToTab(Screen.Dashboard)
        snackbar("Connecting to ${device.displayName}…")
    }

    // ---------------------------------------------------------------- contacts

    fun addContact(name: String, phone: String, relationship: String?, receivesSos: Boolean) {
        viewModelScope.launch(Dispatchers.IO) {
            val result = repository.addContact(
                Contact(
                    name = name.trim(),
                    phone = phone.trim(),
                    relationship = relationship?.trim()?.takeIf { it.isNotEmpty() },
                    receivesSos = receivesSos,
                ),
            )
            withContext(Dispatchers.Main) { reportContactResult(result, "Contact saved.") }
        }
    }

    fun updateContact(contact: Contact) {
        viewModelScope.launch(Dispatchers.IO) {
            val result = repository.updateContact(contact)
            withContext(Dispatchers.Main) { reportContactResult(result, "Contact updated.") }
        }
    }

    fun deleteContact(contact: Contact) {
        viewModelScope.launch(Dispatchers.IO) {
            val deleted = repository.deleteContact(contact.id)
            withContext(Dispatchers.Main) {
                snackbar(if (deleted) "Contact removed." else "Could not remove that contact.")
            }
        }
    }

    fun toggleReceivesSos(contact: Contact) {
        updateContact(contact.copy(receivesSos = !contact.receivesSos))
    }

    private fun reportContactResult(result: ContactWriteResult, successMessage: String) {
        when (result) {
            is ContactWriteResult.Success -> snackbar(successMessage)
            is ContactWriteResult.Invalid -> snackbar(result.message)
            ContactWriteResult.LimitReached ->
                snackbar("V1 supports up to ${SakhiDefaults.MAX_CONTACTS} emergency contacts.")
            ContactWriteResult.NotFound -> snackbar("That contact no longer exists.")
        }
    }

    // ----------------------------------------------------------------- history

    fun acknowledgeSos(id: Long) {
        viewModelScope.launch(Dispatchers.IO) { repository.updateUserState(id, SosUserState.ACKNOWLEDGED) }
    }

    fun dismissSos(id: Long) {
        viewModelScope.launch(Dispatchers.IO) { repository.updateUserState(id, SosUserState.DISMISSED) }
    }

    fun clearHistory() {
        viewModelScope.launch(Dispatchers.IO) { repository.clearHistory() }
        snackbar("SOS history cleared.")
    }

    // ---------------------------------------------------------------- location

    fun prepareLocationMessage(recordId: Long) {
        if (_state.value.preparingLocation) return
        if (!locationProvider.hasLocationPermission()) {
            _state.update {
                it.copy(
                    locationPermissionGranted = false,
                    locationNote = "Location permission is not granted, so no location link can be added.",
                )
            }
            return
        }
        val record = _state.value.history.firstOrNull { it.id == recordId }
        if (record == null) {
            snackbar("That SOS event is no longer in history.")
            return
        }
        val recipients = _state.value.sosContacts
        if (recipients.isEmpty()) {
            snackbar("No contact is marked to receive SOS messages. Add one in Contacts.")
            return
        }
        _state.update { it.copy(preparingLocation = true, locationNote = null) }
        viewModelScope.launch {
            val outcome = locationProvider.requestFix()
            val message = SosMessageBuilder.build(
                userName = repository.prefs.userName,
                eventTimeMillis = record.arrivalTime,
                fix = outcome.fix,
            )
            val numbers = recipients.map { it.phone }
            val intent = SosMessenger.buildSmsIntent(message, numbers)
            if (intent == null) {
                _state.update {
                    it.copy(
                        preparingLocation = false,
                        snackbar = "Those phone numbers look invalid. Edit them in Contacts.",
                    )
                }
                return@launch
            }
            withContext(Dispatchers.IO) {
                repository.savePreparedMessage(
                    record.id,
                    PreparedMessage(
                        text = message,
                        recipients = numbers,
                        preparedAt = System.currentTimeMillis(),
                        locationOlder = outcome.usedLastKnown,
                        fixTime = outcome.fix?.timeMillis,
                    ),
                )
            }
            _state.update {
                it.copy(
                    preparingLocation = false,
                    pendingSms = PendingSms(message = message, recipients = numbers, intent = intent),
                    locationNote = outcome.note,
                    snackbar = "Message prepared. Review it and tap Send in your messaging app.",
                )
            }
        }
    }

    fun consumePendingSms() {
        _state.update { it.copy(pendingSms = null) }
    }

    fun callEmergencyNumber() {
        val number = _state.value.settings.emergencyNumber
        val intent = SosMessenger.buildDialIntent(number)
        if (intent == null) {
            snackbar("Set a valid emergency number in Settings.")
            return
        }
        try {
            appContext.startActivity(intent)
        } catch (notFound: ActivityNotFoundException) {
            snackbar("No phone app is available on this device.")
        }
    }

    // ----------------------------------------------------------------- settings

    fun setDemoMode(enabled: Boolean) {
        if (_state.value.demoMode == enabled) return
        viewModelScope.launch {
            val startSequence = withContext(Dispatchers.IO) {
                repository.maxSequence() + 1
            }
            withContext(Dispatchers.IO) { repository.setDemoMode(enabled) }
            RingRuntime.setDemoMode(enabled, startSequence)
            RingRuntime.rejectedPackets.clear()
            if (enabled) {
                snackbar("Demo mode is on. Every ring value on screen is simulated.")
            } else {
                snackbar("Demo mode is off. Only data from a real ring is shown.")
            }
        }
    }

    fun simulateSos() {
        if (!_state.value.demoMode) {
            snackbar("Turn demo mode on to simulate an SOS.")
            return
        }
        val started = RingRuntime.simulateSos()
        if (!started) {
            snackbar("Connect the demo ring first, then tap Simulate SOS.")
        }
    }

    fun setEmergencyNumber(number: String) {
        val trimmed = number.trim().ifEmpty { SakhiDefaults.EMERGENCY_NUMBER }
        viewModelScope.launch(Dispatchers.IO) { repository.setEmergencyNumber(trimmed) }
    }

    fun setUserName(name: String) {
        viewModelScope.launch(Dispatchers.IO) {
            repository.setUserName(name.trim().takeIf { it.isNotEmpty() })
        }
    }

    fun sendTestNotification() {
        if (!notifications.areNotificationsEnabled()) {
            snackbar("Notifications are blocked. Allow them in system settings, then test again.")
            return
        }
        notifications.showTestNotification()
        snackbar("Test notification posted. SAKHI cannot guarantee that alerts are delivered.")
    }

    fun confirmNotificationsExplained() {
        viewModelScope.launch(Dispatchers.IO) { repository.setNotificationsExplained(true) }
    }

    fun notificationSettingsIntent() = notifications.notificationSettingsIntent()

    fun openAppSettings() {
        startSafely(SakhiPermissions.appSettingsIntent(appContext), "Could not open app settings.")
    }

    fun openBluetoothSettings() {
        startSafely(SakhiPermissions.bluetoothSettingsIntent(), "Could not open Bluetooth settings.")
    }

    fun openBatteryOptimizationSettings() {
        startSafely(
            SakhiPermissions.batteryOptimizationSettingsIntent(),
            "Could not open battery optimization settings.",
        )
    }

    fun openLocationSettings() {
        startSafely(SakhiPermissions.locationSettingsIntent(), "Could not open location settings.")
    }

    fun dismissOnboarding() {
        _state.update { it.copy(onboardingVisible = false) }
        viewModelScope.launch(Dispatchers.IO) { repository.setOnboardingSeen(true) }
    }

    fun deleteAllData() {
        viewModelScope.launch {
            withContext(Dispatchers.IO) {
                repository.deleteAllData()
                RingRuntime.rejectedPackets.clear()
            }
            // Adapter calls stay on the main thread; they own receivers and coroutines.
            RingRuntime.reset()
            allHistory = emptyList()
            backStack.clear()
            backStack.addLast(Screen.Dashboard)
            _state.value = UiState(onboardingVisible = false)
            refreshPermissions()
            snackbar("All SAKHI data was deleted from this phone.")
        }
    }

    fun clearRejectedPackets() {
        RingRuntime.rejectedPackets.clear()
    }

    fun consumeSnackbar() {
        _state.update { it.copy(snackbar = null) }
    }

    fun snackbar(message: String) {
        _state.update { it.copy(snackbar = message) }
    }

    private fun startSafely(intent: android.content.Intent, failureMessage: String) {
        try {
            appContext.startActivity(intent)
        } catch (notFound: ActivityNotFoundException) {
            snackbar(failureMessage)
        }
    }

    override fun onCleared() {
        // Only the listener goes away. The connection, the SOS pipeline and the
        // foreground service belong to the process, so an SOS can still arrive, be
        // saved, notified and acknowledged with no UI attached.
        RingRuntime.removeStatusListener(statusListener)
        super.onCleared()
    }
}
