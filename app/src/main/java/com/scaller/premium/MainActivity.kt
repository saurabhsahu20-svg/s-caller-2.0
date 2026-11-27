package com.scaller.premium

import android.Manifest
import android.content.Intent
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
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
import com.scaller.premium.data.*
import com.scaller.premium.setup.*
import com.scaller.premium.telecom.CallController
import com.scaller.premium.telecom.DialerAccount
import com.scaller.premium.telecom.DialerActions
import com.scaller.premium.telecom.SocialActions
import com.scaller.premium.telecom.SocialApp
import com.scaller.premium.ui.*
import kotlinx.coroutines.Dispatchers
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
    var loading by remember { mutableStateOf(false) }
    var dataError by remember { mutableStateOf<String?>(null) }
    var pendingCall by rememberSaveable { mutableStateOf<String?>(null) }
    var waitingPermission by rememberSaveable { mutableStateOf(false) }
    var choosingSimFor by rememberSaveable { mutableStateOf<String?>(null) }
    var accounts by remember { mutableStateOf<List<DialerAccount>>(emptyList()) }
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
        DialerActions.placeCall(context, number, account?.handle).onFailure { message(it.message ?: "The call could not be placed. Check SIM and calling permissions.") }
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

    BackHandler(enabled = destination == Destination.SETTINGS) { destination = previousDestination }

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
                        Box(Modifier.size(36.dp).clip(RoundedCornerShape(12.dp)).background(MaterialTheme.colorScheme.primaryContainer), contentAlignment = Alignment.Center) { SIcon(Symbol.PHONE, Modifier.size(20.dp), MaterialTheme.colorScheme.primary) }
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
                Destination.entries.filter { it != Destination.SETTINGS }.forEach { target -> NavigationBarItem(selected = destination == target, onClick = { destination = target; search = "" }, icon = { SIcon(target.symbol, color = if (destination == target) MaterialTheme.colorScheme.onSecondaryContainer else MaterialTheme.colorScheme.onSurfaceVariant) }, label = { Text(target.title) }, colors = NavigationBarItemDefaults.colors(indicatorColor = MaterialTheme.colorScheme.secondaryContainer)) }
            }
        },
    ) { inner ->
        Box(Modifier.fillMaxSize().padding(inner)) {
            when (destination) {
                Destination.KEYPAD -> KeypadScreen(digits, { digits = it.take(100) }, ::requestCall, settings.keypadHand)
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
                        searching -> contactMatches
                        destination == Destination.CONTACTS -> availableContacts
                        destination == Destination.FAVORITES -> favoriteContacts
                        else -> emptyList()
                    }
                    val shownRecents = if (searching) recentMatches else if (destination == Destination.RECENTS) availableRecents else emptyList()
                    val countLabel = when {
                        loading -> "Loading your phonebook…"
                        searching -> "${shownContacts.size} numbers · ${shownRecents.size} recent calls"
                        destination == Destination.RECENTS && !access.history -> "Allow call history to see your recent calls."
                        contactsPage && !access.contacts -> "Allow Contacts to see your saved people."
                        destination == Destination.RECENTS -> "${availableRecents.size} recent calls"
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
                                OutlinedTextField(value = search, onValueChange = { search = it }, modifier = Modifier.fillMaxWidth(), singleLine = true,
                                    placeholder = { Text("Search all contacts and calls", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                                    leadingIcon = { SIcon(Symbol.SEARCH, color = MaterialTheme.colorScheme.onSurfaceVariant) }, shape = RoundedCornerShape(18.dp),
                                    trailingIcon = { if (search.isNotEmpty()) IconButton(onClick = { search = "" }) { SIcon(Symbol.CLOSE, description = "Clear search") } },
                                )
                                Text(if (settings.swipeEnabled) "Swipe right to call · left to message" else "Tap a person to call · use Message to text", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 10.dp))
                                if (contactsPage && access.contacts) Text("Tap a photo to edit it in Contacts.", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 4.dp))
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
                                if (searching && (!access.contacts || !access.history)) item(key = "search-access") {
                                    TextButton(onClick = ::showSettings) { Text("Enable ${if (!access.contacts && !access.history) "Contacts and call history" else if (!access.contacts) "Contacts" else "call history"} to search more") }
                                }
                                if (shownContacts.isEmpty() && shownRecents.isEmpty()) item(key = "empty") {
                                    when {
                                        searching -> ListNotice(Symbol.SEARCH, "No matching people or calls", "Try another name or phone number.")
                                        destination == Destination.FAVORITES -> ListNotice(Symbol.STAR, "Your closest people, one tap away", "Tap the star on a contact to add all their numbers here.", "Browse contacts") { destination = Destination.CONTACTS }
                                        destination == Destination.CONTACTS -> ListNotice(Symbol.CONTACTS, "Your contacts will appear here", "Save a contact in your phone's Contacts app to get started.")
                                        else -> ListNotice(Symbol.RECENTS, "A fresh start", "Your recent calls appear here after your first conversation.", "Open keypad") { destination = Destination.KEYPAD }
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
                                    RecentCard(entry, settings.swipeEnabled,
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

@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
private fun KeypadScreen(number: String, onNumber: (String) -> Unit, onCall: (String) -> Unit, hand: String) {
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 28.dp, vertical = 12.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Text("Make a call.", style = MaterialTheme.typography.headlineLarge, modifier = Modifier.fillMaxWidth())
        Text("A little closer, with every call.", color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.fillMaxWidth().padding(top = 6.dp, bottom = 16.dp))
        OutlinedTextField(value = number, onValueChange = { onNumber(it.filter { c -> c.isDigit() || c in "+*#,;" }) }, modifier = Modifier.fillMaxWidth(), placeholder = { Text("Enter a number", modifier = Modifier.fillMaxWidth(), textAlign = TextAlign.Center) }, textStyle = MaterialTheme.typography.headlineMedium.copy(textAlign = TextAlign.Center), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone), singleLine = true, shape = RoundedCornerShape(20.dp))
        Spacer(Modifier.height(18.dp))
        val rows = listOf(listOf("1" to "", "2" to "ABC", "3" to "DEF"), listOf("4" to "GHI", "5" to "JKL", "6" to "MNO"), listOf("7" to "PQRS", "8" to "TUV", "9" to "WXYZ"), listOf("*" to "", "0" to "+", "#" to ""))
        OneHandedKeypad(hand) {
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
                Button(onClick = { onCall(number) }, enabled = number.isNotBlank(), modifier = Modifier.weight(1f).height(60.dp), shape = RoundedCornerShape(22.dp), colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary, contentColor = MaterialTheme.colorScheme.onPrimary)) { SIcon(Symbol.PHONE, color = MaterialTheme.colorScheme.onPrimary); Spacer(Modifier.width(12.dp)); Text("Call", fontSize = 18.sp) }
                Box(Modifier.size(60.dp).clip(RoundedCornerShape(22.dp)).combinedClickable(onClick = { onNumber(number.dropLast(1)) }, onLongClick = { onNumber("") }).semantics { contentDescription = "Delete digit; hold to clear number" }, contentAlignment = Alignment.Center) { SIcon(Symbol.BACKSPACE, color = MaterialTheme.colorScheme.onSurfaceVariant) }
            }
        }
        Text("Calls use your mobile network", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 18.dp, bottom = 12.dp))
    }
}
