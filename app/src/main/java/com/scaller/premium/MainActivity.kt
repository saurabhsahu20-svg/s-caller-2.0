package com.scaller.premium

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.CancellationSignal
import android.os.Bundle
import android.os.SystemClock
import android.provider.CallLog
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.scaller.premium.data.*
import com.scaller.premium.setup.*
import com.scaller.premium.telecom.CallController
import com.scaller.premium.telecom.DialerAccount
import com.scaller.premium.telecom.DialerActions
import com.scaller.premium.telecom.OutgoingDispatchGuard
import com.scaller.premium.telecom.SocialActions
import com.scaller.premium.telecom.SocialCountryResolver
import com.scaller.premium.telecom.SocialApp
import com.scaller.premium.telecom.normalizeOutgoingNumber
import com.scaller.premium.ui.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout

class MainActivity : ComponentActivity() {
    private var requestedNumber by mutableStateOf<String?>(null)
    private var requestSequence by mutableIntStateOf(0)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        if (savedInstanceState == null) readDialIntent(intent)
        setContent { DialerApp(this, requestedNumber, requestSequence) }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        readDialIntent(intent)
    }

    internal fun currentDialIntentSequence(): Int = requestSequence

    private fun readDialIntent(intent: Intent?) {
        if (intent?.action == Intent.ACTION_DIAL || intent?.action == Intent.ACTION_VIEW) {
            requestedNumber = intent.data?.takeIf { it.scheme == "tel" }?.schemeSpecificPart.orEmpty()
            requestSequence++
        } else if (intent?.action == "com.scaller.premium.action.RECENTS") {
            requestedNumber = null
            requestSequence++
        }
    }
}

private enum class Destination(val title: String, val symbol: Symbol) {
    RECENTS("Recents", Symbol.RECENTS), CONTACTS("Contacts", Symbol.CONTACTS), KEYPAD("Keypad", Symbol.KEYPAD), FAVORITES("Favorites", Symbol.STAR), SETTINGS("Settings", Symbol.SETTINGS),
}

private data class OutgoingRequest(val generation: Long, val number: String, val intentSequence: Int,
    val simPreference: CallingSimPreference)
private data class OutgoingSimChoice(val request: OutgoingRequest, val accounts: List<DialerAccount>)

/** Swap phonebook and its prepared index atomically after background refresh. */
private class IndexedContacts(val contacts: List<ContactEntry>, val index: IndexedContactDirectory)
private class IndexedRecents(val calls: List<RecentCall>, val index: IndexedCallHistory)

@Composable
private fun DialerApp(activity: MainActivity, requestedNumber: String?, requestSequence: Int) {
    val context = LocalContext.current
    val preferences = remember { AppPreferences(context) }
    var settings by remember { mutableStateOf(preferences.snapshot()) }
    DisposableEffect(preferences) {
        val observer = preferences.observe { settings = preferences.snapshot() }
        onDispose { observer.close() }
    }
    SCallerTheme(settings.appearance) {
        val colors = MaterialTheme.colorScheme
        val lightBars = colors.background.luminanceValue() > .5f
        SideEffect { WindowCompat.getInsetsController(activity.window, activity.window.decorView).apply { isAppearanceLightStatusBars = lightBars; isAppearanceLightNavigationBars = lightBars } }
        DialerContent(requestedNumber, requestSequence, settings, preferences, activity::currentDialIntentSequence)
    }
}

private fun Color.luminanceValue(): Float = red * .2126f + green * .7152f + blue * .0722f

