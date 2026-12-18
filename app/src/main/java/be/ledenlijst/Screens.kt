package be.ledenlijst

import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset

sealed interface Screen {
    data object List : Screen
    data class Detail(val id: Long) : Screen
    data class Edit(val id: Long?) : Screen
}

@Composable
fun App(vm: MemberViewModel = viewModel()) {
    val visible by vm.visible.collectAsStateWithLifecycle()
    val all by vm.all.collectAsStateWithLifecycle()
    val matches by vm.matches.collectAsStateWithLifecycle()
    val query by vm.query.collectAsStateWithLifecycle()
    val filter by vm.filter.collectAsStateWithLifecycle()
    val sortCol by vm.sortCol.collectAsStateWithLifecycle()
    val sortAsc by vm.sortAsc.collectAsStateWithLifecycle()
    val linked by vm.linked.collectAsStateWithLifecycle()
    val syncInfo by vm.syncInfo.collectAsStateWithLifecycle()
    val syncing by vm.syncing.collectAsStateWithLifecycle()
    val pendingLink by vm.pendingLink.collectAsStateWithLifecycle()
    var showLink by remember { mutableStateOf(false) }
    var screen by remember { mutableStateOf<Screen>(Screen.List) }
    val ctx = LocalContext.current
    val message by vm.message.collectAsStateWithLifecycle()
    LaunchedEffect(message) {
        message?.let { Toast.makeText(ctx, it, Toast.LENGTH_LONG).show(); vm.message.value = null }
    }

    if (showLink) {
        LinkDialog(
            onDismiss = { showLink = false },
            onLink = { u, k -> showLink = false; vm.link(u, k) }
        )
    }

    if (pendingLink) {
        AlertDialog(
            onDismissRequest = { vm.cancelLink() },
            title = { Text("Welke lijst wil je gebruiken?") },
            text = {
                Text(
                    "Er staan leden op je telefoon én in de Google Sheet. Kies welke versie blijft bestaan; " +
                        "de andere wordt overschreven."
                )
            },
            confirmButton = { TextButton(onClick = { vm.confirmLink(true) }) { Text("Sheet gebruiken") } },
            dismissButton = {
                Row {
                    TextButton(onClick = { vm.confirmLink(false) }) { Text("Telefoon gebruiken") }
                    TextButton(onClick = { vm.cancelLink() }) { Text("Annuleren") }
                }
            }
        )
    }

    BackHandler(enabled = screen != Screen.List) {
        screen = when (val s = screen) {
            is Screen.Edit -> if (s.id != null) Screen.Detail(s.id) else Screen.List
            else -> Screen.List
        }
    }

    when (val s = screen) {
        Screen.List -> ListScreen(
            members = visible, matches = matches, total = all.size, volunteers = all.count { it.vrijwilliger },
            query = query, filter = filter,
            onQuery = { vm.query.value = it }, onFilter = { vm.filter.value = it },
            sortCol = sortCol, sortAsc = sortAsc, onSort = { vm.onSort(it) },
            onOpen = { screen = Screen.Detail(it.id) },
            onAdd = { screen = Screen.Edit(null) },
            linked = linked, syncInfo = syncInfo, syncing = syncing,
            onSync = { vm.syncNow() },
            onLink = { showLink = true },
            onUnlink = { vm.unlink() }
        )
        is Screen.Detail -> {
            val m = all.firstOrNull { it.id == s.id }
            if (m == null) screen = Screen.List else DetailScreen(
                m, onBack = { screen = Screen.List },
                onEdit = { screen = Screen.Edit(m.id) },
                onDelete = { vm.delete(m); screen = Screen.List }
            )
        }
        is Screen.Edit -> {
            val existing = all.firstOrNull { it.id == s.id }
            EditScreen(
                initial = existing ?: Member(),
                isNew = existing == null,
                onCancel = { screen = if (existing != null) Screen.Detail(existing.id) else Screen.List },
                onSave = { vm.save(it); screen = if (existing != null) Screen.Detail(existing.id) else Screen.List }
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ListScreen(
    members: List<Member>, matches: List<Member>, total: Int, volunteers: Int, query: String, filter: Filter,
    onQuery: (String) -> Unit, onFilter: (Filter) -> Unit,
    sortCol: SortCol, sortAsc: Boolean, onSort: (SortCol) -> Unit,
    onOpen: (Member) -> Unit, onAdd: () -> Unit,
    linked: Boolean, syncInfo: String, syncing: Boolean,
    onSync: () -> Unit, onLink: () -> Unit, onUnlink: () -> Unit
) {
    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(stringResource(R.string.app_name))
                        Text("$total leden · $volunteers vrijwilligers", style = MaterialTheme.typography.bodySmall)
                        if (linked) {
                            Text(
                                "Google Sheet · $syncInfo",
                                style = MaterialTheme.typography.labelSmall,
                                maxLines = 1, overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                },
                actions = {
                    if (linked) {
                        IconButton(onClick = onSync, enabled = !syncing) {
                            Icon(Icons.Default.Sync, "Synchroniseren met Google Sheet")
                        }
                    }
                    var menu by remember { mutableStateOf(false) }
                    Box {
                        IconButton(onClick = { menu = true }) { Icon(Icons.Default.Cloud, "Google Sheet koppelen") }
                        DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                            DropdownMenuItem(
                                text = { Text(if (linked) "Opnieuw koppelen" else "Google Sheet koppelen") },
                                onClick = { menu = false; onLink() }
                            )
                            if (linked) {
                                DropdownMenuItem(
                                    text = { Text("Koppeling verwijderen") },
                                    onClick = { menu = false; onUnlink() }
                                )
                            }
                        }
                    }
                }
            )
        },
        floatingActionButton = {
            FloatingActionButton(onClick = onAdd) { Icon(Icons.Default.Add, "Lid toevoegen") }
        }
    ) { pad ->
        Column(Modifier.padding(pad).padding(horizontal = 16.dp)) {
            if (syncing) LinearProgressIndicator(Modifier.fillMaxWidth())
            OutlinedTextField(
                value = query, onValueChange = onQuery, singleLine = true,
                modifier = Modifier.fillMaxWidth(),
                placeholder = { Text("Zoeken op naam, gemeente, e-mail...") },
                leadingIcon = { Icon(Icons.Default.Search, null) }
            )
            Row(Modifier.padding(vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                val nVrij = matches.count { it.vrijwilliger }
                FilterChip(filter == Filter.ALLE, { onFilter(Filter.ALLE) }, { Text("Alle (${matches.size})") })
                FilterChip(filter == Filter.VRIJWILLIGERS, { onFilter(Filter.VRIJWILLIGERS) }, { Text("Vrijwilligers ($nVrij)") })
                FilterChip(filter == Filter.GEEN, { onFilter(Filter.GEEN) }, { Text("Geen vrijwilliger (${matches.size - nVrij})") })
            }
            if (query.isNotBlank() || filter != Filter.ALLE) {
                Text(
                    "${members.size} van $total leden gevonden",
                    style = MaterialTheme.typography.labelMedium,
                    modifier = Modifier.padding(bottom = 6.dp)
                )
            }
            Text("Sorteer op (tik nogmaals om de volgorde om te draaien)", style = MaterialTheme.typography.labelSmall)
            Row(
                Modifier.horizontalScroll(rememberScrollState()).padding(bottom = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                SortCol.values().forEach { col ->
                    val selected = sortCol == col
                    FilterChip(
                        selected = selected,
                        onClick = { onSort(col) },
                        label = { Text(col.label) },
                        trailingIcon = if (selected) {
                            {
                                Icon(
                                    if (sortAsc) Icons.Default.ArrowUpward else Icons.Default.ArrowDownward,
                                    if (sortAsc) "Oplopend" else "Aflopend",
                                    Modifier.size(16.dp)
                                )
                            }
                        } else null
                    )
                }
            }
            if (members.isEmpty()) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text(if (total == 0) "Nog geen leden. Tik op + om er een toe te voegen." else "Geen leden gevonden")
                }
            } else {
                LazyColumn(
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    contentPadding = PaddingValues(bottom = 88.dp)
                ) {
                    items(members, key = { it.id }) { m ->
                        Card(Modifier.fillMaxWidth().clickable { onOpen(m) }) {
                            Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                                Column(Modifier.weight(1f)) {
                                    Text("${m.voornaam} ${m.naam}", style = MaterialTheme.typography.titleMedium)
                                    val sub = listOf(m.gsm, m.email).firstOrNull { it.isNotBlank() }
                                    if (sub != null) Text(sub, style = MaterialTheme.typography.bodySmall)
                                    val loc = listOf(m.postcode, m.gemeente).filter { it.isNotBlank() }.joinToString(" ")
                                    if (loc.isNotBlank()) Text(loc, style = MaterialTheme.typography.bodySmall)
                                    val extra = when (sortCol) {
                                        SortCol.GSM -> m.gsm
                                        SortCol.TELEFOON -> m.telefoon
                                        SortCol.EMAIL -> m.email
                                        SortCol.GEBOORTEDATUM -> formatDate(m.geboortedatum)
                                        SortCol.ADRES -> m.adres
                                        else -> ""
                                    }
                                    if (extra.isNotBlank() && extra != sub)
                                        Text("${sortCol.label}: $extra", style = MaterialTheme.typography.bodySmall)
                                }
                                if (m.vrijwilliger) AssistChip(onClick = {}, label = { Text("Vrijwilliger") })
                            }
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DetailScreen(m: Member, onBack: () -> Unit, onEdit: () -> Unit, onDelete: () -> Unit) {
    val ctx = LocalContext.current
    var confirm by remember { mutableStateOf(false) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("${m.voornaam} ${m.naam}") },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.Default.ArrowBack, "Terug") } },
                actions = {
                    IconButton(onClick = onEdit) { Icon(Icons.Default.Edit, "Bewerken") }
                    IconButton(onClick = { confirm = true }) { Icon(Icons.Default.Delete, "Verwijderen") }
                }
            )
        }
    ) { pad ->
        Column(Modifier.padding(pad).padding(16.dp).verticalScroll(rememberScrollState())) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Default.Favorite, null)
                Spacer(Modifier.width(8.dp))
                Text(if (m.vrijwilliger) "Vrijwilliger" else "Geen vrijwilliger")
            }
            Spacer(Modifier.height(12.dp))
            Field("GSM", m.gsm) { ctx.startActivity(Intent(Intent.ACTION_DIAL, Uri.parse("tel:${m.gsm}"))) }
            Field("Telefoon", m.telefoon) { ctx.startActivity(Intent(Intent.ACTION_DIAL, Uri.parse("tel:${m.telefoon}"))) }
            Field("E-mail", m.email) { ctx.startActivity(Intent(Intent.ACTION_SENDTO, Uri.parse("mailto:${m.email}"))) }
            val dob = formatDate(m.geboortedatum)
            Field("Geboortedatum", if (dob.isBlank()) "" else dob + (ageOf(m.geboortedatum)?.let { " ($it jaar)" } ?: ""))
            Field("Adres", m.adres)
            Field("Postcode", m.postcode)
            Field("Gemeente", m.gemeente)
        }
    }

    if (confirm) AlertDialog(
        onDismissRequest = { confirm = false },
        title = { Text("Lid verwijderen?") },
        text = { Text("${m.voornaam} ${m.naam} wordt definitief verwijderd.") },
        confirmButton = { TextButton(onClick = { confirm = false; onDelete() }) { Text("Verwijderen") } },
        dismissButton = { TextButton(onClick = { confirm = false }) { Text("Annuleren") } }
    )
}

