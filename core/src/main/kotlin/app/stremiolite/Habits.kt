package app.stremiolite

import java.util.Calendar

/**
 * Every time something is played (a minute or more), on this device: when, what (and which episode),
 * how far and whether it was finished. Kept by month, the newest 3,000 plays. What Your habits counts.
 */
object ViewLog {
    private const val STORE = "viewlog"
    private const val KEEP = 3000

    class Play(val at: Long, val id: String, val type: String, val videoId: String, val pos: Long, val dur: Long, val done: Boolean) {
        val season get() = videoId.split(':').getOrNull(1)?.toIntOrNull()
        val episode get() = videoId.split(':').getOrNull(2)?.toIntOrNull()
    }

    private fun month(t: Long): String { val c = Calendar.getInstance(); c.timeInMillis = t; return "%04d-%02d".format(c.get(Calendar.YEAR), c.get(Calendar.MONTH) + 1) }

    fun add(id: String, type: String, videoId: String, pos: Long, dur: Long, done: Boolean, now: Long = System.currentTimeMillis()) {
        if (pos < 60_000 && !done) return
        val k = month(now)
        val line = listOf(now, id, type, videoId, pos, dur, if (done) 1 else 0).joinToString("|")
        val was = Platform.storage.get(STORE, k).orEmpty()
        val changes = LinkedHashMap<String, String?>()
        changes[k] = if (was.isEmpty()) line else "$was\n$line"
        // Too many: the oldest months go.
        val keys = Platform.storage.keys(STORE).sorted()
        var total = keys.sumOf { m -> if (m == k) 0 else Platform.storage.get(STORE, m).orEmpty().count { it == '\n' } + 1 }
        for (m in keys) { if (total <= KEEP || m == k) break; total -= Platform.storage.get(STORE, m).orEmpty().count { it == '\n' } + 1; changes[m] = null }
        Platform.storage.edit(STORE, changes)
    }

    fun all(): List<Play> = Platform.storage.keys(STORE).sorted().flatMap { m ->
        Platform.storage.get(STORE, m).orEmpty().split('\n').mapNotNull { l ->
            val a = l.split('|'); if (a.size < 7) null
            else a[0].toLongOrNull()?.let { Play(it, a[1], a[2], a[3], a[4].toLongOrNull() ?: 0, a[5].toLongOrNull() ?: 0, a[6] == "1") }
        }
    }

    fun since(): Long? = all().firstOrNull()?.at
}

/**
 * Your habits: what you watch, when, how you binge, how often you finish, all counted from your viewing
 * log and your library (no guessing). [kindOf] gives a title's kind (Kinds), [yearOf] its year.
 */
object Habits {
    class Stat(val label: String, val value: String, val note: String = "")
    class Section(val title: String, val stats: List<Stat>)

    class Library(val id: String, val type: String, val name: String, val watched: Boolean, val times: Int, val ms: Long, val last: Long)

