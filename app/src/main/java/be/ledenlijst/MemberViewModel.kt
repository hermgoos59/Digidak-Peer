package be.digidakpeer

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.room.withTransaction
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.CodingErrorAction
import java.time.LocalDate
import java.time.format.DateTimeFormatter

enum class Filter { ALLE, VRIJWILLIGERS, GEEN }

enum class SortCol(val label: String) {
    VOORNAAM("Voornaam"), NAAM("Naam"), GSM("GSM"), TELEFOON("Telefoon"), EMAIL("E-mail"),
    GEBOORTEDATUM("Geboortedatum"), ADRES("Adres"), POSTCODE("Postcode"),
    GEMEENTE("Gemeente"), VRIJWILLIGER("Vrijwilliger")
}

fun sortMembers(list: List<Member>, col: SortCol, asc: Boolean): List<Member> {
    fun key(m: Member): String = when (col) {
        SortCol.VOORNAAM -> m.voornaam
        SortCol.NAAM -> m.naam
        SortCol.GSM -> m.gsm
        SortCol.TELEFOON -> m.telefoon
        SortCol.EMAIL -> m.email
        SortCol.GEBOORTEDATUM -> m.geboortedatum
        SortCol.ADRES -> m.adres
        SortCol.POSTCODE -> m.postcode
        SortCol.GEMEENTE -> m.gemeente
        SortCol.VRIJWILLIGER -> if (m.vrijwilliger) "0" else "1" // oplopend = vrijwilligers eerst
    }.trim().lowercase()

    val (blank, filled) = list.partition { key(it).isBlank() }
    val main = compareBy<Member> { key(it) }
    val tie = compareBy<Member>({ it.naam.lowercase() }, { it.voornaam.lowercase() })
    val cmp = (if (asc) main else main.reversed()).then(tie)
    return filled.sortedWith(cmp) + blank.sortedWith(tie) // lege waarden altijd onderaan
}

class MemberViewModel(app: Application) : AndroidViewModel(app) {
    private val db = AppDatabase.get(app)
    private val dao = db.memberDao()

    val all: StateFlow<List<Member>> =
        dao.all().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val message = MutableStateFlow<String?>(null)
    val query = MutableStateFlow("")
    val filter = MutableStateFlow(Filter.ALLE)
    val sortCol = MutableStateFlow(SortCol.NAAM)
    val sortAsc = MutableStateFlow(true)

    fun onSort(col: SortCol) {
        if (sortCol.value == col) sortAsc.value = !sortAsc.value
        else { sortCol.value = col; sortAsc.value = true }
    }

