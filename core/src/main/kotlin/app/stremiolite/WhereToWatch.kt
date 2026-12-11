package app.stremiolite

import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.concurrent.ConcurrentHashMap

/**
 * "Where to watch" on a title's details, from TMDB with your own TMDB key: how it was first
 * released in your country (cinemas, a streaming service, TV) and where it's available now
 * (included with a service, free, to rent or buy: TMDB's data comes from JustWatch).
 */
object WhereToWatch {
    const val KEY_PAGE = "https://www.themoviedb.org/settings/api"
    private const val API = "https://api.themoviedb.org/3"
    private const val KEEP_MS = 24 * 3600_000L

    /** [released]: label → value lines, e.g. "UK cinemas" → "27 Nov 2026". */
    class Info(
        val released: List<Pair<String, String>>,
        val included: List<String>,
        val free: List<String>,
        val rent: List<String>,
        val buy: List<String>,
        val link: String,
        /** One word or two for lists: "Netflix", "Disney+", "Cinemas", "Digital" ("" if unknown). */
        val where: String = "",
        /** First cinema release (yours, else anywhere) and first digital or TV one (0 = none known). */
        val cinemaFrom: Long = 0,
        val digitalFrom: Long = 0,
    ) {
        /**
         * Not out to stream yet: its digital date is still ahead, or it opened in cinemas lately with
         * none announced and isn't on a service. Copies found before then are fakes or cams.
         */
        fun notOutYet(today: Long): Boolean = when {
            included.isNotEmpty() || rent.isNotEmpty() || buy.isNotEmpty() -> false
            digitalFrom > today -> true
            digitalFrom == 0L && cinemaFrom > 0 && today - cinemaFrom < 60 * 86_400_000L -> true
            else -> false
        }

        /** "in cinemas · Netflix 23 Dec", "in cinemas" (for a film [notOutYet]). */
        fun notOutLabel(today: Long): String {
            val inCinemas = cinemaFrom in 1..today
            val then = if (digitalFrom > today) (if (where.isNotBlank() && where != "Cinemas") where else "digital") + " " + ComingSoon.label(digitalFrom) else ""
            return listOf(if (inCinemas) "in cinemas" else "", then).filter { it.isNotBlank() }.joinToString(" · ").ifBlank { "not out to stream yet" }
        }

        /**
         * A film's word beside its facts, only while it matters: "IN CINEMAS" (showing, not out to stream
         * yet) or "STREAMING" (out to stream in the last 60 days); otherwise none.
         */
        fun tag(today: Long): String {
            if (notOutYet(today)) return if (cinemaFrom in 1..today) "IN CINEMAS" else ""
            val days = 86_400_000L
            val streamedFrom = if (digitalFrom in 1..today) digitalFrom else 0L
            return if (streamedFrom > 0 && today - streamedFrom < 60 * days) "STREAMING" else ""
        }

        val nothing get() = released.isEmpty() && included.isEmpty() && free.isEmpty() && rent.isEmpty() && buy.isEmpty()
    }

    class KeyRefused : Exception("TMDB didn't accept the key")

    private val cache = ConcurrentHashMap<String, Pair<Long, Info>>()
    private val failed = ConcurrentHashMap<String, String>()

    private fun cacheKey(type: String, id: String, region: String) = "$type|$id|$region"

    /** What's known for a title (null if not looked up lately). */
    fun known(type: String, id: String, region: String): Info? =
        cache[cacheKey(type, id, region)]?.takeIf { System.currentTimeMillis() - it.first < KEEP_MS }?.second

    fun error(type: String, id: String, region: String): String? = failed[cacheKey(type, id, region)]

    fun forget() { cache.clear(); failed.clear() }

    /** Region names for the details page: "GB" → "UK". */
    fun regionName(r: String) = when (r) { "GB" -> "UK"; "US" -> "US"; else -> r }

    /** Throws [KeyRefused] if TMDB turns the key down (for the health check). */
    fun checkKey(key: String) { get(key, "/configuration") }

    internal fun get(key: String, path: String): JSONObject {
        val bearer = key.startsWith("eyJ") // a TMDB "read access token" rather than the short API key
        val url = API + path + (if (bearer) "" else (if ('?' in path) "&" else "?") + "api_key=" + URLEncoder.encode(key, "UTF-8"))
        val c = URL(url).openConnection() as HttpURLConnection
        try {
            c.connectTimeout = 10_000
            c.readTimeout = 15_000
            c.setRequestProperty("Accept", "application/json")
            if (bearer) c.setRequestProperty("Authorization", "Bearer $key")
            val code = c.responseCode
            if (code == 401) throw KeyRefused()
            if (code >= 400) throw Http.HttpError(code)
            return JSONObject(c.inputStream.use { it.readBytes() }.toString(Charsets.UTF_8))
        } finally {
            c.disconnect()
        }
    }

