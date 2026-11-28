package com.scaller.premium

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.telecom.PhoneAccountHandle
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
import com.scaller.premium.telecom.SocialActions
import com.scaller.premium.telecom.SocialApp
import com.scaller.premium.ui.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class MainActivity : ComponentActivity() {
    private var requestedNumber by mutableStateOf<String?>(null)
    private var requestSequence by mutableIntStateOf(0)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        readDialIntent(intent)
        setContent { DialerApp(this, requestedNumber, requestSequence) }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        readDialIntent(intent)
    }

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
        DialerContent(requestedNumber, requestSequence, settings, preferences)
    }
}

private fun Color.luminanceValue(): Float = red * .2126f + green * .7152f + blue * .0722f

@Composable
private fun DialerContent(requestedNumber: String?, requestSequence: Int, settings: AppSettings, preferences: AppPreferences) {
    val context = LocalContext.current
    val focusManager = LocalFocusManager.current
    val keyboardController = LocalSoftwareKeyboardController.current
    val scope = rememberCoroutineScope()
    val owner = LocalLifecycleOwner.current
    val snack = remember { SnackbarHostState() }
    var destination by rememberSaveable { mutableStateOf(Destination.RECENTS) }
    var previousDestination by rememberSaveable { mutableStateOf(Destination.RECENTS) }
    var access by remember { mutableStateOf(DeviceAccess.read(context)) }
    var refresh by remember { mutableIntStateOf(0) }
    var digits by rememberSaveable { mutableStateOf("") }
    var search by rememberSaveable { mutableStateOf("") }
    var contacts by remember { mutableStateOf<List<ContactEntry>>(emptyList()) }
    var recents by remember { mutableStateOf<List<RecentCall>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var dataError by remember { mutableStateOf<String?>(null) }
    var pendingCall by rememberSaveable { mutableStateOf<String?>(null) }
    var waitingPermission by rememberSaveable { mutableStateOf(false) }
    var choosingSimFor by rememberSaveable { mutableStateOf<String?>(null) }
    var accounts by remember { mutableStateOf<List<DialerAccount>>(emptyList()) }
    var preferredAccount by rememberSaveable { mutableStateOf<PhoneAccountHandle?>(null) }
    var accountPickerVisible by rememberSaveable { mutableStateOf(false) }
    var historyFilter by rememberSaveable { mutableStateOf(CallHistoryFilter.ALL) }
    var selectionMode by rememberSaveable { mutableStateOf(false) }
    var selectedCallIds by rememberSaveable { mutableStateOf(emptyList<Long>()) }
    var detailCallId by rememberSaveable { mutableStateOf<Long?>(null) }
    var pendingDeleteIds by rememberSaveable { mutableStateOf(emptyList<Long>()) }
    var deleteConfirmationVisible by rememberSaveable { mutableStateOf(false) }
    var deletingHistory by remember { mutableStateOf(false) }
    var socialTarget by rememberSaveable { mutableStateOf<String?>(null) }
    var socialNumber by rememberSaveable { mutableStateOf("") }
    var socialError by rememberSaveable { mutableStateOf<String?>(null) }
    val audioCapabilities = remember(refresh) { AudioCapabilities.read(context) }
    val callState by CallController.state.collectAsStateWithLifecycle()

    fun message(text: String) { scope.launch { snack.showSnackbar(text) } }
    fun refreshAccess() { access = DeviceAccess.read(context); refresh++ }
    val permissionRequest = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        refreshAccess()
        if (waitingPermission) {
            waitingPermission = false
            if (!access.calling) { pendingCall = null; message("Calling permission is needed to place a call. You can allow it in app settings.") }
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
    fun openSettings(intent: Intent) {
        runCatching { settingsRequest.launch(intent) }.onFailure { message("This settings screen is unavailable. Open S Caller Premium in your phone's app settings.") }
    }
    fun requestRole() {
        val intent = defaultPhoneRequest(context)
        if (intent != null) openSettings(intent) else message("This device does not offer the default phone app role.")
    }
    fun showSettings() {
        if (destination != Destination.SETTINGS) previousDestination = destination
        destination = Destination.SETTINGS
        search = ""
        selectionMode = false
        selectedCallIds = emptyList()
        detailCallId = null
    }
    fun requestCall(number: String) {
        if (number.isBlank()) { message("Enter a phone number first."); return }
        access = DeviceAccess.read(context)
        if (!access.defaultPhone) { showSettings(); message("Set S Caller Premium as your phone app before calling."); return }
        pendingCall = number
        if (!access.calling) {
            waitingPermission = true
            permissionRequest.launch(arrayOf(Manifest.permission.CALL_PHONE))
        }
    }
    fun placeCall(number: String, account: DialerAccount? = null) {
        access = DeviceAccess.read(context)
        if (!access.defaultPhone || !access.calling) { showSettings(); message("Calling access changed. Review setup and try again."); return }
        val onResult: (Result<Unit>) -> Unit = { result -> result.onFailure { message(it.message ?: "The call could not be placed. Check SIM and calling permissions.") } }
        if (CallController.state.value.calls.isNotEmpty()) {
            // Core classifies emergency/unknown numbers before ordinary add-call gating.
            // Never disable a dialed emergency merely because an existing call is busy.
            CallController.placeAdditionalCall(context, number, account?.handle, onResult)
        } else onResult(DialerActions.placeCall(context, number, account?.handle))
    }
    fun composeMessage(number: String) {
        DialerActions.composeMessage(context, number).onFailure {
            message(it.message ?: "Could not open a messaging app.")
        }
    }
    fun openSocial(app: SocialApp, number: String) {
        if (SocialActions.needsCountryCode(number)) {
            socialTarget = app.name
            socialNumber = number
            socialError = null
        } else SocialActions.openChat(context, app, number).onFailure { message(it.message ?: "This chat could not be opened.") }
    }
    fun editPhoto(contact: ContactEntry) {
        ContactActions.editContact(context, contact).onFailure { message(it.message ?: "The contact editor could not be opened.") }
    }
    fun toggleFavorite(contact: ContactEntry) {
        runCatching { preferences.toggleFavorite(contact.id) }.onFailure { message(it.message ?: "This contact could not be added to Favorites.") }
    }
    fun chooseAccount() {
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.READ_PHONE_STATE) != PackageManager.PERMISSION_GRANTED) {
            permissionRequest.launch(arrayOf(Manifest.permission.READ_PHONE_STATE))
        } else if (accounts.isEmpty()) message("No calling accounts are available. Check SIM & network settings.")
        else accountPickerVisible = true
    }
    fun toggleSelection(id: Long) {
        selectedCallIds = if (id in selectedCallIds) selectedCallIds - id else selectedCallIds + id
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
    fun editNumber(number: String) {
        if (number.isBlank()) return
        clearEditorFocus()
        // Editing a history number must never continue a previous pending call.
        pendingCall = null
        waitingPermission = false
        choosingSimFor = null
        accountPickerVisible = false
        detailCallId = null
        selectionMode = false
        selectedCallIds = emptyList()
        search = ""
        digits = number.take(100)
        destination = Destination.KEYPAD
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
        clearEditorFocus()
        access = DeviceAccess.read(context)
        if (!access.defaultPhone || !access.history) {
            showSettings()
            message("Default phone and Call history access are needed before deleting call entries.")
            return
        }
        val confirmed = ids.distinct().sorted()
        val available = recents.map { it.id }.toHashSet()
        if (loading || dataError != null || confirmed.isEmpty() || confirmed.any { it <= 0 || it !in available }) {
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
        if (loading || dataError != null || confirmed.isEmpty() || confirmed.any { it !in available }) {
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

    DisposableEffect(owner) {
        val observer = LifecycleEventObserver { _, event -> if (event == Lifecycle.Event.ON_RESUME) refreshAccess() }
        owner.lifecycle.addObserver(observer)
        onDispose { owner.lifecycle.removeObserver(observer) }
    }
    LaunchedEffect(requestSequence) {
        if (requestedNumber != null) { digits = requestedNumber; destination = Destination.KEYPAD }
        else if (requestSequence > 0) destination = Destination.RECENTS
        if (requestSequence > 0) { selectionMode = false; selectedCallIds = emptyList(); detailCallId = null }
    }
    LaunchedEffect(refresh, access.calling, access.defaultPhone) {
        accounts = withContext(Dispatchers.IO) { DialerActions.availableAccounts(context) }
        if (preferredAccount != null && accounts.none { it.handle == preferredAccount }) preferredAccount = null
    }
    LaunchedEffect(pendingCall, access.calling, waitingPermission) {
        val number = pendingCall ?: return@LaunchedEffect
        if (!access.calling || waitingPermission) return@LaunchedEffect
        accounts = withContext(Dispatchers.IO) { DialerActions.availableAccounts(context) }
        val chosen = accounts.firstOrNull { it.handle == preferredAccount }
        // Consume the effect key only after suspension, otherwise recomposition cancels the pending call.
        pendingCall = null
        if (chosen != null) placeCall(number, chosen)
        else if (accounts.size > 1) choosingSimFor = number else placeCall(number, accounts.firstOrNull())
    }
    LaunchedEffect(refresh, access.contacts, access.history) {
        dataError = null
        if (!access.contacts) contacts = emptyList()
        if (!access.history) recents = emptyList()
        loading = true
        deviceQuery {
            val saved = if (access.contacts) ContactStore.contacts(context) else emptyList()
            val history = if (access.history) ContactStore.recentCalls(context) else emptyList()
            saved to history
        }.onSuccess { (saved, history) -> contacts = saved; recents = history; dataError = null }
            .onFailure { dataError = "Contacts and call history could not be loaded. Check access and try again." }
        loading = false
    }
    LaunchedEffect(recents, access.history, loading) {
        if (!access.history) { selectionMode = false; selectedCallIds = emptyList(); detailCallId = null }
        else if (!loading) {
            val valid = recents.map { it.id }.toHashSet()
            selectedCallIds = selectedCallIds.filter { it in valid }
            if (detailCallId != null && detailCallId !in valid) detailCallId = null
        }
    }

    val detailCall = if (access.history && dataError == null) recents.firstOrNull { it.id == detailCallId } else null
    if (detailCall != null) {
        val history = remember(recents, detailCall.id) { historyForRecord(recents, detailCall) }
        // A shared number can belong to several saved contacts. Only open an
        // editor when one contact ID is identified; never choose an arbitrary one.
        val contact = if (access.contacts) detailCall.visibleNumberKey()?.let { key ->
            contacts.filter { historyNumberKey(it.number) == key }.distinctBy { it.id }.singleOrNull()
        } else null
        CallHistoryDetailsSheet(detailCall, history, contact, onDismiss = { detailCallId = null },
            onCall = { detailCallId = null; requestCall(detailCall.number) },
            onMessage = { composeMessage(detailCall.number) },
            onEditNumber = { editNumber(detailCall.number) },
            onDelete = { requestDelete(listOf(detailCall.id)) },
            onEditContact = contact?.let { saved -> { editPhoto(saved) } },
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
        confirmButton = { TextButton(onClick = ::confirmDelete, enabled = !deletingHistory && !loading && dataError == null) { Text("Delete", color = MaterialTheme.colorScheme.error) } },
        dismissButton = { TextButton(onClick = ::cancelDelete, enabled = !deletingHistory) { Text("Cancel") } },
    )

    if (accountPickerVisible) AlertDialog(
        onDismissRequest = { accountPickerVisible = false }, title = { Text("Calling account") },
        text = { Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = { preferredAccount = null; accountPickerVisible = false }, modifier = Modifier.fillMaxWidth()) { Text(if (accounts.size > 1) "Ask for SIM each call" else "System default") }
            accounts.forEach { account -> OutlinedButton(onClick = { preferredAccount = account.handle; accountPickerVisible = false }, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                SIcon(Symbol.SIM, Modifier.size(18.dp)); Spacer(Modifier.width(8.dp)); Text(account.label)
            } }
        } }, confirmButton = {}, dismissButton = { TextButton(onClick = { accountPickerVisible = false }) { Text("Cancel") } },
    )

    val selectedSocial = SocialApp.entries.firstOrNull { it.name == socialTarget }
    if (selectedSocial != null) AlertDialog(
        onDismissRequest = { socialTarget = null },
        title = { Text("Include country code") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("Enter the full international number to open ${selectedSocial.title}. Your saved contact stays unchanged.")
                OutlinedTextField(
                    value = socialNumber, onValueChange = { socialNumber = it.take(50); socialError = null },
                    label = { Text("Phone number") }, placeholder = { Text("+1 555 123 0001") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone), singleLine = true,
                    isError = socialError != null,
                )
                socialError?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error) }
                if (selectedSocial == SocialApp.TELEGRAM) Text("Telegram lookup depends on the person's privacy settings.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        },
        confirmButton = { TextButton(enabled = socialNumber.isNotBlank(), onClick = {
            SocialActions.openChat(context, selectedSocial, socialNumber)
                .onSuccess { socialTarget = null }
                .onFailure { socialError = it.message ?: "Check the number and try again." }
        }) { Text("Open ${selectedSocial.title}") } },
        dismissButton = { TextButton(onClick = { socialTarget = null }) { Text("Cancel") } },
    )

    if (choosingSimFor != null) AlertDialog(
        onDismissRequest = { choosingSimFor = null },
        title = { Text("Choose a SIM") },
        text = { Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(choosingSimFor.orEmpty(), color = MaterialTheme.colorScheme.onSurfaceVariant)
            accounts.forEach { account -> OutlinedButton(onClick = { val number = choosingSimFor; choosingSimFor = null; if (number != null) placeCall(number, account) }, modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp)) { SIcon(Symbol.SIM); Spacer(Modifier.width(12.dp)); Text(account.label) } }
        } },
        confirmButton = {}, dismissButton = { TextButton(onClick = { choosingSimFor = null }) { Text("Cancel") } },
    )

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        snackbarHost = { SnackbarHost(snack) },
        topBar = {
            Column(Modifier.statusBarsPadding().padding(horizontal = 20.dp, vertical = 8.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (destination == Destination.SETTINGS) {
                        IconButton(onClick = { destination = previousDestination }) { SIcon(Symbol.ARROW_BACK, description = "Back to calls") }
                        Text("Settings", style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
                    } else {
                        Box(Modifier.size(40.dp).clip(RoundedCornerShape(12.dp))) {
                            Image(painterResource(R.drawable.s_caller_icon_foreground), contentDescription = null,
                                modifier = Modifier.fillMaxSize(), contentScale = ContentScale.Fit)
                        }
                        Spacer(Modifier.width(10.dp))
                        Text("S Caller", style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
                        Surface(color = MaterialTheme.colorScheme.primaryContainer, shape = RoundedCornerShape(6.dp)) { Text("PREMIUM", Modifier.padding(horizontal = 9.dp, vertical = 5.dp), color = MaterialTheme.colorScheme.onPrimaryContainer, style = MaterialTheme.typography.labelSmall) }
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
            NavigationBar(containerColor = MaterialTheme.colorScheme.surface, tonalElevation = 0.dp) {
                Destination.entries.filter { it != Destination.SETTINGS }.forEach { target -> NavigationBarItem(selected = destination == target, onClick = { destination = target; search = ""; selectionMode = false; selectedCallIds = emptyList(); detailCallId = null }, icon = { SIcon(target.symbol, color = if (destination == target) MaterialTheme.colorScheme.onSecondaryContainer else MaterialTheme.colorScheme.onSurfaceVariant) }, label = { Text(target.title) }, colors = NavigationBarItemDefaults.colors(indicatorColor = MaterialTheme.colorScheme.secondaryContainer)) }
            }
        },
    ) { inner ->
        Box(Modifier.fillMaxSize().padding(inner)) {
            when (destination) {
                Destination.KEYPAD -> {
                    val matches = remember(contacts, digits, access.contacts) { if (access.contacts) dialerContactMatches(contacts, digits) else emptyList() }
                    val accountLabel = accounts.firstOrNull { it.handle == preferredAccount }?.label
                        ?: if (accounts.size == 1) accounts.first().label else if (accounts.size > 1) "Ask for SIM each call" else "System default SIM"
                    DialerKeypad(digits, { digits = it.take(100) }, { requestCall(digits) }, settings.keypadHand,
                        matches = matches, onPickMatch = { digits = it.number }, contactsAllowed = access.contacts,
                        onAllowContacts = { permissionRequest.launch(arrayOf(Manifest.permission.READ_CONTACTS)) },
                        accountLabel = accountLabel, onChooseAccount = ::chooseAccount,
                        onMessage = { composeMessage(digits) },
                        onWhatsApp = { openSocial(SocialApp.WHATSAPP, digits) },
                        onTelegram = { openSocial(SocialApp.TELEGRAM, digits) },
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
                    onCallingSettings = { openCallingSettings(context).onFailure { message(it.message ?: "Open your phone's call settings.") } },
                    onHistoryChanges = ::allowHistoryChanges,
                )
                else -> {
                    val searching = search.isNotBlank()
                    val contactsPage = destination != Destination.RECENTS
                    val numberCounts = remember(contacts) { contacts.groupingBy { it.id }.eachCount() }
                    val availableContacts = if (access.contacts) contacts else emptyList()
                    val availableRecents = if (access.history) recents else emptyList()
                    val favoriteContacts = remember(availableContacts, settings.favoriteContactIds) { availableContacts.filter { it.id in settings.favoriteContactIds } }
                    val contactMatches = remember(availableContacts, search) { availableContacts.filter { matchesSearch(it.name, it.number, search) } }
                    val recentMatches = remember(availableRecents, search) { availableRecents.filter { matchesSearch(it.name, it.number, search) } }
                    val shownContacts = when {
                        selectionMode && destination == Destination.RECENTS -> emptyList()
                        searching -> contactMatches
                        destination == Destination.CONTACTS -> availableContacts
                        destination == Destination.FAVORITES -> favoriteContacts
                        else -> emptyList()
                    }
                    val baseHistory = if (searching) recentMatches else availableRecents
                    val historyCounts = remember(baseHistory) { callHistoryCounts(baseHistory) }
                    val filteredHistory = remember(baseHistory, historyFilter, destination) { if (destination == Destination.RECENTS) filterCallHistory(baseHistory, historyFilter) else baseHistory }
                    val shownRecents = if (searching || destination == Destination.RECENTS) filteredHistory else emptyList()
                    val selectedNumbers = remember(recents, selectedCallIds) { selectedHistoryNumbers(recents, selectedCallIds.toSet()) }
                    val countLabel = when {
                        loading -> "Loading contacts and calls…"
                        dataError != null -> "Refresh to load available records."
                        selectionMode -> "${shownRecents.size} matching calls"
                        searching -> "${shownContacts.size} numbers · ${shownRecents.size} recent calls"
                        destination == Destination.RECENTS && !access.history -> "Allow call history to see your recent calls."
                        contactsPage && !access.contacts -> "Allow Contacts to see your saved people."
                        destination == Destination.RECENTS -> "${availableRecents.size} calls available"
                        else -> "${shownContacts.map { it.id }.distinct().size} contacts · ${shownContacts.size} numbers"
                    }
                    LazyColumn(
                        Modifier.fillMaxSize().imePadding(),
                        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 24.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        item(key = "list-header") {
                            Column(Modifier.padding(horizontal = 4.dp, vertical = 4.dp)) {
                                Text(when {
                                    searching -> "Find your people."
                                    destination == Destination.RECENTS -> "Your connections."
                                    destination == Destination.FAVORITES -> "Your favorites."
                                    else -> "Your people."
                                }, style = MaterialTheme.typography.headlineLarge)
                                Text(countLabel, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 5.dp, bottom = 16.dp))
                                if (!access.ready) {
                                    SetupBanner(access, ::showSettings)
                                    Spacer(Modifier.height(14.dp))
                                }
                                OutlinedTextField(value = search, onValueChange = { search = it; if (selectionMode) selectedCallIds = emptyList() }, modifier = Modifier.fillMaxWidth(), singleLine = true,
                                    placeholder = { Text(if (selectionMode) "Search call history" else "Search all contacts and calls", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                                    leadingIcon = { SIcon(Symbol.SEARCH, color = MaterialTheme.colorScheme.onSurfaceVariant) }, shape = RoundedCornerShape(18.dp),
                                    trailingIcon = { if (search.isNotEmpty()) IconButton(onClick = { search = ""; if (selectionMode) selectedCallIds = emptyList() }) { SIcon(Symbol.CLOSE, description = "Clear search") } },
                                )
                                Text(if (selectionMode) "Select entries to copy, share or delete" else if (settings.swipeEnabled) "Swipe right to call · left to message" else "Tap a person to call · use Message to text", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 10.dp))
                                if (contactsPage && access.contacts) Text("Tap a photo to edit it in Contacts.", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 4.dp))
                                if (destination == Destination.RECENTS && access.history && !loading && dataError == null) {
                                    Spacer(Modifier.height(12.dp))
                                    CallHistoryFilters(historyCounts, historyFilter) { historyFilter = it; selectedCallIds = emptyList() }
                                    if (selectionMode) {
                                        Spacer(Modifier.height(10.dp))
                                        val allShownSelected = shownRecents.isNotEmpty() && shownRecents.all { it.id in selectedCallIds }
                                        CallHistorySelectionBar(selectedCallIds.size, selectedNumbers.size, allShownSelected,
                                            onSelectShown = { selectedCallIds = if (allShownSelected) emptyList() else shownRecents.map { it.id } },
                                            onCopy = ::copySelected, onShare = ::shareSelected,
                                            onCancel = { selectionMode = false; selectedCallIds = emptyList() },
                                            onDelete = { requestDelete(selectedCallIds) },
                                        )
                                    } else Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                        Text("${shownRecents.size} shown", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
                                        TextButton(enabled = shownRecents.isNotEmpty(), onClick = { selectionMode = true; selectedCallIds = emptyList() }) { Text("Select") }
                                    }
                                }
                            }
                        }
                        when {
                            !searching && !(if (contactsPage) access.contacts else access.history) -> item(key = "permission") {
                                ListNotice(if (contactsPage) Symbol.CONTACTS else Symbol.RECENTS,
                                    if (contactsPage) "Keep your people close" else "Your calls, in one place",
                                    if (contactsPage) "Allow Contacts for saved names, photos and Favorites." else "Allow call history to see received, outgoing and missed calls.",
                                    if (contactsPage) "Allow contacts" else "Enable call history",
                                ) { if (!contactsPage && !access.defaultPhone) requestRole() else permissionRequest.launch(arrayOf(if (contactsPage) Manifest.permission.READ_CONTACTS else Manifest.permission.READ_CALL_LOG)) }
                            }
                            loading -> item(key = "loading") { Box(Modifier.fillMaxWidth().height(200.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator() } }
                            dataError != null -> item(key = "error") { ListNotice(Symbol.SHIELD, "Unable to load", dataError.orEmpty(), "Try again") { refresh++ } }
                            else -> {
                                if (searching && !selectionMode && (!access.contacts || !access.history)) item(key = "search-access") {
                                    TextButton(onClick = ::showSettings) { Text("Enable ${if (!access.contacts && !access.history) "Contacts and call history" else if (!access.contacts) "Contacts" else "call history"} to search more") }
                                }
                                if (shownContacts.isEmpty() && shownRecents.isEmpty()) item(key = "empty") {
                                    when {
                                        searching -> ListNotice(Symbol.SEARCH, "No matching people or calls", "Try another name or phone number.")
                                        destination == Destination.FAVORITES -> ListNotice(Symbol.STAR, "Your closest people, one tap away", "Tap the star on a contact to add all their numbers here.", "Browse contacts") { destination = Destination.CONTACTS }
                                        destination == Destination.CONTACTS -> ListNotice(Symbol.CONTACTS, "Your contacts will appear here", "Save a contact in your phone's Contacts app to get started.")
                                        destination == Destination.RECENTS && historyFilter != CallHistoryFilter.ALL -> ListNotice(Symbol.RECENTS, "No ${historyFilter.title.lowercase()} calls", "Choose All to see other available call types.", "Show all calls") { historyFilter = CallHistoryFilter.ALL }
                                        else -> ListNotice(Symbol.RECENTS, "A fresh start", "Your recent calls appear here after your first conversation.", "Open keypad") { destination = Destination.KEYPAD; selectionMode = false }
                                    }
                                }
                                if (searching && shownContacts.isNotEmpty()) item(key = "contacts-section") { SearchSection("Contacts", shownContacts.size) }
                                items(shownContacts, key = { "contact:${it.id}:${it.number}" }) { entry ->
                                    ContactCard(entry, entry.id in settings.favoriteContactIds, numberCounts[entry.id] ?: 1, settings.swipeEnabled,
                                        onCall = { requestCall(entry.number) }, onMessage = { composeMessage(entry.number) },
                                        onEditPhoto = { editPhoto(entry) }, onFavorite = { toggleFavorite(entry) },
                                        onWhatsApp = { openSocial(SocialApp.WHATSAPP, entry.number) }, onTelegram = { openSocial(SocialApp.TELEGRAM, entry.number) },
                                    )
                                }
                                if (searching && shownRecents.isNotEmpty()) item(key = "recents-section") { SearchSection("Recent calls", shownRecents.size) }
                                items(shownRecents, key = { "recent:${it.id}" }) { entry ->
                                    CallHistoryCard(entry, settings.swipeEnabled,
                                        selectionMode = selectionMode && destination == Destination.RECENTS,
                                        selected = entry.id in selectedCallIds,
                                        onSelect = { toggleSelection(entry.id) }, onDetails = { clearEditorFocus(); detailCallId = entry.id },
                                        onEditNumber = { editNumber(entry.number) },
                                        onDelete = { requestDelete(listOf(entry.id)) },
                                        onCall = { requestCall(entry.number) }, onMessage = { composeMessage(entry.number) },
                                        onWhatsApp = { openSocial(SocialApp.WHATSAPP, entry.number) }, onTelegram = { openSocial(SocialApp.TELEGRAM, entry.number) },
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

@Composable
private fun SetupBanner(access: DeviceAccess, onClick: () -> Unit) {
    Surface(Modifier.fillMaxWidth().clickable(onClick = onClick), shape = RoundedCornerShape(20.dp), color = MaterialTheme.colorScheme.primaryContainer) {
        Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            SIcon(Symbol.SHIELD, color = MaterialTheme.colorScheme.onPrimaryContainer)
            Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                Text(if (!access.defaultPhone) "Make S Caller your phone app" else "Finish incoming call setup", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onPrimaryContainer)
                Text("Check calling and notification access", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onPrimaryContainer)
            }
            SIcon(Symbol.CHEVRON, color = MaterialTheme.colorScheme.onPrimaryContainer)
        }
    }
}

private fun matchesSearch(name: String, number: String, query: String): Boolean {
    val term = query.trim()
    if (term.isEmpty() || name.contains(term, ignoreCase = true) || number.contains(term)) return true
    val digits = term.filter(Char::isDigit)
    return digits.isNotEmpty() && term.none(Char::isLetter) && number.filter(Char::isDigit).contains(digits)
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
