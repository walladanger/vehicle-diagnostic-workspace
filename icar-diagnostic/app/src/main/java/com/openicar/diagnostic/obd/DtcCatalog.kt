package com.openicar.diagnostic.obd

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import com.openicar.diagnostic.AppLogger
import org.json.JSONObject
import java.io.File

/** One likely cause of a trouble code, ordered high → low likelihood. */
data class DtcCause(val label: String, val likelihood: String?)

/**
 * The rich, human-facing detail for a generic trouble code: what it means, the
 * likely causes, the parts involved, a repair difficulty/cost/time estimate, and
 * whether it lights the MIL / affects emissions / can trigger limp mode.
 */
data class DtcDetail(
    val title: String?,
    val description: String?,
    val causes: List<DtcCause>,
    val components: List<String>,
    val difficulty: String?,
    val diyPossible: Boolean?,
    val costText: String?,
    val hoursText: String?,
    val mil: Boolean?,
    val emissionsRelevant: Boolean?,
    val limpModePossible: Boolean?
)

/**
 * On-device lookup over the bundled DTC database (assets/dtc/dtc.db):
 *  - 18,805 code descriptions across 33 makes (source: Wal33D/dtc-database, MIT).
 *  - 9,533 enriched generic entries — causes, components, repair, flags
 *    (source: foerbsnavi/OBDex, data CC0 / tooling MIT).
 *
 * The read-only asset is copied to files storage once per app version, then
 * opened read-only. All lookups are context-free once [initialize] has run, so
 * [ObdDtcDecoder]/[UdsDtcDecoder]'s static description() calls keep working.
 * If the DB is unavailable (e.g. plain JUnit with no Android context), lookups
 * return null and callers fall back to the built-in curated map.
 */
object DtcCatalog {
    private const val ASSET = "dtc/dtc.db"
    private const val GENERIC = "GENERIC"

    @Volatile private var db: SQLiteDatabase? = null

    val isReady: Boolean get() = db != null

    /** Copy the bundled DB into files storage (once per app version) and open it. */
    fun initialize(context: Context) {
        if (db != null) return
        runCatching {
            val version = runCatching {
                @Suppress("DEPRECATION")
                context.packageManager.getPackageInfo(context.packageName, 0).versionCode
            }.getOrDefault(0)
            val dir = File(context.filesDir, "dtc").apply { mkdirs() }
            val out = File(dir, "dtc.db")
            val stamp = File(dir, "dtc.version")
            val current = stamp.takeIf { it.exists() }?.readText()?.trim()
            if (!out.exists() || current != version.toString()) {
                context.assets.open(ASSET).use { input ->
                    out.outputStream().use { input.copyTo(it) }
                }
                stamp.writeText(version.toString())
            }
            db = SQLiteDatabase.openDatabase(out.path, null, SQLiteDatabase.OPEN_READONLY)
            AppLogger.info("dtc", "DTC catalog opened (${out.length()} bytes)")
        }.onFailure {
            AppLogger.error("dtc", "DTC catalog unavailable", it)
        }
    }

    /**
     * Best description for [code], preferring one that matches the connected
     * [make] (codes like P1101 mean different things per make), then the generic
     * definition, then any definition on file. Null if the DB isn't open or the
     * code is unknown.
     */
    fun description(code: String, make: String?): String? {
        val active = db ?: return null
        val c = code.trim().uppercase()
        if (c.isEmpty()) return null
        if (!make.isNullOrBlank()) {
            lookup(active, c, make.trim().uppercase())?.let { return it }
        }
        return lookup(active, c, GENERIC) ?: lookupAny(active, c)
    }

    private fun lookup(active: SQLiteDatabase, code: String, make: String): String? =
        active.rawQuery(
            "SELECT description FROM descriptions WHERE code=? AND make=? LIMIT 1",
            arrayOf(code, make)
        ).use { if (it.moveToFirst()) it.getString(0) else null }

    private fun lookupAny(active: SQLiteDatabase, code: String): String? =
        active.rawQuery(
            "SELECT description FROM descriptions WHERE code=? LIMIT 1",
            arrayOf(code)
        ).use { if (it.moveToFirst()) it.getString(0) else null }

    /** The rich generic detail for [code], or null if none is on file. */
    fun detail(code: String): DtcDetail? {
        val active = db ?: return null
        val c = code.trim().uppercase()
        val json = active.rawQuery(
            "SELECT json FROM details WHERE code=? LIMIT 1", arrayOf(c)
        ).use { if (it.moveToFirst()) it.getString(0) else null } ?: return null
        return runCatching { parseDetail(json) }.getOrNull()
    }

    private fun parseDetail(json: String): DtcDetail {
        val o = JSONObject(json)
        val causes = o.optJSONArray("causes")?.let { arr ->
            (0 until arr.length()).mapNotNull { i ->
                val c = arr.optJSONObject(i) ?: return@mapNotNull null
                val label = c.optString("label").takeIf { it.isNotBlank() } ?: return@mapNotNull null
                DtcCause(label, c.optString("likelihood").takeIf { it.isNotBlank() })
            }
        } ?: emptyList()
        val components = o.optJSONArray("components")?.let { arr ->
            (0 until arr.length()).map { arr.optString(it).replace('_', ' ') }
        } ?: emptyList()
        val repair = o.optJSONObject("repair")
        val flags = o.optJSONObject("flags")
        return DtcDetail(
            title = o.optString("title").takeIf { it.isNotBlank() },
            description = o.optString("desc").takeIf { it.isNotBlank() },
            causes = causes,
            components = components,
            difficulty = repair?.optString("difficulty")?.takeIf { it.isNotBlank() },
            diyPossible = repair?.optBooleanOrNull("diy"),
            costText = repair?.optJSONArray("cost_eur")?.let { rangeText(it, "€") },
            hoursText = repair?.optJSONArray("hours")?.let { rangeText(it, suffix = " h") },
            mil = flags?.optBooleanOrNull("mil"),
            emissionsRelevant = flags?.optBooleanOrNull("emissions"),
            limpModePossible = flags?.optBooleanOrNull("limp")
        )
    }

    private fun rangeText(arr: org.json.JSONArray, prefix: String = "", suffix: String = ""): String? {
        if (arr.length() == 0) return null
        fun num(i: Int) = arr.opt(i)?.let {
            val d = (it as? Number)?.toDouble() ?: it.toString().toDoubleOrNull() ?: return@let null
            if (d == d.toLong().toDouble()) d.toLong().toString() else d.toString()
        }
        val lo = num(0) ?: return null
        val hi = if (arr.length() > 1) num(1) else null
        return if (hi != null && hi != lo) "$prefix$lo–$hi$suffix" else "$prefix$lo$suffix"
    }

    private fun JSONObject.optBooleanOrNull(key: String): Boolean? =
        if (has(key) && !isNull(key)) optBoolean(key) else null
}