@Composable
private fun Field(label: String, value: String, onClick: (() -> Unit)? = null) {
    if (value.isBlank()) return
    Column(
        Modifier.fillMaxWidth()
            .then(if (onClick != null) Modifier.clickable { onClick() } else Modifier)
            .padding(vertical = 8.dp)
    ) {
        Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
        Text(value, style = MaterialTheme.typography.bodyLarge)
    }
    HorizontalDivider()
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EditScreen(initial: Member, isNew: Boolean, onCancel: () -> Unit, onSave: (Member) -> Unit) {
    var voornaam by remember { mutableStateOf(initial.voornaam) }
    var naam by remember { mutableStateOf(initial.naam) }
    var gsm by remember { mutableStateOf(initial.gsm) }
    var telefoon by remember { mutableStateOf(initial.telefoon) }
    var email by remember { mutableStateOf(initial.email) }
    var geboortedatum by remember { mutableStateOf(initial.geboortedatum) }
    var adres by remember { mutableStateOf(initial.adres) }
    var postcode by remember { mutableStateOf(initial.postcode) }
    var gemeente by remember { mutableStateOf(initial.gemeente) }
    var vrijwilliger by remember { mutableStateOf(initial.vrijwilliger) }
    var showPicker by remember { mutableStateOf(false) }
    val valid = voornaam.isNotBlank() || naam.isNotBlank()

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(if (isNew) "Nieuw lid" else "Lid bewerken") },
                navigationIcon = { IconButton(onClick = onCancel) { Icon(Icons.Default.ArrowBack, "Annuleren") } },
                actions = {
                    TextButton(enabled = valid, onClick = {
                        onSave(initial.copy(
                            voornaam = voornaam.trim(), naam = naam.trim(), gsm = gsm.trim(),
                            telefoon = telefoon.trim(), email = email.trim(), geboortedatum = geboortedatum,
                            adres = adres.trim(), postcode = postcode.trim(), gemeente = gemeente.trim(),
                            vrijwilliger = vrijwilliger
                        ))
                    }) { Text("Opslaan") }
                }
            )
        }
    ) { pad ->
        Column(
            Modifier.padding(pad).padding(16.dp).verticalScroll(rememberScrollState()).imePadding(),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            val words = KeyboardOptions(capitalization = KeyboardCapitalization.Words)
            OutlinedTextField(voornaam, { voornaam = it }, Modifier.fillMaxWidth(), label = { Text("Voornaam") }, singleLine = true, keyboardOptions = words)
            OutlinedTextField(naam, { naam = it }, Modifier.fillMaxWidth(), label = { Text("Naam") }, singleLine = true, keyboardOptions = words)
            OutlinedTextField(gsm, { gsm = it }, Modifier.fillMaxWidth(), label = { Text("GSM") }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone))
            OutlinedTextField(telefoon, { telefoon = it }, Modifier.fillMaxWidth(), label = { Text("Telefoon") }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone))
            OutlinedTextField(email, { email = it }, Modifier.fillMaxWidth(), label = { Text("E-mail") }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email))
            OutlinedTextField(
                value = formatDate(geboortedatum), onValueChange = {}, readOnly = true,
                modifier = Modifier.fillMaxWidth(), label = { Text("Geboortedatum") },
                trailingIcon = {
                    Row {
                        if (geboortedatum.isNotBlank()) IconButton(onClick = { geboortedatum = "" }) { Icon(Icons.Default.Close, "Wissen") }
                        IconButton(onClick = { showPicker = true }) { Icon(Icons.Default.DateRange, "Kies datum") }
                    }
                }
            )
            OutlinedTextField(adres, { adres = it }, Modifier.fillMaxWidth(), label = { Text("Adres (straat en nummer)") }, singleLine = true, keyboardOptions = words)
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(postcode, { postcode = it }, Modifier.weight(1f), label = { Text("Postcode") }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
                OutlinedTextField(gemeente, { gemeente = it }, Modifier.weight(2f), label = { Text("Gemeente") }, singleLine = true, keyboardOptions = words)
            }
            Row(
                Modifier.fillMaxWidth().clickable { vrijwilliger = !vrijwilliger },
                verticalAlignment = Alignment.CenterVertically
            ) {
                Checkbox(vrijwilliger, { vrijwilliger = it })
                Text("Vrijwilliger")
            }
        }
    }

    if (showPicker) {
        val startMillis = runCatching {
            LocalDate.parse(geboortedatum).atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
        }.getOrNull()
        val state = rememberDatePickerState(initialSelectedDateMillis = startMillis)
        DatePickerDialog(
            onDismissRequest = { showPicker = false },
            confirmButton = {
                TextButton(onClick = {
                    state.selectedDateMillis?.let {
                        geboortedatum = Instant.ofEpochMilli(it).atZone(ZoneOffset.UTC).toLocalDate().toString()
                    }
                    showPicker = false
                }) { Text("OK") }
            },
            dismissButton = { TextButton(onClick = { showPicker = false }) { Text("Annuleren") } }
        ) { DatePicker(state) }
    }
}

@Composable
fun LinkDialog(onDismiss: () -> Unit, onLink: (String, String) -> Unit) {
    var url by remember { mutableStateOf("") }
    var key by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Google Sheet koppelen") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    "Plak de web-app-URL van je Apps Script en het wachtwoord dat je in het script koos.",
                    style = MaterialTheme.typography.bodySmall
                )
                OutlinedTextField(
                    url, { url = it }, Modifier.fillMaxWidth(),
                    label = { Text("Web-app-URL") }, singleLine = true
                )
                OutlinedTextField(
                    key, { key = it }, Modifier.fillMaxWidth(),
                    label = { Text("Wachtwoord") }, singleLine = true
                )
            }
        },
        confirmButton = {
            TextButton(onClick = { onLink(url, key) }, enabled = url.isNotBlank() && key.isNotBlank()) { Text("Koppelen") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Annuleren") } }
    )
}
