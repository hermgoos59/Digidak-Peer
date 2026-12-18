package be.ledenlijst

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/** Onthoudt aan welke Google Sheet (via Apps Script web-app) de app gekoppeld is. */
class SyncPrefs(ctx: Context) {
    private val p = ctx.getSharedPreferences("sheet_sync", Context.MODE_PRIVATE)
    var url: String?
        get() = p.getString("url", null)
        set(v) { p.edit().putString("url", v).apply() }
    var key: String?
        get() = p.getString("key", null)
        set(v) { p.edit().putString("key", v).apply() }
    var lastSyncAt: Long
        get() = p.getLong("lastSyncAt", 0L)
        set(v) { p.edit().putLong("lastSyncAt", v).apply() }
    var dirty: Boolean
        get() = p.getBoolean("dirty", false)
        set(v) { p.edit().putBoolean("dirty", v).apply() }
    val isLinked: Boolean get() = !url.isNullOrBlank() && !key.isNullOrBlank()
}

/** Zet de rijen uit de Google Sheet om naar leden. */
object SheetData {
    class Parsed(val members: List<Member>, val needsWriteBack: Boolean)

    private fun norm(s: String) = s.lowercase().filter { it.isLetter() }

    fun toMembers(rows: List<List<String>>): Parsed {
        if (rows.isEmpty() || rows.all { r -> r.all { it.isBlank() } }) return Parsed(emptyList(), false)
        val header = rows[0].map { norm(it) }
        fun idx(vararg names: String) = header.indexOfFirst { it in names }
        val cVoor = idx("voornaam")
        val cNaam = idx("naam", "achternaam", "familienaam")
        val cGsm = idx("gsm", "gsmnummer", "mobiel", "mobielnummer")
        val cTel = idx("telefoon", "tel", "telefoonnummer", "vastnummer")
        val cMail = idx("email", "emailadres", "mail")
        val cGeb = idx("geboortedatum", "geboorte")
        val cAdres = idx("adres", "straat", "straatennummer", "straatenhuisnummer")
        val cPost = idx("postcode")
        val cGem = idx("gemeente", "woonplaats", "stad")
        val cVrij = idx("vrijwilliger")
        val cId = idx("id")
        if (cVoor < 0 && cNaam < 0) {
            error("Kolomkoppen niet herkend. De eerste rij van het blad moet Voornaam, Naam, ... bevatten.")
        }
        fun txt(r: List<String>, c: Int) = if (c in r.indices) r[c].trim() else ""

        val seen = HashSet<Long>()
        var needsWriteBack = false
        val withId = mutableListOf<Member>()
        val noId = mutableListOf<Member>()
        rows.drop(1).forEach { r ->
            val voor = txt(r, cVoor)
            val naam = txt(r, cNaam)
            if (voor.isBlank() && naam.isBlank()) return@forEach
            var id = txt(r, cId).toLongOrNull() ?: 0L
            if (id <= 0L || !seen.add(id)) { id = 0L; needsWriteBack = true }
            val m = Member(
                id = id, voornaam = voor, naam = naam,
                gsm = txt(r, cGsm), telefoon = txt(r, cTel), email = txt(r, cMail),
                geboortedatum = parseDate(txt(r, cGeb)),
                adres = txt(r, cAdres), postcode = txt(r, cPost), gemeente = txt(r, cGem),
                vrijwilliger = txt(r, cVrij).lowercase() in setOf("ja", "j", "yes", "y", "true", "1", "x", "waar")
            )
            if (id > 0L) withId.add(m) else noId.add(m)
        }
        // eerst leden met ID, zodat nieuwe automatische ID's niet botsen
        return Parsed(withId + noId, needsWriteBack)
    }
}

/** Praat met het Google Apps Script dat de Google Sheet bijwerkt. */
object SheetApi {
    private fun readAll(conn: HttpURLConnection): String {
        val code = conn.responseCode
        val stream = if (code in 200..299) conn.inputStream else conn.errorStream
        val text = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() } ?: ""
        if (code !in 200..299) throw IOException("Serverfout (HTTP $code)")
        return text
    }

    private fun parse(text: String): JSONObject {
        val o = try {
            JSONObject(text)
        } catch (e: Exception) {
            throw IOException("Onverwacht antwoord. Controleer de web-app-URL en of bij 'Wie heeft toegang' Iedereen staat.")
        }
        if (!o.optBoolean("ok")) throw IOException(o.optString("fout", "Onbekende fout"))
        return o
    }

    fun fetch(url: String, key: String): List<List<String>> {
        val full = url + (if (url.contains("?")) "&" else "?") + "key=" + URLEncoder.encode(key, "UTF-8")
        val conn = URL(full).openConnection() as HttpURLConnection
        conn.connectTimeout = 15000
        conn.readTimeout = 40000
        val arr = parse(readAll(conn)).getJSONArray("waarden")
        return (0 until arr.length()).map { i ->
            val r = arr.getJSONArray(i)
            (0 until r.length()).map { j -> r.optString(j, "") }
        }
    }

    fun push(url: String, key: String, members: List<Member>) {
        val rijen = JSONArray()
        members.forEach { m ->
            val r = JSONArray()
            r.put(m.voornaam); r.put(m.naam); r.put(m.gsm); r.put(m.telefoon); r.put(m.email)
            r.put(m.geboortedatum); r.put(m.adres); r.put(m.postcode); r.put(m.gemeente)
            r.put(if (m.vrijwilliger) "Ja" else "Nee")
            r.put(m.id)
            rijen.put(r)
        }
        val body = JSONObject().put("key", key).put("rijen", rijen).toString()
        val conn = URL(url).openConnection() as HttpURLConnection
        conn.requestMethod = "POST"
        conn.doOutput = true
        conn.connectTimeout = 15000
        conn.readTimeout = 60000
        conn.setRequestProperty("Content-Type", "text/plain; charset=utf-8")
        conn.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
        parse(readAll(conn))
    }
}
