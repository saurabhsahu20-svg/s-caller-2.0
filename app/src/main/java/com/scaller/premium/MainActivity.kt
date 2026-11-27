package com.scaller.premium

import android.Manifest
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.provider.CallLog
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.scaller.premium.data.ContactEntry
import com.scaller.premium.data.ContactStore
import com.scaller.premium.data.RecentCall
import com.scaller.premium.data.deviceQuery
import com.scaller.premium.setup.*
import com.scaller.premium.telecom.CallController
import com.scaller.premium.telecom.DialerAccount
import com.scaller.premium.telecom.DialerActions
import com.scaller.premium.ui.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.DateFormat
import java.util.Date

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
    RECENTS("Recents", Symbol.RECENTS), CONTACTS("Contacts", Symbol.CONTACTS), KEYPAD("Keypad", Symbol.KEYPAD), SETTINGS("Settings", Symbol.SETTINGS),
}

@Composable
private fun DialerApp(activity: MainActivity, requestedNumber: String?, requestSequence: Int) {
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences("premium_preferences", 0) }
    var appearance by remember { mutableStateOf(prefs.getString("appearance", "dark") ?: "dark") }
    SCallerTheme(appearance) {
        val colors = MaterialTheme.colorScheme
        val lightBars = colors.background.luminanceValue() > .5f
        SideEffect { WindowCompat.getInsetsController(activity.window, activity.window.decorView).apply { isAppearanceLightStatusBars = lightBars; isAppearanceLightNavigationBars = lightBars } }
        DialerContent(requestedNumber, requestSequence, appearance) { value -> appearance = value; prefs.edit().putString("appearance", value).apply() }
    }
}

private fun Color.luminanceValue(): Float = red * .2126f + green * .7152f + blue * .0722f