    /** TMDB's id for a title: from "tmdb:123", or by looking up its IMDb id ("tt…"). */
    internal fun tmdbId(key: String, tv: Boolean, id: String, imdbUrl: String): String? {
        if (id.startsWith("tmdb:")) return id.removePrefix("tmdb:").substringBefore(':')
        val tt = Regex("tt\\d+").find(id)?.value ?: Regex("tt\\d+").find(imdbUrl)?.value ?: return null
        val r = get(key, "/find/$tt?external_source=imdb_id")
        val list = r.optJSONArray(if (tv) "tv_results" else "movie_results")
        return list?.optJSONObject(0)?.optLong("id")?.takeIf { it > 0 }?.toString()
    }

    private val months = listOf("Jan", "Feb", "Mar", "Apr", "May", "Jun", "Jul", "Aug", "Sep", "Oct", "Nov", "Dec")

    /** "2026-11-27…" → "27 Nov 2026". */
    fun nice(d: String): String {
        val m = Regex("(\\d{4})-(\\d{2})-(\\d{2})").find(d) ?: return d
        return "${m.groupValues[3].toInt()} ${months[m.groupValues[2].toInt() - 1]} ${m.groupValues[1]}"
    }

    /** Looks a title up (blocking) and keeps the answer for a day. */
    fun load(key: String, type: String, id: String, imdbUrl: String, region: String): Info {
        val ck = cacheKey(type, id, region)
        known(type, id, region)?.let { return it }
        try {
            val tv = type == "series" || type == "tv"
            val tmdb = tmdbId(key, tv, id, imdbUrl) ?: throw IllegalStateException("TMDB doesn't know this title")
            val o = get(key, if (tv) "/tv/$tmdb?append_to_response=watch/providers" else "/movie/$tmdb?append_to_response=release_dates,watch/providers")
            val included = names(o, region, "flatrate")
            val info = Info(
                if (tv) aired(o) else released(o, region),
                included,
                (names(o, region, "free") + names(o, region, "ads")).distinct(),
                names(o, region, "rent"),
                names(o, region, "buy"),
                o.optJSONObject("watch/providers")?.optJSONObject("results")?.optJSONObject(region)?.optString("link").orEmpty(),
                if (tv) showWhere(o) else filmWhere(o, region, included),
                if (tv) 0 else firstDate(o, region, setOf(2, 3)),
                if (tv) 0 else firstDate(o, region, setOf(4, 6)),
            )
            cache[ck] = System.currentTimeMillis() to info
            failed.remove(ck)
            return info
        } catch (e: Exception) {
            failed[ck] = if (e is KeyRefused) "TMDB didn't accept your key" else Guide.why(e)
            throw e
        }
    }

    /** The earliest release of [types] in [region], or anywhere if [region] has none (UTC day, 0 = none). */
    private fun firstDate(o: JSONObject, region: String, types: Set<Int>): Long {
        val all = o.optJSONObject("release_dates")?.optJSONArray("results") ?: return 0
        val countries = (0 until all.length()).mapNotNull { all.optJSONObject(it) }
        fun days(c: JSONObject) = c.optJSONArray("release_dates")?.let { a -> (0 until a.length()).mapNotNull { a.optJSONObject(it) } }.orEmpty()
            .filter { it.optInt("type") in types }.map { ComingSoon.day(it.optString("release_date")) }.filter { it > 0 }
        val mine = countries.firstOrNull { it.optString("iso_3166_1") == region }?.let { days(it) }.orEmpty()
        return (mine.ifEmpty { countries.flatMap { days(it) } }).minOrNull() ?: 0
    }

    private fun names(o: JSONObject, region: String, kind: String): List<String> {
        val a = o.optJSONObject("watch/providers")?.optJSONObject("results")?.optJSONObject(region)?.optJSONArray(kind) ?: return emptyList()
        return (0 until a.length()).mapNotNull { a.optJSONObject(it) }
            .sortedBy { it.optInt("display_priority", 999) }
            // One name per service: "Netflix basic with Ads" is still Netflix.
            .map { it.optString("provider_name").replace(" Amazon Channel", "").replace(" Apple TV Channel", "")
                .replace(Regex("\\s+(basic|standard)?\\s*with ads$", RegexOption.IGNORE_CASE), "").trim() }
            .filter { it.isNotBlank() }.distinct().take(8)
    }