@Composable
private fun DialerContent(requestedNumber: String?, requestSequence: Int, settings: AppSettings, preferences: AppPreferences,
    readIntentSequence: () -> Int) {
    val context = LocalContext.current
    val focusManager = LocalFocusManager.current
    val keyboardController = LocalSoftwareKeyboardController.current
    val scope = rememberCoroutineScope()
    val owner = LocalLifecycleOwner.current
    val snack = remember { SnackbarHostState() }
    var destination by rememberSaveable { mutableStateOf(Destination.RECENTS) }
    var previousDestination by rememberSaveable { mutableStateOf(Destination.RECENTS) }
    var access by remember { mutableStateOf(DeviceAccess.read(context)) }
    var phoneStateAllowed by remember { mutableStateOf(ContextCompat.checkSelfPermission(context, Manifest.permission.READ_PHONE_STATE) == PackageManager.PERMISSION_GRANTED) }
    var refresh by remember { mutableIntStateOf(0) }
    var digits by rememberSaveable { mutableStateOf("") }
    val speedDialPreferences = remember { SpeedDialPreferences(context) }
    var speedDialAssignments by remember { mutableStateOf(speedDialPreferences.load()) }
    var speedDialVisible by rememberSaveable { mutableStateOf(false) }
    var speedDialInitialSlot by rememberSaveable { mutableStateOf<Int?>(null) }
    var toneSettingsVisible by rememberSaveable { mutableStateOf(false) }
    val posterStore = remember { CallerPosterStore(context) }
    val spamReports = remember { SpamReportStore(context) }
    var posterRevision by remember { mutableIntStateOf(0) }
    var spamRevision by remember { mutableIntStateOf(0) }
    var pendingPosterNumbers by remember { mutableStateOf<List<String>>(emptyList()) }
    var spamReportPendingNumber by rememberSaveable { mutableStateOf<String?>(null) }
    var mergeSource by remember { mutableStateOf<ContactEntry?>(null) }
    var mergeBusy by remember { mutableStateOf(false) }
    var mergeError by remember { mutableStateOf<String?>(null) }
    var networkSimDefaults by remember { mutableStateOf(NetworkSimDefaults()) }
    DisposableEffect(preferences, speedDialPreferences) {
        val observer = preferences.observe { speedDialAssignments = speedDialPreferences.load() }
        onDispose { observer.close() }
    }
    var search by rememberSaveable { mutableStateOf("") }
    var searchOpen by rememberSaveable { mutableStateOf(false) }
    var indexedContacts by remember { mutableStateOf(IndexedContacts(emptyList(), IndexedContactDirectory.EMPTY)) }
    val contacts = indexedContacts.contacts
    var indexedRecents by remember { mutableStateOf(IndexedRecents(emptyList(), IndexedCallHistory.EMPTY)) }
    val recents = indexedRecents.calls
    // Do not gate Recents behind a slow Contacts provider, or the reverse.
    var loadingHistory by remember { mutableStateOf(true) }
    var loadingContacts by remember { mutableStateOf(true) }
    var dataError by remember { mutableStateOf<String?>(null) }
    var contactsError by remember { mutableStateOf<String?>(null) }
    var historyIncomplete by remember { mutableStateOf(false) }
    var loadGeneration by remember { mutableLongStateOf(0L) }
    // Provider query() can block inside an OEM process; keep it outside the
    // LaunchedEffect job so UI timeouts do not inherit that blocking worker.
    val providerScope = remember { CoroutineScope(SupervisorJob() + Dispatchers.IO) }
    DisposableEffect(providerScope) { onDispose { providerScope.cancel() } }
    // Editable digits may be restored; an executable call request must not be.
    var callGeneration by remember { mutableLongStateOf(0) }
    var pendingCall by remember { mutableStateOf<OutgoingRequest?>(null) }
    var waitingPermission by remember { mutableStateOf(false) }
    var permissionCallGeneration by remember { mutableStateOf<Long?>(null) }
    var submittingCallGeneration by remember { mutableStateOf<Long?>(null) }
    val outgoingDispatchGuard = remember { OutgoingDispatchGuard() }
    var choosingSimFor by remember { mutableStateOf<OutgoingSimChoice?>(null) }
    var accounts by remember { mutableStateOf<List<DialerAccount>>(emptyList()) }
    var accountPickerVisible by rememberSaveable { mutableStateOf(false) }
    var historyFilter by rememberSaveable { mutableStateOf(CallHistoryFilter.ALL) }
    var selectionMode by rememberSaveable { mutableStateOf(false) }
    var selectedCallIds by rememberSaveable { mutableStateOf(emptyList<Long>()) }
    var detailCallId by rememberSaveable { mutableStateOf<Long?>(null) }
    var pendingDeleteIds by rememberSaveable { mutableStateOf(emptyList<Long>()) }
    var deleteConfirmationVisible by rememberSaveable { mutableStateOf(false) }
    var deletingHistory by remember { mutableStateOf(false) }
    // A contact view may be reopened, but a deletion request/consent is never restored.
    var detailContact by remember { mutableStateOf<ContactEntry?>(null) }
    var contactDeleteRequest by remember { mutableStateOf<ContactDeleteRequest?>(null) }
    var numberDeleteRequest by remember { mutableStateOf<ContactNumberDeleteRequest?>(null) }
    var contactDeleteBusy by remember { mutableStateOf(false) }
    var contactDeleteError by remember { mutableStateOf<String?>(null) }
    var contactDeleteGeneration by remember { mutableLongStateOf(0) }
    var contactPermissionTarget by remember { mutableStateOf<ContactEntry?>(null) }
    var contactPermissionResume by remember { mutableStateOf<ContactEntry?>(null) }
    var socialTarget by rememberSaveable { mutableStateOf<String?>(null) }
    var socialNumber by rememberSaveable { mutableStateOf("") }
    var socialError by rememberSaveable { mutableStateOf<String?>(null) }
    var socialCountry by rememberSaveable { mutableStateOf<String?>(null) }
    var socialCountrySearch by rememberSaveable { mutableStateOf("") }
    var socialCountryPickerOpen by rememberSaveable { mutableStateOf(false) }
    val audioCapabilities = remember(refresh) { AudioCapabilities.read(context) }
    val callState by CallController.state.collectAsStateWithLifecycle()

    fun message(text: String) { scope.launch { snack.showSnackbar(text) } }
    val posterPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        val selected = pendingPosterNumbers
        pendingPosterNumbers = emptyList()
        if (uri == null || selected.isEmpty()) return@rememberLauncherForActivityResult
        val allowed = runCatching {
            context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }.isSuccess
        if (!allowed) {
            message("The selected photo cannot be kept after restarting the app. Select a photo from your device's files.")
        } else if (selected.count { posterStore.set(it, uri) } == selected.size) {
            posterRevision++
            message("Full-screen caller poster saved for this contact.")
        } else message("This poster could not be saved. Check the contact number.")
    }
    val screeningRoleRequest = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        refresh++
        if (it.resultCode == android.app.Activity.RESULT_OK) message("Caller ID screening access enabled.")
    }
    val screeningActive = remember(refresh) { CallScreeningRoleAccess.isGranted(context) }
    fun requestScreeningRole() {
        if (!CallScreeningRoleAccess.isAvailable(context)) {
            message("Call screening role is not available on this phone."); return
        }
        if (screeningActive) {
            message("S Caller is already your call screening app."); return
        }
        val intent = CallScreeningRoleAccess.requestIntent(context)
        if (intent == null) {
            message("Open your phone's default app settings to set S Caller as caller ID app.")
            return
        }
        runCatching { screeningRoleRequest.launch(intent) }
            .onFailure { message("Call screening settings could not be opened.") }
    }
    fun refreshAccess() {
        access = DeviceAccess.read(context)
        phoneStateAllowed = ContextCompat.checkSelfPermission(context, Manifest.permission.READ_PHONE_STATE) == PackageManager.PERMISSION_GRANTED
        refresh++
    }
    fun invalidateOutgoingRequest() {
        callGeneration++
        pendingCall = null
        waitingPermission = false
        choosingSimFor = null
        submittingCallGeneration = null
    }
    fun currentRequest(request: OutgoingRequest): Boolean =
        request.generation == callGeneration && request.intentSequence == readIntentSequence() &&
            request.simPreference == preferences.callingSim
    val permissionRequest = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        refreshAccess()
    }
    val callPermissionRequest = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        val completedGeneration = permissionCallGeneration
        permissionCallGeneration = null
        refreshAccess()
        val request = pendingCall
        if (request != null && request.generation == completedGeneration && currentRequest(request)) {
            waitingPermission = false
            if (!granted || !access.calling) {
                invalidateOutgoingRequest()
                message("Calling permission is needed to place a call. You can allow it in app settings.")
            }
        }
    }
    val settingsRequest = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { refreshAccess() }
    val historyWriteRequest = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        refreshAccess()
        if (granted && pendingDeleteIds.isNotEmpty()) {
            // Permission is not deletion consent: always show the frozen scope again.
            deleteConfirmationVisible = true
        } else if (!granted) {
            pendingDeleteIds = emptyList()
            deleteConfirmationVisible = false
            message("Call history changes need permission. You can allow it from app settings.")
        }
    }
    val mergeWriteRequest = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        mergeError = if (granted) "Contact changes allowed. Review and confirm again." else "Contacts write permission is needed."
        refreshAccess()
    }
    val numberWriteRequest = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        // Permission is not consent: never run a previously requested deletion automatically.
        refreshAccess()
        contactDeleteError = if (granted) "Permission granted. Review and tap Remove this number again."
            else "Allow Contacts changes to remove an individual number."
    }
    val contactWriteRequest = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        val target = contactPermissionTarget
        contactPermissionTarget = null
        refreshAccess()
        if (target != null && detailContact?.id == target.id && detailContact?.lookupKey == target.lookupKey) {
            // Permission never confirms deletion. Refresh the snapshot and show a new confirmation.
            if (granted) contactPermissionResume = target
            else contactDeleteError = "Allow contact changes to delete this contact. You can manage this permission in your phone's app settings."
        }
    }
    fun openSettings(intent: Intent) {
        runCatching { settingsRequest.launch(intent) }.onFailure { message("This settings screen is unavailable. Open S Caller Premium in your phone's app settings.") }
    }
    fun requestRole() {
        val intent = defaultPhoneRequest(context)
        if (intent != null) openSettings(intent) else message("This device does not offer the default phone app role.")
    }
    fun showSettings() {
        invalidateOutgoingRequest()
        if (destination != Destination.SETTINGS) previousDestination = destination
        destination = Destination.SETTINGS
        search = ""
        searchOpen = false
        selectionMode = false
        selectedCallIds = emptyList()
        detailCallId = null
        contactDeleteGeneration++
        detailContact = null
        contactDeleteRequest = null
        contactDeleteBusy = false
        contactPermissionTarget = null
        contactPermissionResume = null
    }
    fun requestCall(number: String) {
        // A new attempt supersedes the earlier request even when its own address
        // is invalid. A late account lookup must never dial the old recipient.
        invalidateOutgoingRequest()
        if (requestSequence != readIntentSequence()) { message("The dial request changed. Review the number and tap Call again."); return }
        if (number.isBlank()) { message("Enter a phone number first."); return }
        val normalized = runCatching { normalizeOutgoingNumber(number) }.getOrElse {
            message(it.message ?: "Edit this phone number before calling."); return
        }
        access = DeviceAccess.read(context)
        if (!access.defaultPhone) { showSettings(); message("Set S Caller Premium as your phone app before calling."); return }
        if (!access.calling && permissionCallGeneration != null) {
            message("Finish the permission prompt, then tap Call again."); return
        }
        focusManager.clearFocus(force = true)
        keyboardController?.hide()
        val request = OutgoingRequest(callGeneration, normalized, requestSequence, preferences.callingSim)
        pendingCall = request
        if (!access.calling) {
            waitingPermission = true
            permissionCallGeneration = request.generation
            callPermissionRequest.launch(Manifest.permission.CALL_PHONE)
        }
    }
    fun placeCall(number: String, account: DialerAccount? = null) {
        access = DeviceAccess.read(context)
        if (!access.defaultPhone || !access.calling) { showSettings(); message("Calling access changed. Review setup and try again."); return }
        val accountKey = account?.handle?.let {
            listOf(it.componentName.flattenToString(), it.id, it.userHandle.toString()).joinToString("\u0000")
        }
        val dispatchToken = outgoingDispatchGuard.tryBegin(number, accountKey,
            SystemClock.elapsedRealtime(), CallController.state.value.calls.map { it.id }.toSet())
        if (dispatchToken == null) { message("A call to this number is already being started."); return }
        val onResult: (Result<Unit>) -> Unit = { result -> result.onFailure {
            outgoingDispatchGuard.failed(dispatchToken)
            message(it.message ?: "The call could not be placed. Check SIM and calling permissions.")
        } }
        if (CallController.state.value.calls.isNotEmpty()) {
            // Core classifies emergency/unknown numbers before ordinary add-call gating.
            // Never disable a dialed emergency merely because an existing call is busy.
            CallController.placeAdditionalCall(context, number, account?.handle, onResult)
        } else onResult(DialerActions.placeCall(context, number, account?.handle))
    }
    fun submitCall(request: OutgoingRequest, account: DialerAccount?) {
        if (!currentRequest(request) || submittingCallGeneration == request.generation) return
        submittingCallGeneration = request.generation
        scope.launch {
            val freshAccounts = withContext(Dispatchers.IO) { DialerActions.availableAccounts(context) }
            if (!currentRequest(request)) return@launch
            if (account != null && freshAccounts.none { it.handle == account.handle }) {
                invalidateOutgoingRequest()
                message("That SIM is no longer available. Choose a SIM and tap Call again.")
                return@launch
            }
            // Consume once only after every asynchronous lookup has been checked.
            invalidateOutgoingRequest()
            placeCall(request.number, account)
        }
    }
    fun composeMessage(number: String) {
        invalidateOutgoingRequest()
        DialerActions.composeMessage(context, number).onFailure {
            message(it.message ?: "Could not open a messaging app.")
        }
    }
    fun openSocial(app: SocialApp, number: String) {
        invalidateOutgoingRequest()
        // Verify the recipient with country metadata before launching external apps.
        // In India this converts 8085808586 or 08085808586 to +918085808586.
        val simCountry = SocialCountryResolver.deviceRegion(context)
        val resolved = runCatching { SocialCountryResolver.resolve(number, simCountry) }
        resolved.onSuccess { international ->
            SocialActions.openAutoChat(context, app, international)
                .onFailure { message(it.message ?: "This chat could not be opened.") }
        }.onFailure { failure ->
            // Never silently assign a random country to a foreign/ambiguous number.
            // The user only sees this picker when automatic validation cannot succeed.
            socialTarget = app.name
            socialNumber = number
            socialCountry = simCountry ?: SocialCountryResolver.defaultCountrySuggestion()
            socialCountrySearch = ""
            socialCountryPickerOpen = false
            socialError = failure.message
        }
    }
    fun editPhoto(contact: ContactEntry) {
        invalidateOutgoingRequest()
        ContactActions.editContact(context, contact).onFailure { message(it.message ?: "The contact editor could not be opened.") }
    }
    fun toggleFavorite(contact: ContactEntry) {
        runCatching { preferences.toggleFavorite(contact.id) }.onFailure { message(it.message ?: "This contact could not be added to Favorites.") }
    }
    fun chooseAccount() {
        invalidateOutgoingRequest()
        focusManager.clearFocus(force = true)
        keyboardController?.hide()
        refreshAccess()
        accountPickerVisible = true
    }
    fun toggleSelection(ids: List<Long>) {
        val selected = selectedCallIds.toSet()
        selectedCallIds = if (ids.all { it in selected }) selectedCallIds.filterNot { it in ids }
            else (selectedCallIds + ids).distinct()
    }
    fun copySelected() {
        if (!DeviceAccess.read(context).history) { message("Call history access changed. Please review Settings."); return }
        val numbers = selectedHistoryNumbers(recents, selectedCallIds.toSet())
        if (numbers.isEmpty()) { message("The selection has no available phone numbers."); return }
        runCatching {
            val clipboard = checkNotNull(context.getSystemService(ClipboardManager::class.java))
            clipboard.setPrimaryClip(ClipData.newPlainText("Selected phone numbers", numbers.joinToString("\n")))
        }.onSuccess { if (Build.VERSION.SDK_INT < 33) message("Copied ${numbers.size} phone numbers.") }
            .onFailure { message("These numbers could not be copied. Try a smaller selection.") }
    }
    fun shareSelected() {
        if (!DeviceAccess.read(context).history) { message("Call history access changed. Please review Settings."); return }
        val numbers = selectedHistoryNumbers(recents, selectedCallIds.toSet())
        if (numbers.isEmpty()) { message("The selection has no available phone numbers."); return }
        val share = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, numbers.joinToString("\n"))
        runCatching { context.startActivity(Intent.createChooser(share, "Share selected numbers")) }
            .onFailure { message("Sharing is unavailable. Try copying a smaller selection instead.") }
    }

    fun clearEditorFocus() {
        // An editor behind a dialog must not reclaim focus and pull the list
        // back to its search field when the dialog closes.
        focusManager.clearFocus(force = true)
        keyboardController?.hide()
    }
    fun closeContactDetails() {
        if (contactDeleteBusy) return
        contactDeleteGeneration++
        detailContact = null
        contactDeleteRequest = null
        numberDeleteRequest = null
        contactDeleteError = null
        contactPermissionTarget = null
        contactPermissionResume = null
    }
    fun showContactDetails(contact: ContactEntry) {
        if (contactDeleteBusy) return
        invalidateOutgoingRequest()
        clearEditorFocus()
        contactDeleteGeneration++
        detailCallId = null
        accountPickerVisible = false
        contactDeleteRequest = null
        numberDeleteRequest = null
        contactDeleteError = null
        contactPermissionTarget = null
        contactPermissionResume = null
        detailContact = contact
    }
    fun requestNumberDelete(entry: ContactEntry) {
        if (contactDeleteBusy || loadingContacts) return
        invalidateOutgoingRequest()
        clearEditorFocus()
        contactDeleteRequest = null
        numberDeleteRequest = null
        contactDeleteError = null
        val current = contacts.firstOrNull {
            it.id == entry.id && it.lookupKey == entry.lookupKey &&
                it.phoneDataId == entry.phoneDataId && it.rawContactId == entry.rawContactId &&
                it.number == entry.number
        }
        if (current == null || !DeviceAccess.read(context).contacts) {
            contactDeleteError = "This phone number changed. Refresh Contacts or use Edit contact."
            refreshAccess()
            return
        }
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.WRITE_CONTACTS) != PackageManager.PERMISSION_GRANTED) {
            numberWriteRequest.launch(Manifest.permission.WRITE_CONTACTS)
            return
        }
        val generation = ++contactDeleteGeneration
        contactDeleteBusy = true
        scope.launch {
            try {
                val reviewed = ContactNumberDeletion.prepare(context, current)
                if (generation != contactDeleteGeneration || detailContact?.id != current.id ||
                    detailContact?.lookupKey != current.lookupKey) return@launch
                reviewed.onSuccess { numberDeleteRequest = it }
                    .onFailure { contactDeleteError = it.message ?: "Cannot safely remove this number. Use Edit contact." }
            } finally {
                if (generation == contactDeleteGeneration) contactDeleteBusy = false
            }
        }
    }
    fun cancelNumberDelete() {
        if (contactDeleteBusy) return
        contactDeleteGeneration++
        numberDeleteRequest = null
        contactDeleteError = null
    }
    fun confirmNumberDelete() {
        val request = numberDeleteRequest ?: return
        if (contactDeleteBusy || detailContact?.id != request.contactId) return
        val generation = ++contactDeleteGeneration
        contactDeleteBusy = true
        scope.launch {
            try {
                val result = ContactNumberDeletion.deleteConfirmed(context, request)
                if (generation != contactDeleteGeneration) return@launch
                numberDeleteRequest = null
                if (result.status == ContactNumberDeleteStatus.DELETED) {
                    val remaining = contacts.filterNot {
                        it.id == request.contactId && it.phoneDataId == request.dataId
                    }
                    val newIndex = withContext(Dispatchers.Default) { IndexedContactDirectory.build(remaining) }
                    indexedContacts = IndexedContacts(remaining, newIndex)
                    detailContact = remaining.firstOrNull { it.id == request.contactId }
                    contactDeleteError = null
                    message("Removed only ${request.number}; other saved numbers are kept.")
                } else {
                    contactDeleteError = result.message
                    message(result.message)
                }
            } finally {
                // Refresh from the real provider even if its IPC result was ambiguous.
                refreshAccess()
                if (generation == contactDeleteGeneration) contactDeleteBusy = false
            }
        }
    }
    fun requestContactDelete(contact: ContactEntry) {
        if (contactDeleteBusy || loadingContacts || contactPermissionTarget != null) return
        invalidateOutgoingRequest()
        clearEditorFocus()
        contactDeleteRequest = null
        numberDeleteRequest = null
        contactDeleteError = null
        val current = contacts.firstOrNull {
            it.id == contact.id && it.lookupKey == contact.lookupKey && it.number == contact.number
        }
        if (current == null || !DeviceAccess.read(context).contacts) {
            contactDeleteError = "This contact changed or is unavailable. Refresh Contacts and try again."
            refreshAccess()
            return
        }
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.WRITE_CONTACTS) != PackageManager.PERMISSION_GRANTED) {
            contactPermissionTarget = current
            contactWriteRequest.launch(Manifest.permission.WRITE_CONTACTS)
            return
        }
        val generation = ++contactDeleteGeneration
        contactDeleteBusy = true
        scope.launch {
            try {
                val prepared = ContactDeletion.prepare(context, current)
                if (generation != contactDeleteGeneration || detailContact?.id != current.id || detailContact?.lookupKey != current.lookupKey) return@launch
                prepared.onSuccess { contactDeleteRequest = it }
                    .onFailure { contactDeleteError = it.message ?: "This contact could not be checked. Please try again." }
            } finally {
                if (generation == contactDeleteGeneration) contactDeleteBusy = false
            }
        }
    }
    fun cancelContactDelete() {
        if (contactDeleteBusy) return
        contactDeleteGeneration++
        contactDeleteRequest = null
        contactDeleteError = null
    }
    fun confirmContactDelete() {
        val request = contactDeleteRequest ?: return
        if (contactDeleteBusy || detailContact?.id != request.contactId) return
        val generation = ++contactDeleteGeneration
        contactDeleteBusy = true
        scope.launch {
            try {
                val result = ContactDeletion.deleteConfirmed(context, request)
                if (generation != contactDeleteGeneration) return@launch
                contactDeleteRequest = null
                if (result.status == ContactDeleteStatus.DELETED) {
                    val remaining = contacts.filterNot { it.id == request.contactId }
                    indexedContacts = IndexedContacts(remaining, IndexedContactDirectory.build(remaining))
                    if (request.contactId in preferences.favoriteContactIds) {
                        runCatching { preferences.toggleFavorite(request.contactId) }
                    }
                    detailContact = null
                    contactDeleteError = null
                    message("Contact deleted. Call history is kept.")
                } else {
                    contactDeleteError = result.message
                    message(result.message)
                }
            } finally {
                // Provider IPC may commit before cancellation or a new intent arrives.
                // Always reload; neither an interrupted response nor stale UI implies no change.
                refreshAccess()
                if (generation == contactDeleteGeneration) contactDeleteBusy = false
            }
        }
    }
    fun editNumber(number: String) {
        if (number.isBlank()) return
        clearEditorFocus()
        // Editing a history number must never continue a previous pending call.
        invalidateOutgoingRequest()
        accountPickerVisible = false
        detailCallId = null
        selectionMode = false
        selectedCallIds = emptyList()
        search = ""
        searchOpen = false
        digits = number
        destination = Destination.KEYPAD
    }
    fun manageSpeedDial(slot: Int? = null) {
        invalidateOutgoingRequest()
        clearEditorFocus()
        accountPickerVisible = false
        speedDialAssignments = speedDialPreferences.load()
        speedDialInitialSlot = slot
        speedDialVisible = true
    }
    fun useSpeedDial(slot: Int) {
        if (slot !in 2..9 || digits.isNotEmpty()) return
        val shown = speedDialAssignments[slot]
        val current = speedDialPreferences.load()[slot]
        if (shown == null || current == null || current != shown) {
            manageSpeedDial(slot)
            if (shown != null) message("This speed dial changed. Review its number before calling.")
            return
        }
        digits = current.number
        requestCall(current.number)
    }
    fun pasteNumber() {
        invalidateOutgoingRequest()
        val result = runCatching {
            val clipboard = checkNotNull(context.getSystemService(ClipboardManager::class.java))
            // Read only after the user's Paste action; do not coerce an arbitrary content URI.
            val clip = requireNotNull(clipboard.primaryClip) { "Copy a phone number first." }
            require(clip.itemCount == 1) { "Copy a single phone number first." }
            val text = requireNotNull(clip.getItemAt(0).text) { "The clipboard does not contain a phone number." }
            clipboardNumberDraft(text.toString())
        }
        result.onSuccess { editNumber(it) }.onFailure {
            message(it.message ?: "The number could not be pasted. Copy one phone number and try again.")
        }
    }
    fun saveDialedNumber() {
        invalidateOutgoingRequest()
        clearEditorFocus()
        ContactActions.saveNumber(context, digits).onFailure { message(it.message ?: "The contact editor could not open.") }
    }
    fun openSearch() {
        invalidateOutgoingRequest()
        selectionMode = false
        selectedCallIds = emptyList()
        searchOpen = true
    }
    fun closeSearch() {
        clearEditorFocus()
        invalidateOutgoingRequest()
        searchOpen = false
        search = ""
    }
    fun allowHistoryChanges() {
        access = DeviceAccess.read(context)
        if (!access.defaultPhone) {
            showSettings()
            message("Set S Caller Premium as your default phone app to change call history.")
        } else if (access.historyWrite) openSettings(applicationSettings(context))
        else historyWriteRequest.launch(Manifest.permission.WRITE_CALL_LOG)
    }
    fun requestDelete(ids: Collection<Long>) {
        if (deletingHistory) return
        invalidateOutgoingRequest()
        clearEditorFocus()
        access = DeviceAccess.read(context)
        if (!access.defaultPhone || !access.history) {
            showSettings()
            message("Default phone and Call history access are needed before deleting call entries.")
            return
        }
        val confirmed = ids.distinct().sorted()
        val available = recents.map { it.id }.toHashSet()
        if (loadingHistory || dataError != null || confirmed.isEmpty() || confirmed.any { it <= 0 || it !in available }) {
            message("Call history changed. Refresh and select the entries again.")
            return
        }
        pendingDeleteIds = confirmed
        detailCallId = null
        if (access.historyWrite) deleteConfirmationVisible = true
        else historyWriteRequest.launch(Manifest.permission.WRITE_CALL_LOG)
    }
    fun cancelDelete() {
        if (deletingHistory) return
        deleteConfirmationVisible = false
        pendingDeleteIds = emptyList()
    }
    fun confirmDelete() {
        if (deletingHistory) return
        val confirmed = pendingDeleteIds.toList()
        val available = recents.map { it.id }.toHashSet()
        if (loadingHistory || dataError != null || confirmed.isEmpty() || confirmed.any { it !in available }) {
            cancelDelete()
            message("Call history changed. Refresh and select the entries again.")
            return
        }
        deletingHistory = true
        scope.launch {
            try {
                val result = CallHistoryActions.deleteCalls(context, confirmed)
                val count = result.deletedCount
                val outcome = when {
                    result.completed && count == 0 -> "These call entries were already removed. History refreshed."
                    result.completed -> "Deleted $count call ${if (count == 1) "entry" else "entries"}."
                    result.outcomeUncertain -> "Deletion was interrupted. At least $count deletions confirmed; refresh history before trying again."
                    result.failure == CallLogDeleteFailure.DEFAULT_PHONE_REQUIRED -> "Deleted $count entries. Default phone access changed; review Settings."
                    result.failure == CallLogDeleteFailure.PERMISSION_REQUIRED -> "Deleted $count entries. Call history permission changed; review Settings."
                    else -> "Deleted $count entries. Remaining changes could not be completed; history refreshed."
                }
                message(outcome)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: RuntimeException) {
                message("Deletion could not be confirmed. Refresh history before trying again.")
            } finally {
                selectedCallIds = emptyList()
                selectionMode = false
                detailCallId = null
                pendingDeleteIds = emptyList()
                deleteConfirmationVisible = false
                deletingHistory = false
                refreshAccess()
            }
        }
    }

    BackHandler(enabled = destination == Destination.SETTINGS) { destination = previousDestination }
    BackHandler(enabled = selectionMode) { selectionMode = false; selectedCallIds = emptyList() }
    BackHandler(enabled = searchOpen) { closeSearch() }

    DisposableEffect(owner) {
        // The initial composition already reads access and starts the first provider refresh.
        // Skipping the initial ON_RESUME avoids cancelling and immediately restarting those queries.
        var firstResume = true
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                if (firstResume) firstResume = false
                else refreshAccess()
            }
        }
        owner.lifecycle.addObserver(observer)
        onDispose { owner.lifecycle.removeObserver(observer) }
    }
    LaunchedEffect(requestSequence) {
        if (requestSequence > 0) {
            invalidateOutgoingRequest()
            accountPickerVisible = false
            speedDialVisible = false
            toneSettingsVisible = false
            mergeSource = null
            searchOpen = false
            search = ""
            contactDeleteGeneration++
            detailContact = null
            contactDeleteRequest = null
            contactDeleteBusy = false
            contactPermissionTarget = null
            contactPermissionResume = null
        }
        if (requestedNumber != null) { digits = requestedNumber; destination = Destination.KEYPAD }
        else if (requestSequence > 0) destination = Destination.RECENTS
        if (requestSequence > 0) { selectionMode = false; selectedCallIds = emptyList(); detailCallId = null }
    }
    LaunchedEffect(refresh, access.calling, access.defaultPhone, phoneStateAllowed) {
        accounts = withContext(Dispatchers.IO) { DialerActions.availableAccounts(context) }
        networkSimDefaults = withContext(Dispatchers.IO) { NetworkSimDefaults.read(context) }
    }
    LaunchedEffect(settings.callingSim) {
        // Changing a saved SIM never authorizes an already-pending call.
        val request = pendingCall ?: choosingSimFor?.request
        if (request != null && request.simPreference != settings.callingSim) invalidateOutgoingRequest()
    }
    LaunchedEffect(pendingCall, access.calling, waitingPermission) {
        val request = pendingCall ?: return@LaunchedEffect
        if (!access.calling || waitingPermission) return@LaunchedEffect
        val emergency = withContext(Dispatchers.IO) { DialerActions.platformEmergencyNumber(context, request.number) }
        val available = withContext(Dispatchers.IO) { DialerActions.availableAccounts(context) }
        if (!currentRequest(request) || pendingCall != request) return@LaunchedEffect
        accounts = available
        pendingCall = null
        val canReadSims = ContextCompat.checkSelfPermission(context, Manifest.permission.READ_PHONE_STATE) == PackageManager.PERMISSION_GRANTED
        phoneStateAllowed = canReadSims
        when (val choice = resolveCallingSim(request.simPreference, available.map { it.key }, canReadSims, platformEmergency = emergency)) {
            CallingSimDecision.SystemDefault -> submitCall(request, null)
            is CallingSimDecision.Selected -> submitCall(request, available.first { it.key == choice.accountKey })
            CallingSimDecision.Choose -> choosingSimFor = OutgoingSimChoice(request, available.toList())
            CallingSimDecision.PermissionRequired -> {
                invalidateOutgoingRequest()
                accountPickerVisible = true
                message("Allow SIM access, then tap Call again.")
            }
            CallingSimDecision.SavedUnavailable -> {
                invalidateOutgoingRequest()
                accountPickerVisible = true
                message("Your saved calling SIM is unavailable. Choose a SIM, then tap Call again.")
            }
        }
    }
    LaunchedEffect(callState.message) {
        callState.message?.let { text ->
            snack.showSnackbar(text)
            if (CallController.state.value.message == text) CallController.clearMessage()
        }
    }
    LaunchedEffect(callState.calls) {
        outgoingDispatchGuard.observe(callState.calls.map { it.id }.toSet())
    }
    LaunchedEffect(refresh, access.contacts, access.history) {
        val generation = ++loadGeneration
        dataError = null
        contactsError = null
        historyIncomplete = false
        if (!access.contacts) indexedContacts = IndexedContacts(emptyList(), IndexedContactDirectory.EMPTY)
        if (!access.history) indexedRecents = IndexedRecents(emptyList(), IndexedCallHistory.EMPTY)
        loadingContacts = access.contacts
        loadingHistory = access.history

        if (access.history) launch {
            val cancellationSignal = CancellationSignal()
            val historyTask = providerScope.async {
                val fetched = ContactStore.recentCalls(context, cancellationSignal) { firstPage ->
                    val earlyIndex = withContext(Dispatchers.Default) { IndexedCallHistory.build(firstPage) }
                    withContext(Dispatchers.Main.immediate) {
                        if (loadGeneration == generation) {
                            indexedRecents = IndexedRecents(firstPage, earlyIndex)
                        }
                    }
                }
                val index = withContext(Dispatchers.Default) { IndexedCallHistory.build(fetched) }
                IndexedRecents(fetched, index)
            }
            try {
                val fresh = withTimeout(12_000L) { historyTask.await() }
                if (loadGeneration == generation) indexedRecents = fresh
            } catch (_: TimeoutCancellationException) {
                if (loadGeneration == generation) {
                    if (indexedRecents.calls.isEmpty())
                        dataError = "Call history took too long to load. Tap Try again, or check Call log access in Settings."
                    else historyIncomplete = true
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                if (loadGeneration == generation) {
                    if (indexedRecents.calls.isEmpty())
                        dataError = "Call history could not be read. Check phone permissions and tap Try again."
                    else historyIncomplete = true
                }
            } finally {
                cancellationSignal.cancel()
                historyTask.cancel()
                if (loadGeneration == generation) loadingHistory = false
            }
        }

        if (access.contacts) launch {
            val cancellationSignal = CancellationSignal()
            val contactTask = providerScope.async {
                val saved = ContactStore.contacts(context, cancellationSignal)
                val index = withContext(Dispatchers.Default) { IndexedContactDirectory.build(saved) }
                IndexedContacts(saved, index)
            }
            try {
                val fresh = withTimeout(12_000L) { contactTask.await() }
                if (loadGeneration == generation) indexedContacts = fresh
            } catch (_: TimeoutCancellationException) {
                if (loadGeneration == generation)
                    contactsError = "Contacts took too long to load. Tap Try again or check Contacts access."
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                if (loadGeneration == generation)
                    contactsError = "Contacts could not be read. Check permissions and tap Try again."
            } finally {
                cancellationSignal.cancel()
                contactTask.cancel()
                if (loadGeneration == generation) loadingContacts = false
            }
        }
    }
    LaunchedEffect(recents, access.history, loadingHistory) {
        if (!access.history) { selectionMode = false; selectedCallIds = emptyList(); detailCallId = null }
        else if (!loadingHistory) {
            val valid = recents.map { it.id }.toHashSet()
            selectedCallIds = selectedCallIds.filter { it in valid }
            if (detailCallId != null && detailCallId !in valid) detailCallId = null
        }
    }

    LaunchedEffect(contacts, access.contacts, loadingContacts) {
        val selected = detailContact ?: return@LaunchedEffect
        if (!access.contacts || (!loadingContacts && contacts.none { it.id == selected.id && it.lookupKey == selected.lookupKey })) {
            if (!contactDeleteBusy) closeContactDetails()
        }
    }
    LaunchedEffect(contactPermissionResume, loadingContacts) {
        val target = contactPermissionResume ?: return@LaunchedEffect
        if (loadingContacts) return@LaunchedEffect
        contactPermissionResume = null
        if (detailContact?.id == target.id && detailContact?.lookupKey == target.lookupKey) {
            val current = contacts.firstOrNull { it.id == target.id && it.lookupKey == target.lookupKey && it.number == target.number }
            if (current != null) requestContactDelete(current)
            else contactDeleteError = "This contact changed. Review its details before deleting."
        }
    }

    val selectedContact = detailContact
    if (selectedContact != null && access.contacts) {
        val numbers = contacts.filter { it.id == selectedContact.id && it.lookupKey == selectedContact.lookupKey }
        val current = numbers.firstOrNull { it.number == selectedContact.number } ?: numbers.firstOrNull() ?: selectedContact
        ContactDetailsSheet(current, numbers,
            onCall = { number -> closeContactDetails(); requestCall(number) },
            onMessage = { number -> composeMessage(number) },
            onEdit = { cancelContactDelete(); clearEditorFocus(); editPhoto(current) },
            onDelete = { requestContactDelete(current) },
            onMerge = { mergeSource = current; mergeError = null; closeContactDetails() },
            onAddNumber = { closeContactDetails(); editPhoto(current) },
            onRemoveNumber = ::requestNumberDelete,
            onDismiss = ::closeContactDetails,
            busy = contactDeleteBusy || loadingContacts, errorMessage = contactDeleteError,
            hasCustomPoster = remember(current, numbers, posterRevision) {
                numbers.any { posterStore.get(it.number) != null }
            },
            posterOptions = remember(current, numbers, posterRevision) {
                val chosenNumbers = (listOf(current.number) + numbers.map { it.number })
                    .filter(String::isNotBlank).distinct()
                chosenNumbers.map(posterStore::options).firstOrNull { it != CallerPosterOptions() }
                    ?: CallerPosterOptions()
            },
            onPosterOptions = { chosen ->
                val allNumbers = (numbers.map { it.number } + current.number)
                    .filter(String::isNotBlank).distinct()
                if (posterStore.setOptions(allNumbers, chosen)) {
                    posterRevision++
                } else message("Could not save poster settings for this contact.")
            },
            onChoosePoster = {
                val allNumbers = (numbers.map { it.number } + current.number).filter(String::isNotBlank).distinct()
                pendingPosterNumbers = allNumbers
                runCatching { posterPicker.launch(arrayOf("image/*")) }
                    .onFailure { pendingPosterNumbers = emptyList(); message("Gallery could not be opened.") }
            },
            onClearPoster = {
                (numbers.map { it.number } + current.number).distinct().forEach(posterStore::remove)
                posterRevision++
                message("Custom poster removed; contact photo will be used.")
            })
    }
    mergeSource?.let { source ->
        ContactMergeSheet(source, contacts, mergeBusy, mergeError,
            onConfirm = { other ->
                if (!mergeBusy) {
                    if (ContextCompat.checkSelfPermission(context, Manifest.permission.WRITE_CONTACTS) != PackageManager.PERMISSION_GRANTED) {
                        mergeError = "Allow Contacts changes, then confirm again."
                        mergeWriteRequest.launch(Manifest.permission.WRITE_CONTACTS)
                    } else {
                        mergeBusy = true
                        mergeError = null
                        scope.launch {
                            try {
                                ContactMerge.mergeConfirmed(context, source, other)
                                    .onSuccess {
                                        mergeSource = null
                                        message("Contacts joined. Refreshing saved numbers.")
                                        refreshAccess()
                                    }.onFailure { mergeError = it.message ?: "Contacts could not be merged." }
                            } finally { mergeBusy = false }
                        }
                    }
                }
            },
            onDismiss = { if (!mergeBusy) { mergeSource = null; mergeError = null } },
        )
    }
    numberDeleteRequest?.let { request ->
        ContactNumberDeleteConfirmationDialog(request = request, busy = contactDeleteBusy,
            onConfirm = ::confirmNumberDelete, onCancel = ::cancelNumberDelete)
    }
    contactDeleteRequest?.let { request ->
        ContactDeleteConfirmationDialog(name = request.name, numbers = request.numbers,
            rawContactCount = request.rawContactCount, hasSyncedAccount = request.hasSyncedAccount,
            busy = contactDeleteBusy, onConfirm = ::confirmContactDelete, onCancel = ::cancelContactDelete)
    }

    val detailCall = if (access.history && dataError == null) recents.firstOrNull { it.id == detailCallId } else null
    if (detailCall != null) {
        val history = remember(recents, detailCall.id) { historyForRecord(recents, detailCall) }
        // A shared number can belong to several saved contacts. Only open an
        // editor when one contact ID is identified; never choose an arbitrary one.
        val contact = if (access.contacts) detailCall.visibleNumberKey()?.let { key ->
            contacts.filter { (it.canonicalNumber ?: historyNumberKey(it.number)) == key }.distinctBy { it.id }.singleOrNull()
        } else null
        CallHistoryDetailsSheet(detailCall, history, contact, onDismiss = { detailCallId = null },
            onCall = { detailCallId = null; requestCall(detailCall.number) },
            onMessage = { composeMessage(detailCall.number) },
            onEditNumber = { editNumber(detailCall.number) },
            onEditContact = contact?.let { saved -> { editPhoto(saved) } },
            onDeleteRecord = { requestDelete(listOf(it.id)) },
            onDeleteGroup = { requestDelete(history.map { it.id }) },
            onDeleteSelected = { ids -> requestDelete(ids) },
            onWhatsApp = { openSocial(SocialApp.WHATSAPP, detailCall.number) },
            onTelegram = { openSocial(SocialApp.TELEGRAM, detailCall.number) },
            callerFlagLabel = remember(detailCall.number, spamRevision) {
                spamReports.label(detailCall.number)?.displayName
            },
            onReportSpam = { spamReportPendingNumber = detailCall.number },
            onTrustCaller = {
                spamReports.report(detailCall.number, SpamCategory.TRUSTED)
                spamRevision++
                message("Caller marked trusted on this phone.")
            },
            onClearSpamFlag = {
                spamReports.clear(detailCall.number)
                spamRevision++
                message("Your local spam label was cleared.")
            },
        )
    }
    spamReportPendingNumber?.let { reportedNumber ->
        AlertDialog(
            onDismissRequest = { spamReportPendingNumber = null },
            title = { Text("Mark this number") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Your report stays on this device. It helps warn you next time but is not shared with other callers.")
                    listOf(
                        SpamCategory.SUSPECTED_SCAM,
                        SpamCategory.LOAN,
                        SpamCategory.TELEMARKETING,
                        SpamCategory.OTHER,
                    ).forEach { category ->
                        OutlinedButton(onClick = {
                            spamReports.report(reportedNumber, category)
                            spamRevision++
                            spamReportPendingNumber = null
                            message(category.displayName + " · saved locally")
                        }, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                            Text(category.displayName)
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { spamReportPendingNumber = null }) { Text("Done") } }
        )
    }

    if (deleteConfirmationVisible && pendingDeleteIds.isNotEmpty()) AlertDialog(
        onDismissRequest = ::cancelDelete,
        title = { Text(if (pendingDeleteIds.size == 1) "Delete this call?" else "Delete ${pendingDeleteIds.size} calls?") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("This permanently removes ${pendingDeleteIds.size} selected ${if (pendingDeleteIds.size == 1) "entry" else "entries"} from your phone's call history. Saved contacts are kept.")
                if (deletingHistory) Row(verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                    Spacer(Modifier.width(12.dp))
                    Text("Deleting selected calls…")
                }
            }
        },
        confirmButton = { TextButton(onClick = ::confirmDelete, enabled = !deletingHistory && !loadingHistory && dataError == null) { Text("Delete", color = MaterialTheme.colorScheme.error) } },
        dismissButton = { TextButton(onClick = ::cancelDelete, enabled = !deletingHistory) { Text("Cancel") } },
    )

    if (toneSettingsVisible) ToneSettingsSheet(
        callInProgress = callState.calls.isNotEmpty(),
        onDismiss = { toneSettingsVisible = false },
        onMessageAppSettings = {
            openMessageAppNotificationSettings(context).onFailure { message(it.message ?: "Messages settings could not be opened.") }
        },
    )

    if (speedDialVisible) SpeedDialSettingsSheet(
        assignments = speedDialAssignments,
        contacts = if (access.contacts) contacts else emptyList(),
        contactsAllowed = access.contacts,
        onAllowContacts = { permissionRequest.launch(arrayOf(Manifest.permission.READ_CONTACTS)) },
        onSave = { slot, entry ->
            invalidateOutgoingRequest()
            speedDialAssignments = withContext(Dispatchers.IO) {
                speedDialPreferences.set(slot, entry)
                speedDialPreferences.load().also { saved ->
                    check(saved[slot] == entry) { "Speed dial could not be verified." }
                }
            }
        },
        onDismiss = { speedDialVisible = false; speedDialInitialSlot = null },
        initialSlot = speedDialInitialSlot,
    )

    if (accountPickerVisible) CallingSimPreferenceSheet(
        current = settings.callingSim,
        accounts = accounts,
        phoneStatePermission = phoneStateAllowed,
        onPermission = { permissionRequest.launch(arrayOf(Manifest.permission.READ_PHONE_STATE)) },
        onSelect = { choice ->
            invalidateOutgoingRequest()
            preferences.callingSim = choice
            accountPickerVisible = false
        },
        onDismiss = { accountPickerVisible = false },
        onSimNetwork = { openSimNetworkSettings(context).onFailure { message(it.message ?: "SIM settings could not be opened.") } },
    )

    val selectedSocial = SocialApp.entries.firstOrNull { it.name == socialTarget }
    if (selectedSocial != null) AlertDialog(
        onDismissRequest = { socialTarget = null },
        title = { Text("Choose the number's country") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    "S Caller could not safely identify this number's country. " +
                    "Choose it once to open ${selectedSocial.title}; no need to type +91 manually.",
                    style = MaterialTheme.typography.bodyMedium
                )
                OutlinedTextField(
                    value = socialNumber, onValueChange = { socialNumber = it; socialError = null },
                    label = { Text("Phone number") }, placeholder = { Text("8085808586") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                    singleLine = true, modifier = Modifier.fillMaxWidth(),
                    isError = socialError != null,
                )
                TextButton(
                    onClick = { socialCountryPickerOpen = !socialCountryPickerOpen },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    val country = SocialCountryResolver.availableCountries()
                        .firstOrNull { it.first == socialCountry }?.second
                    Text(country?.let { "Country: $it ▾" } ?: "Select a country ▾")
                }
                if (socialCountryPickerOpen) {
                    OutlinedTextField(
                        value = socialCountrySearch,
                        onValueChange = { socialCountrySearch = it },
                        label = { Text("Search country or +code") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    LazyColumn(Modifier.heightIn(max = 210.dp)) {
                        val matches = SocialCountryResolver.availableCountries(socialCountrySearch)
                        items(matches, key = { it.first }) { (code, label) ->
                            TextButton(
                                onClick = {
                                    socialCountry = code
                                    socialCountryPickerOpen = false
                                    socialError = null
                                },
                                modifier = Modifier.fillMaxWidth()
                            ) { Text(label) }
                        }
                    }
                }
                socialError?.let {
                    Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                }
                if (selectedSocial == SocialApp.TELEGRAM) Text(
                    "Telegram phone lookup depends on the other person's privacy settings.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        },
        confirmButton = {
            TextButton(enabled = socialNumber.isNotBlank() && socialCountry != null, onClick = {
                SocialActions.openAutoChat(context, selectedSocial, socialNumber, socialCountry)
                    .onSuccess { socialTarget = null }
                    .onFailure { socialError = it.message ?: "Check the number and country, then try again." }
            }) { Text("Open ${selectedSocial.title}") }
        },
        dismissButton = { TextButton(onClick = { socialTarget = null }) { Text("Cancel") } },
    )

    val simChoice = choosingSimFor
    if (simChoice != null) AlertDialog(
        onDismissRequest = ::invalidateOutgoingRequest,
        title = { Text("Choose a SIM") },
        text = { Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(simChoice.request.number, color = MaterialTheme.colorScheme.onSurfaceVariant)
            simChoice.accounts.forEach { account -> OutlinedButton(onClick = {
                if (currentRequest(simChoice.request)) { choosingSimFor = null; submitCall(simChoice.request, account) }
            }, modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp)) {
                SIcon(Symbol.SIM); Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f).padding(vertical = 4.dp)) {
                    Text(account.label, style = MaterialTheme.typography.titleMedium)
                    if (account.detail.isNotBlank()) Text(account.detail, style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            } }
        } },
        confirmButton = {}, dismissButton = { TextButton(onClick = ::invalidateOutgoingRequest) { Text("Cancel") } },
    )

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        snackbarHost = { SnackbarHost(snack) },
        topBar = {
            if (searchOpen) ContactSearchHeader(search, onQueryChange = { search = it.take(120); invalidateOutgoingRequest() }, onClose = ::closeSearch)
            else Column(Modifier.statusBarsPadding().padding(horizontal = 16.dp, vertical = 4.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (destination == Destination.SETTINGS) {
                        IconButton(onClick = { destination = previousDestination }) { SIcon(Symbol.ARROW_BACK, description = "Back to calls") }
                        Text("Settings", style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
                    } else {
                        Box(Modifier.size(36.dp).clip(RoundedCornerShape(10.dp))) {
                            Image(painterResource(R.drawable.s_caller_icon_foreground), contentDescription = null,
                                modifier = Modifier.fillMaxSize(), contentScale = ContentScale.Fit)
                        }
                        Spacer(Modifier.width(10.dp))
                        Text("S Caller", style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
                        Surface(color = MaterialTheme.colorScheme.surfaceVariant, shape = RoundedCornerShape(6.dp)) { Text("PREMIUM", Modifier.padding(horizontal = 7.dp, vertical = 4.dp), color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.labelSmall) }
                        IconButton(onClick = ::showSettings) { SIcon(Symbol.SETTINGS, color = MaterialTheme.colorScheme.onSurfaceVariant, description = "Settings") }
                    }
                }
                if (callState.calls.isNotEmpty()) {
                    Spacer(Modifier.height(12.dp))
                    Surface(modifier = Modifier.fillMaxWidth().clickable { context.startActivity(Intent(context, CallActivity::class.java)) }, color = MaterialTheme.colorScheme.secondaryContainer, shape = RoundedCornerShape(16.dp)) {
                        Row(Modifier.padding(13.dp), verticalAlignment = Alignment.CenterVertically) { SIcon(Symbol.PHONE, color = MaterialTheme.colorScheme.onSecondaryContainer); Spacer(Modifier.width(10.dp)); Text("Return to call", color = MaterialTheme.colorScheme.onSecondaryContainer, modifier = Modifier.weight(1f), style = MaterialTheme.typography.labelLarge); SIcon(Symbol.CHEVRON, color = MaterialTheme.colorScheme.onSecondaryContainer) }
                    }
                }
            }
        },
        bottomBar = {
            if (!searchOpen && destination != Destination.SETTINGS) NavigationBar(containerColor = MaterialTheme.colorScheme.surface, tonalElevation = 0.dp) {
                Destination.entries.filter { it != Destination.SETTINGS }.forEach { target -> NavigationBarItem(selected = destination == target, onClick = { invalidateOutgoingRequest(); clearEditorFocus(); destination = target; search = ""; selectionMode = false; selectedCallIds = emptyList(); detailCallId = null }, icon = { SIcon(target.symbol, color = if (destination == target) MaterialTheme.colorScheme.onSecondaryContainer else MaterialTheme.colorScheme.onSurfaceVariant) }, label = { Text(target.title) }, colors = NavigationBarItemDefaults.colors(indicatorColor = MaterialTheme.colorScheme.secondaryContainer)) }
            }
        },
    ) { inner ->
        Box(Modifier.fillMaxSize().padding(inner)) {
            if (searchOpen) {
                val foundContacts = remember(indexedContacts, search, access.contacts) {
                    if (access.contacts) distinctPeopleCards(indexedContacts.index.search(search)) else emptyList()
                }
                val groupedHistory = if (access.history) indexedRecents.index.groups else emptyList()
                val historyByNumber = if (access.history) indexedRecents.index.byNumber else emptyMap()
                val foundContactIds = remember(foundContacts) { foundContacts.map { it.id }.toSet() }
                val foundContactKeys = remember(contacts, foundContactIds) {
                    contacts.asSequence().filter { it.id in foundContactIds }
                        .mapNotNull { it.canonicalNumber ?: historyNumberKey(it.number) }.toSet()
                }
                val otherGroups = remember(indexedRecents, foundContactKeys, search, access.history) {
                    if (access.history) indexedRecents.index.search(search, foundContactKeys) else emptyList()
                }
                LazyColumn(Modifier.fillMaxSize().imePadding().testTag("contact-search-results"),
                    contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 20.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    item { Text(if (settings.swipeEnabled) "Tap for details · swipe right to call, left to message" else "Tap a contact for details · phone button to call", style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(vertical = 6.dp)) }
                    if ((loadingContacts || loadingHistory) && foundContacts.isEmpty() && otherGroups.isEmpty()) item {
                        Text("Loading saved numbers…", modifier = Modifier.padding(20.dp),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    else if (dataError != null && foundContacts.isEmpty() && otherGroups.isEmpty()) item { ListNotice(Symbol.SHIELD, "Unable to load", dataError.orEmpty(), "Try again") { refresh++ } }
                    else {
                        if (!access.contacts || !access.history) item {
                            TextButton(onClick = ::showSettings) { Text("Manage contacts and call history access") }
                        }
                        if (foundContacts.isNotEmpty()) item { SearchSection("Saved contacts", foundContacts.size) }
                        items(foundContacts, key = { "search-contact:${it.id}:${it.number}" }, contentType = { "contact-search" }) { entry ->
                            val key = entry.canonicalNumber ?: historyNumberKey(entry.number)
                            val historyGroup = if (key != null) historyByNumber[key] else null
                            ContactSearchRow(entry, onCall = { digits = entry.number; requestCall(entry.number) },
                                onMessage = { composeMessage(entry.number) }, swipeEnabled = settings.swipeEnabled,
                                onDetails = { showContactDetails(entry) },
                                onEditNumber = { editNumber(entry.number) }, onEditContact = { editPhoto(entry) },
                                onHistory = historyGroup?.let { group -> { clearEditorFocus(); detailCallId = group.latest.id } })
                        }
                        if (otherGroups.isNotEmpty()) item { SearchSection("Call history", otherGroups.size) }
                        items(otherGroups, key = { "history-group:${it.key}" }, contentType = { "history-search" }) { group ->
                            Box(Modifier.testTag("history-group:${group.key}")) {
                                CallHistoryGroupCard(group, settings.swipeEnabled, false, false,
                                    onSelect = {}, onDetails = { clearEditorFocus(); detailCallId = group.latest.id },
                                    onCall = { requestCall(group.latest.number) }, onMessage = { composeMessage(group.latest.number) },
                                    onWhatsApp = { openSocial(SocialApp.WHATSAPP, group.latest.number) },
                                    onTelegram = { openSocial(SocialApp.TELEGRAM, group.latest.number) },
                                    onEditNumber = { editNumber(group.latest.number) }, onDeleteGroup = { requestDelete(group.ids) })
                            }
                        }
                        if (foundContacts.isEmpty() && otherGroups.isEmpty()) item {
                            ListNotice(Symbol.SEARCH, "No matching contacts or calls", "Try another name or phone number.")
                        }
                    }
                }
            } else when (destination) {
                Destination.KEYPAD -> {
                    val matches = remember(indexedContacts, digits, access.contacts) {
                        if (access.contacts) indexedContacts.index.keypad(digits) else emptyList()
                    }
                    val accountLabel = callingSimSummary(settings.callingSim, accounts, phoneStateAllowed)
                    val lastOutgoing = remember(recents, access.history) {
                        if (access.history) recents.asSequence().filter { it.type == CallLog.Calls.OUTGOING_TYPE && it.numberPresentation == android.telecom.TelecomManager.PRESENTATION_ALLOWED && keypadCallReady(it.number) }
                            .maxByOrNull { it.timestamp } else null
                    }
                    DialerKeypad(digits, { invalidateOutgoingRequest(); digits = it }, { requestCall(digits) }, settings.keypadHand,
                        matches = matches, onPickMatch = { invalidateOutgoingRequest(); digits = it.number }, contactsAllowed = access.contacts,
                        onAllowContacts = { permissionRequest.launch(arrayOf(Manifest.permission.READ_CONTACTS)) },
                        accountLabel = accountLabel, onChooseAccount = ::chooseAccount,
                        onMessage = { composeMessage(digits) },
                        onWhatsApp = { openSocial(SocialApp.WHATSAPP, digits) },
                        onTelegram = { openSocial(SocialApp.TELEGRAM, digits) },
                        onCallMatch = { digits = it.number; requestCall(it.number) }, onSearchContacts = ::openSearch,
                        speedDialAssignments = speedDialAssignments, onSpeedDial = ::useSpeedDial,
                        onManageSpeedDial = { manageSpeedDial() },
                        onPasteNumber = ::pasteNumber, onSaveNumber = ::saveDialedNumber,
                        onRedial = {
                            invalidateOutgoingRequest()
                            if (DeviceAccess.read(context).history && lastOutgoing != null) editNumber(lastOutgoing.number)
                            else message("Allow call history to use your last outgoing number.")
                        },
                        redialAvailable = lastOutgoing != null, keypadHaptics = settings.keypadHaptics,
                        swipeEnabled = settings.swipeEnabled,
                    )
                }
                Destination.SETTINGS -> SettingsScreen(access, settings, preferences, audioCapabilities,
                    onRole = ::requestRole,
                    onCallPermission = { permissionRequest.launch(arrayOf(Manifest.permission.CALL_PHONE, Manifest.permission.READ_PHONE_STATE)) },
                    onContacts = { permissionRequest.launch(arrayOf(Manifest.permission.READ_CONTACTS)) },
                    onHistory = { permissionRequest.launch(arrayOf(Manifest.permission.READ_CALL_LOG)) },
                    onNotifications = { if (Build.VERSION.SDK_INT >= 33 && !access.notifications) permissionRequest.launch(arrayOf(Manifest.permission.POST_NOTIFICATIONS)) else openSettings(notificationSettings(context)) },
                    onFullScreen = { openSettings(fullScreenSettings(context)) },
                    onIncomingChannel = { openSettings(incomingChannelSettings(context)) },
                    onAppSettings = { openSettings(applicationSettings(context)) },
                    onSimNetwork = { openSimNetworkSettings(context).onFailure { message(it.message ?: "SIM settings could not be opened.") } },
                    onCarrierSettings = { openCallingSettings(context).onFailure { message(it.message ?: "Open your phone's call settings.") } },
                    onHistoryChanges = ::allowHistoryChanges,
                    accounts = accounts,
                    phoneStatePermission = phoneStateAllowed,
                    onPhoneStatePermission = { permissionRequest.launch(arrayOf(Manifest.permission.READ_PHONE_STATE)) },
                    onChooseCallingSim = ::chooseAccount,
                    onManageSpeedDial = { manageSpeedDial() }, speedDialCount = speedDialAssignments.size,
                    networkSimDefaults = networkSimDefaults,
                    onSmsSim = { openSimNetworkSettings(context).onFailure { message(it.message ?: "Open your phone's SIM settings to choose the SMS SIM.") } },
                    onDataSim = { openSimNetworkSettings(context).onFailure { message(it.message ?: "Open your phone's SIM settings to choose the mobile data SIM.") } },
                    onManageTones = { invalidateOutgoingRequest(); clearEditorFocus(); toneSettingsVisible = true },
                    screeningRoleGranted = screeningActive,
                    onRequestScreeningRole = ::requestScreeningRole,
                )
                else -> {
                    val contactsPage = destination != Destination.RECENTS
                    val numberCounts = remember(contacts) { contacts.groupingBy { it.id }.eachCount() }
                    val availableContacts = remember(indexedContacts, access.contacts) {
                        if (access.contacts) distinctPeopleCards(contacts) else emptyList()
                    }
                    val availableRecents = if (access.history) recents else emptyList()
                    val favoriteContacts = remember(availableContacts, settings.favoriteContactIds) { availableContacts.filter { it.id in settings.favoriteContactIds } }
                    val shownContacts = when {
                        selectionMode && destination == Destination.RECENTS -> emptyList()
                        destination == Destination.CONTACTS -> availableContacts
                        destination == Destination.FAVORITES -> favoriteContacts
                        else -> emptyList()
                    }
                    val historyCounts = remember(availableRecents) { callHistoryCounts(availableRecents) }
                    val shownRecents = remember(availableRecents, historyFilter, destination) {
                        if (destination == Destination.RECENTS) filterCallHistory(availableRecents, historyFilter) else emptyList()
                    }
                    val shownGroups = remember(shownRecents, historyFilter, destination, indexedRecents) {
                        if (destination == Destination.RECENTS && historyFilter == CallHistoryFilter.ALL)
                            indexedRecents.index.groups
                        else groupCallHistory(shownRecents)
                    }
                    // Selection of 3,000+ records must not use repeated List.contains (O(n²)).
                    val selectedIdSet = remember(selectedCallIds) { selectedCallIds.toHashSet() }
                    val selectedNumbers = remember(recents, selectedIdSet) { selectedHistoryNumbers(recents, selectedIdSet) }
                    val pageLoading = if (contactsPage) loadingContacts else loadingHistory
                    val pageError = if (contactsPage) contactsError else dataError
                    val countLabel = when {
                        pageLoading -> if (contactsPage) "Loading contacts…" else "Loading recent calls…"
                        pageError != null -> "Refresh to load available records."
                        selectionMode -> "${shownGroups.size} numbers · ${shownRecents.size} calls"
                        destination == Destination.RECENTS && !access.history -> "Allow call history to see your recent calls."
                        contactsPage && !access.contacts -> "Allow Contacts to see your saved people."
                        destination == Destination.RECENTS -> "${shownGroups.size} numbers · ${shownRecents.size} calls"
                        else -> "${shownContacts.size} contacts · ${contacts.size} numbers"
                    }
                    LazyColumn(
                        Modifier.fillMaxSize().imePadding(),
                        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 24.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        item(key = "list-header") {
                            Column(Modifier.padding(horizontal = 4.dp, vertical = 4.dp)) {
                                Text(when {
                                    destination == Destination.RECENTS -> "Recent calls"
                                    destination == Destination.FAVORITES -> "Favorites"
                                    else -> "Contacts"
                                }, style = MaterialTheme.typography.headlineMedium)
                                Text(countLabel, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 3.dp, bottom = 12.dp))
                                OutlinedCard(onClick = ::openSearch, shape = RoundedCornerShape(16.dp),
                                    modifier = Modifier.fillMaxWidth().testTag("open-contact-search")) {
                                    Row(Modifier.fillMaxWidth().heightIn(min = 56.dp).padding(horizontal = 14.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                                        SIcon(Symbol.SEARCH, Modifier.size(22.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
                                        Spacer(Modifier.width(10.dp))
                                        Text("Search name or number", style = MaterialTheme.typography.bodyLarge,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    }
                                }
                                if (contactsPage) Text(if (settings.swipeEnabled) "Tap for details · swipe right to call, left to message" else "Tap a name for contact details", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 8.dp))
                                if (destination == Destination.RECENTS && access.history && !loadingHistory && dataError == null) {
                                    Spacer(Modifier.height(12.dp))
                                    CallHistoryFilters(historyCounts, historyFilter) { historyFilter = it; selectedCallIds = emptyList() }
                                    if (selectionMode) {
                                        Spacer(Modifier.height(10.dp))
                                        val allShownSelected = shownRecents.isNotEmpty() && shownRecents.all { it.id in selectedIdSet }
                                        CallHistorySelectionBar(selectedCallIds.size, selectedNumbers.size, allShownSelected,
                                            onSelectShown = { selectedCallIds = if (allShownSelected) emptyList() else shownRecents.map { it.id } },
                                            onCopy = ::copySelected, onShare = ::shareSelected,
                                            onCancel = { selectionMode = false; selectedCallIds = emptyList() },
                                            onDelete = { requestDelete(selectedCallIds) },
                                        )
                                    } else Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                        Text("Tap a name for call history", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
                                        TextButton(enabled = shownRecents.isNotEmpty(), onClick = { selectionMode = true; selectedCallIds = emptyList() }) { Text("Select") }
                                    }
                                }
                            }
                        }
                        if (destination == Destination.RECENTS && historyIncomplete) item(key = "older-history-retry") {
                            TextButton(onClick = { refresh++ }) {
                                Text("Some older calls could not finish loading · Retry")
                            }
                        }
                        when {
                            !(if (contactsPage) access.contacts else access.history) -> item(key = "permission") {
                                ListNotice(if (contactsPage) Symbol.CONTACTS else Symbol.RECENTS,
                                    if (contactsPage) "Keep your people close" else "Your calls, in one place",
                                    if (contactsPage) "Allow Contacts for saved names, photos and Favorites." else "Allow call history to see received, outgoing and missed calls.",
                                    if (contactsPage) "Allow contacts" else "Enable call history",
                                ) { if (!contactsPage && !access.defaultPhone) requestRole() else permissionRequest.launch(arrayOf(if (contactsPage) Manifest.permission.READ_CONTACTS else Manifest.permission.READ_CALL_LOG)) }
                            }
                            pageLoading && shownContacts.isEmpty() && shownGroups.isEmpty() -> item(key = "loading") {
                                // First frame stays interactive. No long-running center spinner on launch.
                                Text(if (contactsPage) "Loading your contacts…" else "Loading recent calls…",
                                    modifier = Modifier.fillMaxWidth().padding(28.dp),
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            pageError != null && shownContacts.isEmpty() && shownGroups.isEmpty() ->
                                item(key = "error") {
                                    ListNotice(Symbol.SHIELD, "Unable to load", pageError, "Try again") { refresh++ }
                                }
                            else -> {
                                if (shownContacts.isEmpty() && shownGroups.isEmpty()) item(key = "empty") {
                                    when {
                                        destination == Destination.FAVORITES -> ListNotice(Symbol.STAR, "Your closest people, one tap away", "Tap the star on a contact to add all their numbers here.", "Browse contacts") { destination = Destination.CONTACTS }
                                        destination == Destination.CONTACTS -> ListNotice(Symbol.CONTACTS, "Your contacts will appear here", "Save a contact in your phone's Contacts app to get started.")
                                        destination == Destination.RECENTS && historyFilter != CallHistoryFilter.ALL -> ListNotice(Symbol.RECENTS, "No ${historyFilter.title.lowercase()} calls", "Choose All to see other available call types.", "Show all calls") { historyFilter = CallHistoryFilter.ALL }
                                        else -> ListNotice(Symbol.RECENTS, "A fresh start", "Your recent calls appear here after your first conversation.", "Open keypad") { destination = Destination.KEYPAD; selectionMode = false }
                                    }
                                }
                                items(shownContacts, key = { "contact:${it.id}" }, contentType = { "contact-card" }) { entry ->
                                    ContactCard(entry, entry.id in settings.favoriteContactIds, numberCounts[entry.id] ?: 1, settings.swipeEnabled,
                                        onCall = { requestCall(entry.number) }, onMessage = { composeMessage(entry.number) },
                                        onDetails = { showContactDetails(entry) },
                                        onEditPhoto = { editPhoto(entry) }, onFavorite = { toggleFavorite(entry) },
                                        onWhatsApp = { openSocial(SocialApp.WHATSAPP, entry.number) }, onTelegram = { openSocial(SocialApp.TELEGRAM, entry.number) },
                                    )
                                }
                                items(shownGroups, key = { "history-group:${it.key}" }, contentType = { "call-group" }) { group ->
                                    Column(Modifier.testTag("history-group:${group.key}")) {
                                    val selectedInGroup = group.ids.count { it in selectedIdSet }
                                    if (selectionMode && selectedInGroup in 1 until group.ids.size) Text(
                                        "$selectedInGroup of ${group.ids.size} calls selected", style = MaterialTheme.typography.labelSmall,
                                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp))
                                    CallHistoryGroupCard(group, settings.swipeEnabled,
                                        selectionMode = selectionMode && destination == Destination.RECENTS,
                                        selected = group.ids.all { it in selectedIdSet },
                                        onSelect = { toggleSelection(group.ids) }, onDetails = { clearEditorFocus(); detailCallId = group.latest.id },
                                        onEditNumber = { editNumber(group.latest.number) },
                                        onDeleteGroup = { requestDelete(group.ids) },
                                        onCall = { requestCall(group.latest.number) }, onMessage = { composeMessage(group.latest.number) },
                                        onWhatsApp = { openSocial(SocialApp.WHATSAPP, group.latest.number) }, onTelegram = { openSocial(SocialApp.TELEGRAM, group.latest.number) },
                                    )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SearchSection(title: String, count: Int) {
    Text("$title · $count", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(horizontal = 4.dp, vertical = 8.dp))
}

@Composable
private fun ListNotice(symbol: Symbol, title: String, detail: String, action: String? = null, onAction: () -> Unit = {}) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 32.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Surface(shape = CircleShape, color = MaterialTheme.colorScheme.surfaceVariant) { SIcon(symbol, Modifier.padding(21.dp).size(32.dp), MaterialTheme.colorScheme.primary) }
        Spacer(Modifier.height(24.dp))
        Text(title, style = MaterialTheme.typography.titleLarge, textAlign = TextAlign.Center)
        Spacer(Modifier.height(10.dp))
        Text(detail, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
        if (action != null) {
            Spacer(Modifier.height(20.dp))
            FilledTonalButton(onClick = onAction, modifier = Modifier.heightIn(min = 48.dp)) { Text(action) }
        }
    }
}