@Composable
private fun DialerContent(requestedNumber: String?, requestSequence: Int, appearance: String, onAppearance: (String) -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val owner = LocalLifecycleOwner.current
    val snack = remember { SnackbarHostState() }
    var destination by rememberSaveable { mutableStateOf(Destination.RECENTS) }
    var access by remember { mutableStateOf(DeviceAccess.read(context)) }
    var refresh by remember { mutableIntStateOf(0) }
    var digits by rememberSaveable { mutableStateOf("") }
    var search by rememberSaveable { mutableStateOf("") }
    var contacts by remember { mutableStateOf<List<ContactEntry>>(emptyList()) }
    var recents by remember { mutableStateOf<List<RecentCall>>(emptyList()) }
    var loading by remember { mutableStateOf(false) }
    var dataError by remember { mutableStateOf<String?>(null) }
    var pendingCall by rememberSaveable { mutableStateOf<String?>(null) }
    var waitingPermission by rememberSaveable { mutableStateOf(false) }
    var choosingSimFor by rememberSaveable { mutableStateOf<String?>(null) }
    var accounts by remember { mutableStateOf<List<DialerAccount>>(emptyList()) }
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
    fun openSettings(intent: Intent) {
        runCatching { settingsRequest.launch(intent) }.onFailure { message("This settings screen is unavailable. Open S Caller Premium in your phone's app settings.") }
    }
    fun requestRole() {
        val intent = defaultPhoneRequest(context)
        if (intent != null) openSettings(intent) else message("This device does not offer the default phone app role.")
    }
    fun requestCall(number: String) {
        if (number.isBlank()) { message("Enter a phone number first."); return }
        access = DeviceAccess.read(context)
        if (!access.defaultPhone) { destination = Destination.SETTINGS; message("Set S Caller Premium as your phone app before calling."); return }
        pendingCall = number
        if (!access.calling) {
            waitingPermission = true
            permissionRequest.launch(arrayOf(Manifest.permission.CALL_PHONE))
        }
    }
    fun placeCall(number: String, account: DialerAccount? = null) {
        access = DeviceAccess.read(context)
        if (!access.defaultPhone || !access.calling) { destination = Destination.SETTINGS; message("Calling access changed. Review setup and try again."); return }
        DialerActions.placeCall(context, number, account?.handle).onFailure { message(it.message ?: "The call could not be placed. Check SIM and calling permissions.") }
    }
    fun composeMessage(number: String) {
        DialerActions.composeMessage(context, number).onFailure {
            message(it.message ?: "Could not open a messaging app.")
        }
    }

    DisposableEffect(owner) {
        val observer = LifecycleEventObserver { _, event -> if (event == Lifecycle.Event.ON_RESUME) refreshAccess() }
        owner.lifecycle.addObserver(observer)
        onDispose { owner.lifecycle.removeObserver(observer) }
    }
    LaunchedEffect(requestSequence) { if (requestedNumber != null) { digits = requestedNumber; destination = Destination.KEYPAD } else if (requestSequence > 0) destination = Destination.RECENTS }
    LaunchedEffect(pendingCall, access.calling, waitingPermission) {
        val number = pendingCall ?: return@LaunchedEffect
        if (!access.calling || waitingPermission) return@LaunchedEffect
        accounts = withContext(Dispatchers.IO) { DialerActions.availableAccounts(context) }
        // Consume the effect key only after suspension, otherwise recomposition cancels the pending call.
        pendingCall = null
        if (accounts.size > 1) choosingSimFor = number else placeCall(number, accounts.firstOrNull())
    }
    LaunchedEffect(destination, refresh, access.contacts, access.history) {
        dataError = null
        if (destination == Destination.CONTACTS && access.contacts) {
            loading = true
            deviceQuery { ContactStore.contacts(context) }.onSuccess { contacts = it; dataError = null }.onFailure { dataError = "Contacts could not be loaded. Check permission and try again." }
            loading = false
        } else if (destination == Destination.RECENTS && access.history) {
            loading = true
            deviceQuery { ContactStore.recentCalls(context) }.onSuccess { recents = it; dataError = null }.onFailure { dataError = "Call history could not be loaded. Check permission and try again." }
            loading = false
        } else { loading = false; if (!access.contacts) contacts = emptyList(); if (!access.history) recents = emptyList() }
    }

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
            Column(Modifier.statusBarsPadding().padding(horizontal = 24.dp, vertical = 12.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(36.dp).clip(RoundedCornerShape(12.dp)).background(ElectricBlue), contentAlignment = Alignment.Center) { SIcon(Symbol.PHONE, Modifier.size(20.dp), Color.White) }
                    Spacer(Modifier.width(10.dp)); Text("S Caller", style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
                    Surface(color = MaterialTheme.colorScheme.primaryContainer, shape = RoundedCornerShape(6.dp)) { Text("PREMIUM", Modifier.padding(horizontal = 9.dp, vertical = 5.dp), color = MaterialTheme.colorScheme.onPrimaryContainer, style = MaterialTheme.typography.labelSmall) }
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
                Destination.entries.forEach { target -> NavigationBarItem(selected = destination == target, onClick = { destination = target; search = "" }, icon = { SIcon(target.symbol, color = if (destination == target) MaterialTheme.colorScheme.onSecondaryContainer else MaterialTheme.colorScheme.onSurfaceVariant) }, label = { Text(target.title) }, colors = NavigationBarItemDefaults.colors(indicatorColor = MaterialTheme.colorScheme.secondaryContainer)) }
            }
        },
    ) { inner ->
        Box(Modifier.fillMaxSize().padding(inner)) {
            when (destination) {
                Destination.KEYPAD -> KeypadScreen(digits, { digits = it.take(100) }, ::requestCall)
                Destination.SETTINGS -> SettingsScreen(access, appearance, onAppearance,
                    onRole = ::requestRole,
                    onCallPermission = { permissionRequest.launch(arrayOf(Manifest.permission.CALL_PHONE, Manifest.permission.READ_PHONE_STATE)) },
                    onContacts = { permissionRequest.launch(arrayOf(Manifest.permission.READ_CONTACTS)) },
                    onHistory = { permissionRequest.launch(arrayOf(Manifest.permission.READ_CALL_LOG)) },
                    onNotifications = { if (Build.VERSION.SDK_INT >= 33 && !access.notifications) permissionRequest.launch(arrayOf(Manifest.permission.POST_NOTIFICATIONS)) else openSettings(notificationSettings(context)) },
                    onFullScreen = { openSettings(fullScreenSettings(context)) },
                    onIncomingChannel = { openSettings(incomingChannelSettings(context)) },
                    onAppSettings = { openSettings(applicationSettings(context)) },
                )
                else -> {
                    Column(Modifier.fillMaxSize()) {
                        Column(Modifier.padding(horizontal = 24.dp)) {
                            Text(if (destination == Destination.RECENTS) "Your connections." else "Your people.", style = MaterialTheme.typography.headlineLarge)
                            Text(if (destination == Destination.RECENTS) "Every conversation starts here." else "A familiar voice is a tap away.", color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(top = 5.dp, bottom = 18.dp))
                            if (!access.ready) {
                                SetupBanner(access) { destination = Destination.SETTINGS }
                                Spacer(Modifier.height(16.dp))
                            }
                            OutlinedTextField(value = search, onValueChange = { search = it }, modifier = Modifier.fillMaxWidth(), singleLine = true, placeholder = { Text(if (destination == Destination.CONTACTS) "Search contacts" else "Search recent calls") }, leadingIcon = { SIcon(Symbol.SEARCH, color = MaterialTheme.colorScheme.onSurfaceVariant) }, shape = RoundedCornerShape(18.dp), trailingIcon = { if (search.isNotEmpty()) IconButton(onClick = { search = "" }) { SIcon(Symbol.CLOSE, description = "Clear search") } })
                            Text("Swipe right to call · left to message", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 10.dp, bottom = 12.dp))
                        }
                        val contactsPage = destination == Destination.CONTACTS
                        val granted = if (contactsPage) access.contacts else access.history
                        when {
                            !granted -> PermissionEmpty(contactsPage) { if (!contactsPage && !access.defaultPhone) requestRole() else permissionRequest.launch(arrayOf(if (contactsPage) Manifest.permission.READ_CONTACTS else Manifest.permission.READ_CALL_LOG)) }
                            loading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
                            dataError != null -> EmptyState(Symbol.SHIELD, "Unable to load", dataError.orEmpty(), "Try again", { refresh++ })
                            contactsPage -> {
                                val filtered = remember(contacts, search) { contacts.filter { it.name.contains(search, true) || it.number.contains(search) } }
                                if (filtered.isEmpty()) EmptyState(Symbol.CONTACTS, if (search.isEmpty()) "Your contacts will appear here" else "No matching contacts", if (search.isEmpty()) "Save a contact in your phone's contacts app to get started." else "Try a different name or number.")
                                else LazyColumn(contentPadding = PaddingValues(start = 12.dp, end = 12.dp, bottom = 20.dp)) {
                                    items(filtered, key = { "${it.id}:${it.number}" }) { entry ->
                                        ContactRow(entry, onCall = { requestCall(entry.number) }, onMessage = { composeMessage(entry.number) })
                                    }
                                }
                            }
                            else -> {
                                val filtered = remember(recents, search) { recents.filter { it.name.contains(search, true) || it.number.contains(search) } }
                                if (filtered.isEmpty()) EmptyState(Symbol.RECENTS, if (search.isEmpty()) "A fresh start" else "No matching calls", if (search.isEmpty()) "Your recent calls appear here after your first conversation." else "Try a different name or number.", if (search.isEmpty()) "Open keypad" else null, { destination = Destination.KEYPAD })
                                else LazyColumn(contentPadding = PaddingValues(start = 12.dp, end = 12.dp, bottom = 20.dp)) {
                                    items(filtered, key = { it.id }) { entry ->
                                        RecentRow(entry, onCall = { requestCall(entry.number) }, onMessage = { composeMessage(entry.number) })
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

@Composable
private fun ContactRow(contact: ContactEntry, onCall: () -> Unit, onMessage: () -> Unit) {
    val title = contact.name.ifBlank { contact.number }
    SwipeActionRow(label = title, onCall = onCall, onMessage = onMessage, enabled = contact.number.isNotBlank()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 13.dp), verticalAlignment = Alignment.CenterVertically) {
            ContactAvatar(contact.name, contact.photoUri)
            Column(Modifier.weight(1f).padding(horizontal = 13.dp)) { Text(contact.name, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis); Text(contact.number, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis) }
            if (contact.number.isNotBlank()) {
                IconButton(onClick = onMessage) { SIcon(Symbol.MESSAGE, color = MaterialTheme.colorScheme.primary, description = "Message $title") }
                IconButton(onClick = onCall) { SIcon(Symbol.PHONE, color = MaterialTheme.colorScheme.primary, description = "Call $title") }
            }
        }
    }
}

@Composable
private fun RecentRow(call: RecentCall, onCall: () -> Unit, onMessage: () -> Unit) {
    val missed = call.type == CallLog.Calls.MISSED_TYPE
    val title = call.name.ifBlank { call.number.ifBlank { "Private number" } }
    val type = when (call.type) { CallLog.Calls.INCOMING_TYPE -> "Incoming"; CallLog.Calls.OUTGOING_TYPE -> "Outgoing"; CallLog.Calls.MISSED_TYPE -> "Missed"; CallLog.Calls.REJECTED_TYPE -> "Declined"; CallLog.Calls.BLOCKED_TYPE -> "Blocked"; else -> "Call" }
    SwipeActionRow(label = title, onCall = onCall, onMessage = onMessage, enabled = call.number.isNotBlank()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 13.dp), verticalAlignment = Alignment.CenterVertically) {
            ContactAvatar(title)
            Column(Modifier.weight(1f).padding(horizontal = 13.dp)) {
                Text(title, style = MaterialTheme.typography.titleMedium, color = if (missed) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    SIcon(if (missed) Symbol.MISSED else if (call.type == CallLog.Calls.OUTGOING_TYPE) Symbol.OUTGOING else Symbol.INCOMING, Modifier.size(13.dp), if (missed) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant)
                    Spacer(Modifier.width(5.dp))
                    Text("$type · ${DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT).format(Date(call.timestamp))}", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            if (call.number.isNotBlank()) {
                IconButton(onClick = onMessage) { SIcon(Symbol.MESSAGE, color = MaterialTheme.colorScheme.primary, description = "Message $title") }
                IconButton(onClick = onCall) { SIcon(Symbol.PHONE, color = MaterialTheme.colorScheme.primary, description = "Call $title") }
            }
        }
    }
}

@Composable
private fun PermissionEmpty(contacts: Boolean, onAllow: () -> Unit) = EmptyState(
    if (contacts) Symbol.CONTACTS else Symbol.RECENTS,
    if (contacts) "Keep your people close" else "Your calls, in one place",
    if (contacts) "Allow contacts to show saved names and profile photos. They stay on your device." else "Allow call history to see received, outgoing and missed calls.",
    if (contacts) "Allow contacts" else "Enable call history", onAllow,
)

@Composable
private fun EmptyState(symbol: Symbol, title: String, detail: String, action: String? = null, onAction: () -> Unit = {}) {
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(32.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
        Surface(shape = CircleShape, color = MaterialTheme.colorScheme.surfaceVariant) { SIcon(symbol, Modifier.padding(21.dp).size(32.dp), MaterialTheme.colorScheme.primary) }
        Spacer(Modifier.height(24.dp)); Text(title, style = MaterialTheme.typography.titleLarge, textAlign = TextAlign.Center)
        Spacer(Modifier.height(10.dp)); Text(detail, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
        if (action != null) { Spacer(Modifier.height(20.dp)); FilledTonalButton(onClick = onAction, modifier = Modifier.heightIn(min = 48.dp)) { Text(action) } }
    }
}

@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
private fun KeypadScreen(number: String, onNumber: (String) -> Unit, onCall: (String) -> Unit) {
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 28.dp, vertical = 12.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Text("Make a call.", style = MaterialTheme.typography.headlineLarge, modifier = Modifier.fillMaxWidth())
        Text("A little closer, with every call.", color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.fillMaxWidth().padding(top = 6.dp, bottom = 16.dp))
        OutlinedTextField(value = number, onValueChange = { onNumber(it.filter { c -> c.isDigit() || c in "+*#,;" }) }, modifier = Modifier.fillMaxWidth(), placeholder = { Text("Enter a number", modifier = Modifier.fillMaxWidth(), textAlign = TextAlign.Center) }, textStyle = MaterialTheme.typography.headlineMedium.copy(textAlign = TextAlign.Center), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone), singleLine = true, shape = RoundedCornerShape(20.dp))
        Spacer(Modifier.height(18.dp))
        val rows = listOf(listOf("1" to "", "2" to "ABC", "3" to "DEF"), listOf("4" to "GHI", "5" to "JKL", "6" to "MNO"), listOf("7" to "PQRS", "8" to "TUV", "9" to "WXYZ"), listOf("*" to "", "0" to "+", "#" to ""))
        rows.forEach { row ->
            Row(Modifier.fillMaxWidth().padding(vertical = 5.dp), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                row.forEach { (digit, letters) ->
                    Column(Modifier.weight(1f).heightIn(min = 65.dp).clip(RoundedCornerShape(24.dp)).background(MaterialTheme.colorScheme.surface).combinedClickable(onClick = { onNumber(number + digit) }, onLongClick = if (digit == "0") ({ onNumber(number + "+") }) else null).padding(vertical = 8.dp).semantics { contentDescription = when (digit) { "*" -> "Star"; "#" -> "Hash"; "0" -> "Zero, hold for plus"; else -> "$digit $letters" } }, horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                        Text(digit, fontSize = 29.sp, fontWeight = FontWeight.Normal, lineHeight = 32.sp)
                        if (letters.isNotEmpty()) Text(letters, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }
        Spacer(Modifier.height(15.dp))
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            Button(onClick = { onCall(number) }, enabled = number.isNotBlank(), modifier = Modifier.weight(1f).height(60.dp), shape = RoundedCornerShape(22.dp), colors = ButtonDefaults.buttonColors(containerColor = ElectricBlue, contentColor = Color.White)) { SIcon(Symbol.PHONE, color = Color.White); Spacer(Modifier.width(12.dp)); Text("Call", fontSize = 18.sp) }
            Box(Modifier.size(60.dp).clip(RoundedCornerShape(22.dp)).combinedClickable(onClick = { onNumber(number.dropLast(1)) }, onLongClick = { onNumber("") }).semantics { contentDescription = "Delete digit; hold to clear number" }, contentAlignment = Alignment.Center) { SIcon(Symbol.BACKSPACE, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        }
        Text("Calls use your mobile network", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 18.dp, bottom = 12.dp))
    }
}

@Composable
private fun SettingsScreen(access: DeviceAccess, appearance: String, onAppearance: (String) -> Unit, onRole: () -> Unit, onCallPermission: () -> Unit, onContacts: () -> Unit, onHistory: () -> Unit, onNotifications: () -> Unit, onFullScreen: () -> Unit, onIncomingChannel: () -> Unit, onAppSettings: () -> Unit) {
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 24.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("Make it yours.", style = MaterialTheme.typography.headlineLarge)
        Text("Calling access and your personal style.", color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
        Spacer(Modifier.height(4.dp))
        Surface(shape = RoundedCornerShape(24.dp), color = MaterialTheme.colorScheme.primaryContainer) {
            Row(Modifier.padding(20.dp), verticalAlignment = Alignment.CenterVertically) {
                SIcon(if (access.ready) Symbol.CHECK else Symbol.SHIELD, Modifier.size(30.dp), MaterialTheme.colorScheme.onPrimaryContainer)
                Column(Modifier.padding(start = 15.dp)) { Text(if (access.ready) "Call setup complete" else "Let's get calls ready", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onPrimaryContainer); Text(if (access.ready) "Make a test call to check your lock screen." else "Review the access below for incoming calls.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onPrimaryContainer) }
            }
        }
        SectionLabel("CALLING & VISIBILITY")
        SettingRow(Symbol.PHONE, "Default phone app", "Receives and controls your calls", access.defaultPhone, onRole)
        SettingRow(Symbol.BELL, "Call notifications", "Incoming and ongoing call alerts", access.notifications, onNotifications)
        SettingRow(Symbol.BELL, "Incoming call alerts", "High-priority alerts and pop on screen", access.incomingChannel, onIncomingChannel)
        SettingRow(Symbol.LOCK, "Full-screen incoming calls", "Allow the call screen on the lock screen", access.fullScreen, onFullScreen)
        SettingRow(Symbol.SIM, "Calling permission", "Place calls using your SIM", access.calling, onCallPermission)
        SectionLabel("YOUR PEOPLE")
        SettingRow(Symbol.CONTACTS, "Contacts", "Saved caller names and photos", access.contacts, onContacts)
        SettingRow(Symbol.RECENTS, "Call history", "Recent, missed and outgoing calls", access.history, onHistory)
        SectionLabel("APPEARANCE")
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf("dark" to "AMOLED", "light" to "Light", "system" to "System").forEach { (value, label) -> FilterChip(selected = appearance == value, onClick = { onAppearance(value) }, label = { Text(label) }, modifier = Modifier.weight(1f)) }
        }
        SectionLabel("DEVICE SETTINGS")
        OutlinedButton(onClick = onAppSettings, modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp), shape = RoundedCornerShape(16.dp)) { Text("Open S Caller app settings") }
        Text("If a permission was declined more than once, enable it from app settings. Android may show an incoming-call banner while your phone is unlocked; tap it to open the call screen.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        HorizontalDivider(Modifier.padding(vertical = 8.dp), color = MaterialTheme.colorScheme.outlineVariant)
        Row(verticalAlignment = Alignment.CenterVertically) { SIcon(Symbol.SHIELD, color = MaterialTheme.colorScheme.secondary); Spacer(Modifier.width(10.dp)); Text("Your contacts stay on your device", style = MaterialTheme.typography.labelLarge) }
        Text("S Caller Premium · ${BuildConfig.VERSION_NAME}\nA fresh native Android dialer. No account required.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(bottom = 20.dp))
    }
}

@Composable
private fun SectionLabel(text: String) = Text(text, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 12.dp, bottom = 2.dp))

@Composable
private fun SettingRow(symbol: Symbol, title: String, detail: String, enabled: Boolean, onClick: () -> Unit) {
    Surface(Modifier.fillMaxWidth().clickable(onClick = onClick), color = MaterialTheme.colorScheme.surface, shape = RoundedCornerShape(18.dp)) {
        Row(Modifier.padding(15.dp), verticalAlignment = Alignment.CenterVertically) {
            SIcon(symbol, color = MaterialTheme.colorScheme.primary)
            Column(Modifier.weight(1f).padding(horizontal = 13.dp)) { Text(title, style = MaterialTheme.typography.titleMedium); Text(detail, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant) }
            if (enabled) SIcon(Symbol.CHECK, color = MaterialTheme.colorScheme.secondary, description = "Enabled") else SIcon(Symbol.CHEVRON, color = MaterialTheme.colorScheme.primary, description = "Set up")
        }
    }
}