    /** Leden die voldoen aan de zoekopdracht (nog zonder vrijwilligersfilter): basis voor de aantallen. */
    val matches: StateFlow<List<Member>> =
        combine(all, query) { list, q ->
            val needle = q.trim().lowercase()
            list.filter { m ->
                val hay = "${m.voornaam} ${m.naam} ${m.gsm} ${m.telefoon} ${m.email} ${m.adres} ${m.postcode} ${m.gemeente}".lowercase()
                needle.isEmpty() || hay.contains(needle)
            }
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val visible: StateFlow<List<Member>> =
        combine(matches, filter, sortCol, sortAsc) { list, f, sc, asc ->
            sortMembers(list.filter { m ->
                when (f) {
                    Filter.ALLE -> true
                    Filter.VRIJWILLIGERS -> m.vrijwilliger
                    Filter.GEEN -> !m.vrijwilliger
                }
            }, sc, asc)
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    // ---------- Synchronisatie met een Google Sheet (via Google Apps Script) ----------
    private val prefs = SyncPrefs(app)
    private val syncMutex = Mutex()
    val linked = MutableStateFlow(prefs.isLinked)
    val syncInfo = MutableStateFlow(infoText())
    val syncing = MutableStateFlow(false)
    val pendingLink = MutableStateFlow(false)
    private var pendingUrl = ""
    private var pendingKey = ""

    private fun infoText(): String {
        if (!prefs.isLinked) return ""
        val t = prefs.lastSyncAt
        val stamp = if (t == 0L) "nog niet gesynchroniseerd" else "gesynchroniseerd " +
            java.time.Instant.ofEpochMilli(t).atZone(java.time.ZoneId.systemDefault())
                .format(DateTimeFormatter.ofPattern("d/M HH:mm"))
        return (if (prefs.dirty) "wacht op verbinding · " else "") + stamp
    }

    private fun refreshInfo() {
        linked.value = prefs.isLinked
        syncInfo.value = infoText()
    }

    /** Google Sheet -> telefoon: de lijst op de telefoon wordt gelijk aan het blad. */
    private suspend fun pull(allowEmpty: Boolean = false): Int = withContext(Dispatchers.IO) {
        val url = prefs.url ?: error("Niet gekoppeld")
        val key = prefs.key ?: error("Niet gekoppeld")
        val parsed = SheetData.toMembers(SheetApi.fetch(url, key))
        if (parsed.members.isEmpty() && !allowEmpty && dao.all().first().isNotEmpty()) {
            push()
            message.value = "Het blad was leeg. Je lijst van de telefoon is teruggezet."
            return@withContext dao.all().first().size
        }
        db.withTransaction {
            dao.deleteAll()
            dao.insertAll(parsed.members)
        }
        prefs.dirty = false
        prefs.lastSyncAt = System.currentTimeMillis()
        if (parsed.needsWriteBack) push() // rijen zonder ID krijgen er een in het blad
        parsed.members.size
    }

    /** Telefoon -> Google Sheet: schrijft de volledige lijst naar het blad. */
    private suspend fun push() {
        withContext(Dispatchers.IO) {
            val url = prefs.url ?: error("Niet gekoppeld")
            val key = prefs.key ?: error("Niet gekoppeld")
            SheetApi.push(url, key, dao.all().first())
            prefs.lastSyncAt = System.currentTimeMillis()
            prefs.dirty = false
        }
    }

    /** Wijziging uitvoeren: eerst het blad inlezen, dan wijzigen, dan meteen terugschrijven. */
    private suspend fun mutate(block: suspend () -> Unit) {
        syncMutex.withLock {
            val isLinked = prefs.isLinked
            if (isLinked) {
                syncing.value = true
                if (!prefs.dirty) {
                    try { pull() } catch (e: Exception) { /* geen verbinding: lokaal verder */ }
                }
            }
            block()
            if (isLinked) {
                try {
                    push()
                } catch (e: Exception) {
                    prefs.dirty = true
                    message.value = "Opgeslagen op je telefoon, maar nog niet in de Google Sheet (${e.message ?: "geen verbinding"}). Tik later op synchroniseren."
                }
                syncing.value = false
                refreshInfo()
            }
        }
    }

    fun save(m: Member) = viewModelScope.launch { mutate { dao.upsert(m) } }
    fun delete(m: Member) = viewModelScope.launch { mutate { dao.delete(m) } }

    fun syncNow(quiet: Boolean = false) = viewModelScope.launch {
        if (!prefs.isLinked) return@launch
        syncMutex.withLock {
            syncing.value = true
            try {
                if (prefs.dirty) {
                    push()
                    if (!quiet) message.value = "Wijzigingen naar de Google Sheet geschreven"
                } else {
                    val n = pull()
                    if (!quiet) message.value = "Gesynchroniseerd: $n leden"
                }
            } catch (e: Exception) {
                if (!quiet) message.value = "Synchroniseren mislukt: ${e.message ?: "onbekende fout"}"
            }
            syncing.value = false
            refreshInfo()
        }
    }

    /** Koppelen: controleert de gegevens en kijkt of er al leden aan beide kanten staan. */
    fun link(url: String, key: String) = viewModelScope.launch {
        val u = url.trim()
        val k = key.trim()
        if (!u.startsWith("https://") || k.isEmpty()) {
            message.value = "Vul de web-app-URL (begint met https://) en het wachtwoord in."
            return@launch
        }
        syncMutex.withLock {
            syncing.value = true
            try {
                val remote = withContext(Dispatchers.IO) { SheetData.toMembers(SheetApi.fetch(u, k)) }
                val local = dao.all().first()
                when {
                    local.isEmpty() -> applyLink(u, k, useSheet = true)
                    remote.members.isEmpty() -> applyLink(u, k, useSheet = false)
                    else -> { pendingUrl = u; pendingKey = k; pendingLink.value = true }
                }
            } catch (e: Exception) {
                message.value = "Koppelen mislukt: ${e.message ?: "onbekende fout"}"
            }
            syncing.value = false
            refreshInfo()
        }
    }

    fun confirmLink(useSheet: Boolean) = viewModelScope.launch {
        pendingLink.value = false
        syncMutex.withLock {
            syncing.value = true
            try {
                applyLink(pendingUrl, pendingKey, useSheet)
            } catch (e: Exception) {
                message.value = "Koppelen mislukt: ${e.message ?: "onbekende fout"}"
            }
            syncing.value = false
            refreshInfo()
        }
    }

    fun cancelLink() { pendingLink.value = false }

    private suspend fun applyLink(url: String, key: String, useSheet: Boolean) {
        prefs.url = url
        prefs.key = key
        prefs.dirty = false
        prefs.lastSyncAt = 0L
        try {
            if (useSheet) {
                val n = pull(allowEmpty = true)
                message.value = "Gekoppeld. $n leden ingelezen uit de Google Sheet."
            } else {
                push()
                message.value = "Gekoppeld. Je ledenlijst staat nu in de Google Sheet."
            }
        } catch (e: Exception) {
            prefs.url = null
            prefs.key = null
            throw e
        }
    }

    fun unlink() {
        prefs.url = null
        prefs.key = null
        prefs.lastSyncAt = 0L
        prefs.dirty = false
        refreshInfo()
        message.value = "Koppeling verwijderd. Je leden blijven op de telefoon staan."
    }

    init {
        if (prefs.isLinked) syncNow(quiet = true)
    }

    fun import(uri: Uri) = viewModelScope.launch(Dispatchers.IO) {
        try {
            val bytes = getApplication<Application>().contentResolver
                .openInputStream(uri)?.use { it.readBytes() } ?: ByteArray(0)
            val rows = parseCsv(decode(bytes))
            if (rows.size < 2) { message.value = "Geen leden gevonden in het bestand."; return@launch }

            val header = rows[0].map { normalize(it) }
            fun col(vararg names: String) = header.indexOfFirst { it in names }
            val cVoor = col("voornaam")
            val cNaam = col("naam", "achternaam", "familienaam")
            val cGsm = col("gsm", "gsmnummer", "mobiel", "mobielnummer")
            val cTel = col("telefoon", "tel", "telefoonnummer", "vastnummer")
            val cMail = col("email", "emailadres", "mail", "emailadres")
            val cGeb = col("geboortedatum", "geboorte")
            val cAdres = col("adres", "straat", "straatennummer", "straatenhuisnummer")
            val cPost = col("postcode")
            val cGem = col("gemeente", "woonplaats", "stad")
            val cVrij = col("vrijwilliger")

            if (cVoor < 0 && cNaam < 0) {
                message.value = "Kolomkoppen niet herkend. De eerste rij moet Voornaam, Naam, ... bevatten."
                return@launch
            }
            fun cell(r: List<String>, c: Int) = if (c in r.indices) r[c].trim() else ""
            fun key(m: Member) = "${m.voornaam}|${m.naam}|${m.geboortedatum}".lowercase()

            val seen = dao.all().first().map { key(it) }.toMutableSet()
            val toAdd = mutableListOf<Member>()
            var skipped = 0
            rows.drop(1).forEach { r ->
                val m = Member(
                    voornaam = cell(r, cVoor), naam = cell(r, cNaam),
                    gsm = cell(r, cGsm), telefoon = cell(r, cTel), email = cell(r, cMail),
                    geboortedatum = parseDate(cell(r, cGeb)),
                    adres = cell(r, cAdres), postcode = cell(r, cPost), gemeente = cell(r, cGem),
                    vrijwilliger = cell(r, cVrij).lowercase() in setOf("ja", "j", "yes", "y", "true", "1", "x", "waar")
                )
                if (m.voornaam.isBlank() && m.naam.isBlank()) return@forEach
                if (seen.add(key(m))) toAdd.add(m) else skipped++
            }
            mutate { dao.insertAll(toAdd) }
            message.value = "${toAdd.size} leden toegevoegd" +
                if (skipped > 0) ", $skipped overgeslagen (bestaan al)." else "."
        } catch (e: Exception) {
            message.value = "Importeren mislukt: ${e.message ?: "onbekende fout"}"
        }
    }

    fun export(uri: Uri) = viewModelScope.launch(Dispatchers.IO) {
        val members = dao.all().first()
        val cols = listOf("Voornaam", "Naam", "GSM", "Telefoon", "Email", "Geboortedatum",
            "Adres", "Postcode", "Gemeente", "Vrijwilliger")
        fun esc(s: String) = "\"" + s.replace("\"", "\"\"") + "\""
        val sb = StringBuilder("\uFEFF").append(cols.joinToString(";")).append("\n")
        members.forEach { m ->
            sb.append(listOf(
                m.voornaam, m.naam, m.gsm, m.telefoon, m.email, formatDate(m.geboortedatum),
                m.adres, m.postcode, m.gemeente, if (m.vrijwilliger) "Ja" else "Nee"
            ).joinToString(";") { esc(it) }).append("\n")
        }
        getApplication<Application>().contentResolver.openOutputStream(uri)?.use {
            it.write(sb.toString().toByteArray(Charsets.UTF_8))
        }
    }
}

private fun normalize(s: String) =
    s.lowercase().filter { it.isLetter() }

private fun decode(bytes: ByteArray): String {
    val text = try {
        Charsets.UTF_8.newDecoder()
            .onMalformedInput(CodingErrorAction.REPORT)
            .onUnmappableCharacter(CodingErrorAction.REPORT)
            .decode(ByteBuffer.wrap(bytes)).toString()
    } catch (e: CharacterCodingException) {
        String(bytes, charset("windows-1252")) // Excel "ANSI" bestanden
    }
    return text.removePrefix("\uFEFF")
}

/** Leest CSV met ; , of tab als scheidingsteken en aanhalingstekens. */
fun parseCsv(text: String): List<List<String>> {
    val firstLine = text.lineSequence().firstOrNull() ?: return emptyList()
    val delim = listOf(';', ',', '\t').maxBy { d -> firstLine.count { it == d } }
    val rows = mutableListOf<List<String>>()
    var row = mutableListOf<String>()
    val sb = StringBuilder()
    var inQuotes = false
    var i = 0
    while (i < text.length) {
        val c = text[i]
        when {
            inQuotes -> {
                if (c == '"') {
                    if (i + 1 < text.length && text[i + 1] == '"') { sb.append('"'); i++ } else inQuotes = false
                } else sb.append(c)
            }
            c == '"' -> inQuotes = true
            c == delim -> { row.add(sb.toString()); sb.clear() }
            c == '\n' || c == '\r' -> {
                if (c == '\r' && i + 1 < text.length && text[i + 1] == '\n') i++
                row.add(sb.toString()); sb.clear()
                rows.add(row); row = mutableListOf()
            }
            else -> sb.append(c)
        }
        i++
    }
    if (sb.isNotEmpty() || row.isNotEmpty()) { row.add(sb.toString()); rows.add(row) }
    return rows.filter { r -> r.any { it.isNotBlank() } }
}

fun parseDate(s: String): String {
    val t = s.trim().substringBefore('T').substringBefore(' ')
    if (t.isEmpty()) return ""
    for (f in listOf("d/M/yyyy", "d-M-yyyy", "d.M.yyyy", "yyyy-M-d", "yyyy/M/d")) {
        val d = runCatching { LocalDate.parse(t, DateTimeFormatter.ofPattern(f)) }.getOrNull()
        if (d != null && d.year in 1900..2100) return d.toString() // onzinnige jaartallen worden genegeerd
    }
    return ""
}

fun formatDate(iso: String): String = runCatching {
    LocalDate.parse(iso).format(DateTimeFormatter.ofPattern("dd-MM-yyyy"))
}.getOrDefault("")

fun ageOf(iso: String): Int? = runCatching {
    java.time.temporal.ChronoUnit.YEARS.between(LocalDate.parse(iso), LocalDate.now()).toInt()
}.getOrNull()
