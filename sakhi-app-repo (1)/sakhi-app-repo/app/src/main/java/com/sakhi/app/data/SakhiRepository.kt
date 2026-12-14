package com.sakhi.app.data

import android.content.Context
import com.sakhi.app.ring.SosStore
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Single source of truth for on-device data.
 *
 * Blocking database calls: invoke these from Dispatchers.IO.
 */
class SakhiRepository(context: Context) : SosStore {

    private val database = SakhiDatabase(context.applicationContext)
    val prefs = SakhiPrefs(context.applicationContext)

    private val _contacts = MutableStateFlow<List<Contact>>(emptyList())
    val contacts: StateFlow<List<Contact>> = _contacts.asStateFlow()

    private val _history = MutableStateFlow<List<SosRecord>>(emptyList())
    val history: StateFlow<List<SosRecord>> = _history.asStateFlow()

    private val _settings = MutableStateFlow(prefs.toSettings())
    val settings: StateFlow<SakhiSettings> = _settings.asStateFlow()

    fun refreshAll() {
        _contacts.value = database.readContacts()
        _history.value = database.readEvents()
        _settings.value = prefs.toSettings()
    }

    fun refreshHistory() {
        _history.value = database.readEvents()
    }

    // ---------------------------------------------------------------- contacts

    fun contactCount(): Int = database.countContacts()

    fun addContact(contact: Contact): ContactWriteResult {
        val problem = validate(contact)
        if (problem != null) return ContactWriteResult.Invalid(problem)
        if (database.countContacts() >= SakhiDefaults.MAX_CONTACTS) {
            return ContactWriteResult.LimitReached
        }
        val id = database.insertContact(contact)
        if (id == -1L) return ContactWriteResult.Invalid("Could not save this contact.")
        _contacts.value = database.readContacts()
        return ContactWriteResult.Success(contact.copy(id = id))
    }

    fun updateContact(contact: Contact): ContactWriteResult {
        val problem = validate(contact)
        if (problem != null) return ContactWriteResult.Invalid(problem)
        if (!database.updateContact(contact)) return ContactWriteResult.NotFound
        _contacts.value = database.readContacts()
        return ContactWriteResult.Success(contact)
    }

    fun deleteContact(id: Long): Boolean {
        val deleted = database.deleteContact(id)
        if (deleted) _contacts.value = database.readContacts()
        return deleted
    }

    fun contactsForSos(): List<Contact> = _contacts.value.filter { it.receivesSos }

    private fun validate(contact: Contact): String? {
        if (contact.name.isBlank()) return "Add a name."
        if (contact.phone.isBlank()) return "Add a phone number."
        val digits = contact.phone.count { it.isDigit() }
        if (digits < 3) return "That phone number looks too short."
        return null
    }

    // ------------------------------------------------------------------ events

    override fun findBySequence(sequence: Long): SosRecord? = database.findBySequence(sequence)

    override fun insertIfAbsent(record: SosRecord): InsertOutcome {
        val outcome = database.insertEvent(record)
        if (outcome.inserted) _history.value = database.readEvents()
        return outcome
    }

    override fun markRingAckSent(id: Long) {
        database.markRingAckSent(id)
        _history.value = database.readEvents()
    }

    fun updateUserState(id: Long, state: SosUserState) {
        database.updateUserState(id, state)
        _history.value = database.readEvents()
    }

    fun savePreparedMessage(id: Long, message: PreparedMessage) {
        database.savePreparedMessage(id, message)
        _history.value = database.readEvents()
    }

    fun clearHistory() {
        database.clearHistory()
        _history.value = database.readEvents()
    }

    fun maxSequence(): Long = database.maxSequence()

    // ---------------------------------------------------------------- settings

    fun savePairing(address: String, name: String?) {
        prefs.pairedAddress = address
        prefs.pairedName = name
        _settings.value = prefs.toSettings()
    }

    fun clearPairing() {
        prefs.pairedAddress = null
        prefs.pairedName = null
        _settings.value = prefs.toSettings()
    }

    fun setDemoMode(enabled: Boolean) {
        prefs.demoMode = enabled
        _settings.value = prefs.toSettings()
    }

    fun setEmergencyNumber(number: String) {
        prefs.emergencyNumber = number
        _settings.value = prefs.toSettings()
    }

    fun setUserName(name: String?) {
        prefs.userName = name
        _settings.value = prefs.toSettings()
    }

    fun setOnboardingSeen(seen: Boolean) {
        prefs.onboardingSeen = seen
        _settings.value = prefs.toSettings()
    }

    fun setNotificationsExplained(explained: Boolean) {
        prefs.notificationsExplained = explained
        _settings.value = prefs.toSettings()
    }

    /** Deletes contacts, history and settings. The paired ring is forgotten too. */
    fun deleteAllData() {
        database.deleteAllData()
        prefs.clear()
        refreshAll()
    }
}