    /**
     * A film's first releases in [region]: cinemas (with the date), digital (with the service
     * when TMDB notes it, e.g. Netflix), TV. If TMDB has nothing for the region, its first
     * release anywhere.
     */
    private fun released(o: JSONObject, region: String): List<Pair<String, String>> {
        val where = regionName(region)
        val all = o.optJSONObject("release_dates")?.optJSONArray("results")
        val mine = (0 until (all?.length() ?: 0)).mapNotNull { all!!.optJSONObject(it) }
            .firstOrNull { it.optString("iso_3166_1") == region }?.optJSONArray("release_dates")
        val dates = (0 until (mine?.length() ?: 0)).mapNotNull { mine!!.optJSONObject(it) }
            .sortedBy { it.optString("release_date") }
        val out = mutableListOf<Pair<String, String>>()
        fun first(vararg types: Int) = dates.firstOrNull { it.optInt("type") in types }
        fun note(d: JSONObject) = d.optString("note").trim().takeIf { it.isNotEmpty() && it.length < 40 }
        first(3, 2)?.let { d ->
            out += "$where cinemas" to nice(d.optString("release_date")) + if (d.optInt("type") == 2) " (limited)" else ""
        }
        first(4)?.let { d -> out += (note(d)?.let { "$it (digital)" } ?: "Digital") to nice(d.optString("release_date")) }
        if (out.isEmpty()) first(6)?.let { d -> out += (note(d)?.let { "TV: $it" } ?: "TV") to nice(d.optString("release_date")) }
        if (out.isEmpty()) first(5)?.let { d -> out += "DVD / Blu-ray" to nice(d.optString("release_date")) }
        if (out.isEmpty()) o.optString("release_date").takeIf { it.isNotBlank() }?.let { out += "First released" to nice(it) }
        return out
    }

    // ---- the short "where" for lists ---------------------------------------------------------

    private val SERVICES = listOf(
        "Netflix" to "Netflix", "Disney+" to "Disney+", "Disney Plus" to "Disney+", "Prime Video" to "Prime Video",
        "Amazon" to "Prime Video", "Apple TV" to "Apple TV+", "Apple" to "Apple TV+", "Paramount+" to "Paramount+",
        "HBO Max" to "Max", "Hulu" to "Hulu", "Peacock" to "Peacock", "Sky" to "Sky",
        "BBC" to "BBC", "ITV" to "ITVX", "Channel 4" to "Channel 4", "MUBI" to "MUBI", "Shudder" to "Shudder",
    )

    /** "Netflix", "Disney+"… for a note or network name that names a service, else null. */
    fun service(text: String?): String? {
        val t = text?.trim().orEmpty()
        if (t.isEmpty()) return null
        return SERVICES.firstOrNull { (k, _) -> Regex("(^|[^A-Za-z])" + Regex.escape(k) + "($|[^A-Za-z])", RegexOption.IGNORE_CASE).containsMatchIn(t) }?.second
    }

    private fun showWhere(o: JSONObject): String {
        val net = o.optJSONArray("networks")?.optJSONObject(0)?.optString("name").orEmpty()
        return service(net) ?: net.take(16)
    }

    private fun filmWhere(o: JSONObject, region: String, included: List<String>): String {
        included.firstOrNull()?.let { return service(it) ?: it }
        val all = o.optJSONObject("release_dates")?.optJSONArray("results")
        val countries = (0 until (all?.length() ?: 0)).mapNotNull { all!!.optJSONObject(it) }
        fun dates(c: JSONObject) = c.optJSONArray("release_dates")?.let { a -> (0 until a.length()).mapNotNull { a.optJSONObject(it) } }.orEmpty()
        val mine = countries.firstOrNull { it.optString("iso_3166_1") == region }?.let { dates(it) }.orEmpty()
        val everywhere = countries.flatMap { dates(it) }
        // A service named on a release (yours first, then anywhere): "Netflix", "Disney+".
        (mine + everywhere).firstNotNullOfOrNull { d -> service(d.optString("note")) }?.let { return it }
        // Made by a streamer.
        val makers = o.optJSONArray("production_companies")?.let { a -> (0 until a.length()).mapNotNull { a.optJSONObject(it)?.optString("name") } }.orEmpty()
        makers.firstOrNull { it.contains("Netflix", true) }?.let { return "Netflix" }
        makers.firstOrNull { it.startsWith("Apple", true) }?.let { return "Apple TV+" }
        if (mine.any { it.optInt("type") in listOf(2, 3) } || (mine.isEmpty() && everywhere.any { it.optInt("type") in listOf(2, 3) })) return "Cinemas"
        if ((mine.ifEmpty { everywhere }).any { it.optInt("type") == 4 }) return "Digital"
        return ""
    }

    /** A series: its network(s) and when it first aired. */
    private fun aired(o: JSONObject): List<Pair<String, String>> {
        val out = mutableListOf<Pair<String, String>>()
        val nets = o.optJSONArray("networks")?.let { a -> (0 until a.length()).mapNotNull { a.optJSONObject(it)?.optString("name") }.filter { it.isNotBlank() } }.orEmpty()
        if (nets.isNotEmpty()) out += "Network" to nets.take(3).joinToString(", ")
        o.optString("first_air_date").takeIf { it.isNotBlank() }?.let { out += "First aired" to nice(it) }
        return out
    }
}