    fun sections(log: List<ViewLog.Play>, lib: List<Library>, nameOf: (String) -> String, kindOf: (String) -> String?, yearOf: (String) -> Int?,
                 seasonSize: (String, Int) -> Int?): List<Section> {
        val out = ArrayList<Section>()
        val watched = lib.filter { it.watched }
        val films = watched.filter { it.type == "movie" }; val shows = watched.filter { it.type == "series" }

        // What you watch
        val hours = lib.sumOf { it.ms } / 3_600_000.0
        val kinds = watched.mapNotNull { kindOf(it.id) }.filter { it != "Other" }.groupingBy { it }.eachCount().entries.sortedByDescending { it.value }
        out += Section("What you watch", listOfNotNull(
            Stat("Films and shows", "${films.size} films · ${shows.size} shows", if (hours >= 1) "about ${hours.toInt()} hours in all" else ""),
            kinds.firstOrNull()?.let { top -> Stat("Most watched kind", top.key, "${top.value} of ${kinds.sumOf { it.value }} titles") },
            kinds.takeIf { it.size > 1 }?.let { k -> Stat("Then", k.drop(1).take(3).joinToString(" · ") { "${it.key} ${it.value}" }) },
            watched.mapNotNull { yearOf(it.id) }.takeIf { it.size >= 3 }?.let { ys ->
                val recent = Calendar.getInstance().get(Calendar.YEAR) - 5
                Stat("New or older", "${ys.count { it >= recent } * 100 / ys.size}% from the last five years", "")
            },
            lib.filter { it.type == "movie" && it.times > 1 }.sortedByDescending { it.times }.takeIf { it.isNotEmpty() }?.let { r ->
                Stat("Watched again", r.take(3).joinToString(", ") { it.name }, "${r.size} film" + (if (r.size == 1) "" else "s") + " more than once")
            },
        ))

        if (log.isEmpty()) return out
        // When you watch
        val cal = Calendar.getInstance()
        fun hourOf(t: Long): Int { cal.timeInMillis = t; return cal.get(Calendar.HOUR_OF_DAY) }
        fun dayOf(t: Long): Int { cal.timeInMillis = t; return cal.get(Calendar.DAY_OF_WEEK) }
        val parts = log.groupingBy { p -> when (hourOf(p.at)) { in 5..11 -> "Mornings"; in 12..16 -> "Afternoons"; in 17..21 -> "Evenings"; else -> "Late nights" } }.eachCount()
        val weekend = log.count { dayOf(it.at) == Calendar.SATURDAY || dayOf(it.at) == Calendar.SUNDAY }
        val busiest = log.groupingBy { dayOf(it.at) }.eachCount().maxByOrNull { it.value }?.key
        val days = listOf("", "Sundays", "Mondays", "Tuesdays", "Wednesdays", "Thursdays", "Fridays", "Saturdays")
        out += Section("When you watch", listOfNotNull(
            parts.maxByOrNull { it.value }?.let { Stat("Mostly", it.key, "${it.value * 100 / log.size}% of what you play") },
            Stat("Weekdays or weekends", "${(log.size - weekend) * 100 / log.size}% weekdays", "${weekend * 100 / log.size}% at weekends"),
            busiest?.let { Stat("Busiest day", days[it]) },
        ))

        // How you binge (episodes finished in a day)
        val eps = log.filter { it.type == "series" && it.done && it.season != null }
        val dayKey = { t: Long -> t / 86_400_000L }
        val perDay = eps.groupBy { it.id to dayKey(it.at) }.mapValues { it.value.map { p -> p.videoId }.distinct().size }
        val byShow = perDay.entries.groupBy { it.key.first }
        val binge = byShow.mapValues { (_, d) -> d.maxOf { it.value } }
        val avgDay = byShow.mapValues { (_, d) -> d.sumOf { it.value }.toDouble() / d.size }
        if (binge.isNotEmpty()) out += Section("How you binge", listOfNotNull(
            binge.maxByOrNull { it.value }?.let { Stat("Most binged", nameOf(it.key), "${it.value} episodes in a day") },
            Stat("Episodes a day", "%.1f".format(java.util.Locale.UK, perDay.values.average()), "on days you watch a show"),
            avgDay.filter { (id, _) -> (byShow[id]?.size ?: 0) >= 3 }.minByOrNull { it.value }?.let { Stat("Taken slowest", nameOf(it.key), "about one episode at a time") },
        ))

        // Finishing what you start
        val seasons = eps.groupBy { Triple(it.id, it.season!!, 0) }
        var started = 0; var finished = 0; val daysTo = ArrayList<Double>()
        val byKind = HashMap<String, Pair<Int, Int>>()
        seasons.forEach { (k, ps) ->
            val size = seasonSize(k.first, k.second) ?: return@forEach
            if (size <= 0) return@forEach
            started++
            val done = ps.map { it.episode }.distinct().size >= size
            if (done) { finished++; daysTo += (ps.maxOf { it.at } - ps.minOf { it.at }) / 86_400_000.0 }
            kindOf(k.first)?.let { kind -> val (s, f) = byKind[kind] ?: (0 to 0); byKind[kind] = (s + 1) to (f + if (done) 1 else 0) }
        }
        val filmPlays = log.filter { it.type == "movie" && it.dur > 0 }
        val stopped = filmPlays.filter { !it.done }
        out += Section("Finishing what you start", listOfNotNull(
            if (started > 0) Stat("Seasons finished", "$finished of $started", "seasons you've started here") else null,
            daysTo.takeIf { it.isNotEmpty() }?.let { Stat("Time to finish a season", "about ${maxOf(1, it.average().toInt())} days") },
            byKind.filter { it.value.first >= 2 }.maxByOrNull { it.value.second.toDouble() / it.value.first }?.let { Stat("Most finished", it.key) },
            if (filmPlays.size >= 3) Stat("Films finished", "${filmPlays.count { it.done } * 100 / filmPlays.size}%",
                if (stopped.isNotEmpty()) "stopped ones usually at ${(stopped.map { it.pos * 100 / it.dur }.average()).toInt()}%" else "") else null,
        ).takeIf { it.isNotEmpty() } ?: listOf(Stat("Seasons finished", "Not enough yet", "fills in as you watch")))
        return out
    }

    /** Plays by part of the day: Mornings, Afternoons, Evenings, Late nights (in that order). */
    fun dayParts(log: List<ViewLog.Play>): List<Pair<String, Int>> {
        val cal = Calendar.getInstance()
        val n = IntArray(4)
        log.forEach { p -> cal.timeInMillis = p.at; val h = cal.get(Calendar.HOUR_OF_DAY); n[when (h) { in 5..11 -> 0; in 12..16 -> 1; in 17..21 -> 2; else -> 3 }]++ }
        return listOf("Mornings" to n[0], "Afternoons" to n[1], "Evenings" to n[2], "Late nights" to n[3])
    }

    /** Seasons finished and started (of those whose size is known). */
    fun seasons(log: List<ViewLog.Play>, seasonSize: (String, Int) -> Int?): Pair<Int, Int> {
        var started = 0; var finished = 0
        log.filter { it.type == "series" && it.done && it.season != null }.groupBy { it.id to it.season!! }.forEach { (k, ps) ->
            val size = seasonSize(k.first, k.second) ?: return@forEach
            if (size <= 0) return@forEach
            started++
            if (ps.map { it.episode }.distinct().size >= size) finished++
        }
        return finished to started
    }

    /** Short lines for Browse's card ("Most binged lately: The Bear, 6 episodes in a day"). */
    fun highlights(sections: List<Section>): List<String> = sections.flatMap { s ->
        s.stats.filter { it.value.isNotEmpty() && it.value != "Not enough yet" && it.label != "Then" }.map { st ->
            st.label + ": " + st.value + (if (st.note.isNotEmpty()) " (${st.note})" else "")
        }
    }
}
