package app.stremiolite

import java.util.Calendar

/**
 * Every time something is played (a minute or more), on this device: when, what (and which episode),
 * how far and whether it was finished. Kept by month, the newest 3,000 plays. What Your habits counts.
 */
object ViewLog {
    private const val STORE = "viewlog"
    private const val KEEP = 3000

    class Play(val at: Long, val id: String, val type: String, val videoId: String, val pos: Long, val dur: Long, val done: Boolean,
               val from: Long = -1, val started: Long = 0) {
        val season get() = videoId.split(':').getOrNull(1)?.toIntOrNull()
        val episode get() = videoId.split(':').getOrNull(2)?.toIntOrNull()
        /** How much was watched this time (where it started is known; else up to an hour of where it got to). */
        val watched get() = if (from >= 0) (pos - from).coerceAtLeast(0) else minOf(pos, 3_600_000L)
        /** When this sitting with it began. */
        val begin get() = if (started > 0) started else at - watched
    }

    private fun month(t: Long): String { val c = Calendar.getInstance(); c.timeInMillis = t; return "%04d-%02d".format(c.get(Calendar.YEAR), c.get(Calendar.MONTH) + 1) }

    fun add(id: String, type: String, videoId: String, pos: Long, dur: Long, done: Boolean, from: Long = -1, started: Long = 0, now: Long = System.currentTimeMillis()) {
        if (pos < 60_000 && !done) return
        val k = month(now)
        val line = listOf(now, id, type, videoId, pos, dur, if (done) 1 else 0, from, started).joinToString("|")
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
            else a[0].toLongOrNull()?.let { Play(it, a[1], a[2], a[3], a[4].toLongOrNull() ?: 0, a[5].toLongOrNull() ?: 0, a[6] == "1",
                a.getOrNull(7)?.toLongOrNull() ?: -1, a.getOrNull(8)?.toLongOrNull() ?: 0) }
        }
    }

    fun since(): Long? = all().firstOrNull()?.at
}

/**
 * What you do around playing, on this device: opening the app ("open"), opening a title ("title"),
 * pressing play ("play"), the Basket ("basket+", "basket-"), and the picks you were shown ("offer").
 * Kept by month, the newest 6,000. What the app's own measures are counted from.
 */
object Events {
    private const val STORE = "events"
    class Event(val at: Long, val kind: String, val id: String)
    private val offeredToday = HashSet<String>()
    @Volatile private var offeredDay = 0L

    fun add(kind: String, id: String = "", now: Long = System.currentTimeMillis()) {
        runCatching {
            val c = Calendar.getInstance(); c.timeInMillis = now
            val k = "%04d-%02d".format(c.get(Calendar.YEAR), c.get(Calendar.MONTH) + 1)
            val was = Platform.storage.get(STORE, k).orEmpty()
            val line = "$now|$kind|$id"
            val changes = LinkedHashMap<String, String?>()
            changes[k] = if (was.isEmpty()) line else "$was\n$line"
            val keys = Platform.storage.keys(STORE).sorted()
            if (keys.size > 4) keys.take(keys.size - 4).forEach { if (it != k) changes[it] = null }
            Platform.storage.edit(STORE, changes)
        }
    }

    /** A pick shown to you (once a day per title is enough). */
    fun offer(ids: List<String>) {
        val day = System.currentTimeMillis() / 86_400_000L
        synchronized(offeredToday) {
            if (day != offeredDay) { offeredToday.clear(); offeredDay = day }
            ids.filter { offeredToday.add(it) }
        }.forEach { add("offer", it) }
    }

    fun all(): List<Event> = Platform.storage.keys(STORE).sorted().flatMap { m ->
        Platform.storage.get(STORE, m).orEmpty().split('\n').mapNotNull { l ->
            val a = l.split('|'); if (a.size < 3) null else a[0].toLongOrNull()?.let { Event(it, a[1], a[2]) }
        }
    }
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
                 seasonSize: (String, Int) -> Int?, events: List<Events.Event> = emptyList(), fact: (String) -> Facts.Fact? = { null },
                 scoreOf: (String) -> Double? = { null }, now: Long = System.currentTimeMillis()): List<Section> {
        val out = ArrayList<Section>()
        val DAY = 86_400_000L
        val watched = lib.filter { it.watched }
        val films = watched.filter { it.type == "movie" }; val shows = watched.filter { it.type == "series" }
        fun pct(a: Int, b: Int) = if (b == 0) 0 else a * 100 / b
        fun mins(ms: Long): String { val m = (ms / 60_000).toInt(); return if (m >= 90) "%.1f h".format(java.util.Locale.UK, m / 60.0).replace(".0 h", " h") else "$m min" }
        fun date(s: String): Long? = runCatching { java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.UK).parse(s)?.time }.getOrNull()

        // ---- What you watch
        val hours = lib.sumOf { it.ms } / 3_600_000.0
        val kinds = watched.mapNotNull { kindOf(it.id) }.filter { it != "Other" }.groupingBy { it }.eachCount().entries.sortedByDescending { it.value }
        out += Section("What you watch", listOfNotNull(
            Stat("Films and shows", "${films.size} films · ${shows.size} shows", if (hours >= 1) "about ${hours.toInt()} hours in all" else ""),
            kinds.firstOrNull()?.let { top -> Stat("Most watched kind", top.key, "${top.value} of ${kinds.sumOf { it.value }} titles") },
            kinds.takeIf { it.size > 1 }?.let { k -> Stat("Then", k.drop(1).take(3).joinToString(" · ") { "${it.key} ${it.value}" }) },
            watched.mapNotNull { yearOf(it.id) }.takeIf { it.size >= 3 }?.let { ys ->
                val recent = Calendar.getInstance().get(Calendar.YEAR) - 5
                Stat("New or older", "${pct(ys.count { it >= recent }, ys.size)}% from the last five years")
            },
            lib.filter { it.type == "movie" && it.times > 1 }.sortedByDescending { it.times }.takeIf { it.isNotEmpty() }?.let { r ->
                Stat("Watched again", r.take(3).joinToString(", ") { it.name }, "${r.size} film" + (if (r.size == 1) "" else "s") + " more than once")
            },
            watched.flatMap { fact(it.id)?.people.orEmpty() }.groupingBy { it }.eachCount().filter { it.value >= 2 }.entries.sortedByDescending { it.value }.take(3)
                .takeIf { it.isNotEmpty() }?.let { p -> Stat("People you keep watching", p.joinToString(" · ") { "${it.key} (${it.value})" }) },
        ))

        // ---- Which you enjoy more: the open question after a score, counted by kind.
        val prefer = kindPrefs(events, kindOf)
        if (prefer.isNotEmpty()) out += Section("Which you enjoy more", listOf(
            Stat("Picked over other kinds", prefer.entries.sortedByDescending { it.value.first.toDouble() / it.value.second }.take(4)
                .joinToString(" · ") { "${it.key} ${it.value.first} of ${it.value.second}" }, "when asked which of two you enjoyed more"),
        ))

        // ---- Your score against everyone's
        val vs = watched.mapNotNull { t -> val me = scoreOf(t.id); val them = fact(t.id)?.vote; if (me != null && them != null && them > 0) Triple(t, me, them) else null }
        if (vs.size >= 3) {
            val diff = vs.map { it.second - it.third }.average()
            out += Section("Your score against everyone's", listOfNotNull(
                Stat("On average", (if (diff >= 0) "+" else "") + "%.1f".format(java.util.Locale.UK, diff), if (diff >= 0.3) "you score higher than most" else if (diff <= -0.3) "you're harder to please than most" else "about the same as everyone"),
                vs.maxByOrNull { it.second - it.third }?.let { Stat("You rate higher than most", it.first.name, "you ${it.second} · everyone %.1f".format(java.util.Locale.UK, it.third)) },
                vs.minByOrNull { it.second - it.third }?.takeIf { it.second < it.third }?.let { Stat("You rate lower than most", it.first.name, "you ${it.second} · everyone %.1f".format(java.util.Locale.UK, it.third)) },
            ))
        }

        if (log.isEmpty()) return out
        val cal = Calendar.getInstance()
        fun hourOf(t: Long): Int { cal.timeInMillis = t; return cal.get(Calendar.HOUR_OF_DAY) }
        fun dayOf(t: Long): Int { cal.timeInMillis = t; return cal.get(Calendar.DAY_OF_WEEK) }
        fun part(t: Long) = when (hourOf(t)) { in 5..11 -> "Mornings"; in 12..16 -> "Afternoons"; in 17..21 -> "Evenings"; else -> "Late nights" }
        val days = listOf("", "Sundays", "Mondays", "Tuesdays", "Wednesdays", "Thursdays", "Fridays", "Saturdays")

        // Sittings: plays less than 20 minutes apart are one sitting.
        val sorted = log.sortedBy { it.begin }
        val sittings = ArrayList<MutableList<ViewLog.Play>>()
        sorted.forEach { p -> val last = sittings.lastOrNull(); if (last != null && p.begin - last.last().at < 20 * 60_000L) last += p else sittings += mutableListOf(p) }
        fun len(s: List<ViewLog.Play>) = s.sumOf { it.watched }

        // ---- When you watch
        val weekend = log.count { dayOf(it.at) == Calendar.SATURDAY || dayOf(it.at) == Calendar.SUNDAY }
        val busiest = log.groupingBy { dayOf(it.at) }.eachCount().maxByOrNull { it.value }?.key
        val moments = log.groupBy { part(it.at) }.mapNotNull { (p, ps) ->
            ps.mapNotNull { kindOf(it.id) }.filter { it != "Other" }.groupingBy { it }.eachCount().maxByOrNull { it.value }?.takeIf { ps.size >= 3 }?.let { "$p: ${it.key.lowercase()}" }
        }
        val weekdayLen = sittings.filter { dayOf(it[0].begin) !in listOf(Calendar.SATURDAY, Calendar.SUNDAY) }.map { len(it) }
        val weekendLen = sittings.filter { dayOf(it[0].begin) in listOf(Calendar.SATURDAY, Calendar.SUNDAY) }.map { len(it) }
        out += Section("When you watch", listOfNotNull(
            log.groupingBy { part(it.at) }.eachCount().maxByOrNull { it.value }?.let { Stat("Mostly", it.key, "${pct(it.value, log.size)}% of what you play") },
            Stat("Weekdays or weekends", "${pct(log.size - weekend, log.size)}% weekdays", "${pct(weekend, log.size)}% at weekends"),
            busiest?.let { Stat("Busiest day", days[it]) },
            moments.takeIf { it.isNotEmpty() }?.let { Stat("What fits when", it.joinToString(" · ")) },
            if (sittings.size >= 3) Stat("A usual sitting", (if (weekdayLen.isNotEmpty()) "weekdays " + mins(weekdayLen.average().toLong()) else "") +
                (if (weekdayLen.isNotEmpty() && weekendLen.isNotEmpty()) " · " else "") + (if (weekendLen.isNotEmpty()) "weekends " + mins(weekendLen.average().toLong()) else "")) else null,
        ))

        // ---- How you binge
        val eps = log.filter { it.type == "series" && it.done && it.season != null }
        val perDay = eps.groupBy { it.id to it.at / DAY }.mapValues { it.value.map { p -> p.videoId }.distinct().size }
        val byShow = perDay.entries.groupBy { it.key.first }
        val binge = byShow.mapValues { (_, d) -> d.maxOf { it.value } }
        val avgDay = byShow.mapValues { (_, d) -> d.sumOf { it.value }.toDouble() / d.size }
        if (binge.isNotEmpty()) out += Section("How you binge", listOfNotNull(
            binge.maxByOrNull { it.value }?.let { Stat("Most binged", nameOf(it.key), "${it.value} episodes in a day") },
            Stat("Episodes a day", "%.1f".format(java.util.Locale.UK, perDay.values.average()), "on days you watch a show"),
            avgDay.filter { (id, _) -> (byShow[id]?.size ?: 0) >= 3 }.minByOrNull { it.value }?.let { Stat("Taken slowest", nameOf(it.key), "about one episode at a time") },
        ))

        // ---- Pace: speeding up or slowing down (the last gaps between episodes against the ones before), and where you stop.
        val showPlays = eps.groupBy { it.id }.mapValues { (_, ps) -> ps.sortedBy { it.at } }
        val faster = ArrayList<String>(); val slower = ArrayList<String>()
        showPlays.forEach { (id, ps) ->
            if (ps.size < 5 || now - ps.last().at > 60 * DAY) return@forEach
            val gaps = ps.zipWithNext { a, b -> (b.at - a.at).toDouble() / DAY }
            val recent = gaps.takeLast(3).average(); val before = gaps.dropLast(3).takeIf { it.isNotEmpty() }?.average() ?: return@forEach
            if (recent < before * 0.6) faster += nameOf(id) else if (recent > before * 1.7 && recent > 1.5) slower += nameOf(id)
        }
        val stops = HashMap<String, MutableList<String>>()
        showPlays.forEach { (id, ps) ->
            val last = ps.last(); val s = last.season ?: return@forEach; val e = last.episode ?: return@forEach
            if (now - last.at < 21 * DAY) return@forEach
            val size = seasonSize(id, s) ?: return@forEach
            if (e >= size) return@forEach
            val where = when { e == 1 -> "after the first episode"; e <= 3 -> "early on"; e >= size - 1 -> "one from the end"; else -> "mid-season" }
            stops.getOrPut(where) { ArrayList() } += nameOf(id)
        }
        val pace = listOfNotNull(
            faster.takeIf { it.isNotEmpty() }?.let { Stat("Speeding up", it.take(3).joinToString(", "), "hooked: the gaps between episodes are shrinking") },
            slower.takeIf { it.isNotEmpty() }?.let { Stat("Slowing down", it.take(3).joinToString(", "), "the gaps between episodes are growing") },
        ) + stops.entries.sortedByDescending { it.value.size }.map { (w, names) -> Stat("Stopped $w", names.take(3).joinToString(", "), "${names.size} show" + (if (names.size == 1) "" else "s")) }
        if (pace.isNotEmpty()) out += Section("Pace", pace)

        // ---- Finishing what you start, overall and by kind
        val seasons = eps.groupBy { it.id to it.season!! }
        var started = 0; var finished = 0; val daysTo = ArrayList<Double>()
        val byKind = HashMap<String, Pair<Int, Int>>()
        fun count(id: String, done: Boolean) { kindOf(id)?.takeIf { it != "Other" }?.let { kind -> val (st, f) = byKind[kind] ?: (0 to 0); byKind[kind] = (st + 1) to (f + if (done) 1 else 0) } }
        seasons.forEach { (k, ps) ->
            val size = seasonSize(k.first, k.second) ?: return@forEach
            if (size <= 0) return@forEach
            started++
            val done = ps.map { it.episode }.distinct().size >= size
            if (done) { finished++; daysTo += (ps.maxOf { it.at } - ps.minOf { it.at }).toDouble() / DAY }
            count(k.first, done)
        }
        val filmPlays = log.filter { it.type == "movie" && it.dur > 0 }
        filmPlays.groupBy { it.id }.forEach { (id, ps) -> count(id, ps.any { it.done }) }
        val stopped = filmPlays.filter { !it.done }
        out += Section("Finishing what you start", listOfNotNull(
            if (started > 0) Stat("Seasons finished", "$finished of $started", "seasons you've started here") else null,
            daysTo.takeIf { it.isNotEmpty() }?.let { Stat("Time to finish a season", "about ${maxOf(1, it.average().toInt())} days") },
            byKind.filter { it.value.first >= 2 }.entries.sortedByDescending { it.value.second.toDouble() / it.value.first }.takeIf { it.isNotEmpty() }?.let { k ->
                Stat("Finished, by kind", k.take(4).joinToString(" · ") { "${it.key} ${pct(it.value.second, it.value.first)}%" })
            },
            if (filmPlays.size >= 3) Stat("Films finished", "${pct(filmPlays.count { it.done }, filmPlays.size)}%",
                if (stopped.isNotEmpty()) "stopped ones usually at ${(stopped.map { it.pos * 100 / it.dur }.average()).toInt()}%" else "") else null,
        ).takeIf { it.isNotEmpty() } ?: listOf(Stat("Seasons finished", "Not enough yet", "fills in as you watch")))

        // ---- Coming back: new seasons started within a month of coming out
        val returning = seasons.keys.filter { it.second >= 2 }.mapNotNull { (id, s) ->
            val aired = fact(id)?.seasonDates?.get(s)?.let { date(it) } ?: return@mapNotNull null
            val first = seasons[id to s]!!.minOf { it.at }
            Triple(id, s, first - aired <= 30 * DAY && first >= aired - DAY)
        }
        if (returning.isNotEmpty()) out += Section("Coming back", listOfNotNull(
            Stat("New seasons started within a month", "${returning.count { it.third }} of ${returning.size}", "real favourites come back straight away"),
            returning.filter { it.third }.map { nameOf(it.first) }.distinct().takeIf { it.isNotEmpty() }?.let { Stat("Straight back to", it.take(3).joinToString(", ")) },
        ))

        // ---- Early or catch-up: first played within two months of coming out
        val firsts = log.groupBy { it.id }.mapNotNull { (id, ps) ->
            val f = fact(id) ?: return@mapNotNull null
            val first = ps.minByOrNull { it.at }!!
            val rel = (if (first.type == "series") first.season?.let { f.seasonDates[it] } else null) ?: f.date
            date(rel)?.let { (first.at - it) <= 60 * DAY }
        }
        if (firsts.size >= 3) out += Section("Early or catch-up", listOf(
            Stat("Watched within two months of coming out", "${pct(firsts.count { it }, firsts.size)}%", if (firsts.count { it } * 2 >= firsts.size) "you watch things as they arrive" else "you catch up later"),
        ))

        // ---- Records
        val dayEps = eps.groupBy { it.at / DAY }.mapValues { it.value.map { p -> p.videoId }.distinct().size }
        val activeDays = log.map { it.at / DAY }.distinct().sorted()
        var streak = 0; var best = 0; var prev = -2L
        activeDays.forEach { d -> streak = if (d == prev + 1) streak + 1 else 1; best = maxOf(best, streak); prev = d }
        val fmt = java.text.SimpleDateFormat("d MMM", java.util.Locale.UK)
        out += Section("Records", listOfNotNull(
            sittings.maxByOrNull { len(it) }?.let { s -> Stat("Longest sitting", mins(len(s)), fmt.format(java.util.Date(s[0].begin))) },
            dayEps.maxByOrNull { it.value }?.takeIf { it.value >= 2 }?.let { Stat("Biggest binge day", "${it.value} episodes", fmt.format(java.util.Date(it.key * DAY))) },
            if (best >= 2) Stat("Longest streak", "$best days in a row") else null,
        ))

        // ---- Month by month
        fun monthOf(t: Long): Int { cal.timeInMillis = t; return cal.get(Calendar.YEAR) * 12 + cal.get(Calendar.MONTH) }
        val thisMonth = monthOf(now)
        val hThis = log.filter { monthOf(it.at) == thisMonth }.sumOf { it.watched } / 3_600_000.0
        val hLast = log.filter { monthOf(it.at) == thisMonth - 1 }.sumOf { it.watched } / 3_600_000.0
        out += Section("Month by month", listOfNotNull(
            Stat("This month", "%.0f hours".format(java.util.Locale.UK, hThis), if (hLast > 0) "last month %.0f".format(java.util.Locale.UK, hLast) else ""),
            log.filter { monthOf(it.at) == thisMonth }.mapNotNull { kindOf(it.id) }.filter { it != "Other" }.groupingBy { it }.eachCount().maxByOrNull { it.value }
                ?.let { Stat("Mostly this month", it.key) },
        ))

        // ---- The app: is it working? (Time to play, the Basket, the picks.)
        if (events.isNotEmpty()) {
            val opens = events.filter { it.kind == "open" }.map { it.at }.sorted()
            val plays = events.filter { it.kind == "play" }.map { it.at }.sorted()
            val toPlay = opens.mapNotNull { o -> plays.firstOrNull { it >= o }?.takeIf { it - o < 3 * 3_600_000L }?.let { it - o } }
            val added = events.filter { it.kind == "basket+" }.groupBy { it.id }.mapValues { it.value.minOf { e -> e.at } }
            val firstPlay = log.groupBy { it.id }.mapValues { it.value.minOf { p -> p.begin } }
            val played = added.filter { (id, at) -> (firstPlay[id] ?: 0) > at }
            val waits = played.map { (id, at) -> (firstPlay[id]!! - at).toDouble() / DAY }
            val offered = events.filter { it.kind == "offer" }.groupBy { it.id }.mapValues { it.value.minOf { e -> e.at } }
            val hit = offered.filter { (id, at) -> (firstPlay[id] ?: 0) > at }
            val finishedIds = log.filter { it.done }.map { it.id }.toSet()
            val opened = events.filter { it.kind == "title" && now - it.at > 14 * DAY }.map { it.id }.distinct()
            val passed = opened.filter { it !in firstPlay && lib.none { l -> l.id == it && l.watched } }
            out += Section("Is the app working for you", listOfNotNull(
                toPlay.takeIf { it.size >= 2 }?.let { t -> Stat("Time to play", mins(t.sorted()[t.size / 2]).let { if (it == "0 min") "under a minute" else it }, "from opening the app to pressing play (typical)") },
                if (added.size >= 2) Stat("Basket to play", "${pct(played.size, added.size)}%", if (waits.isNotEmpty()) "played after about ${waits.sorted()[waits.size / 2].toInt()} days in the Basket" else "") else null,
                if (offered.size >= 3) Stat("Picks played", "${hit.size} of ${offered.size}", "${hit.count { it.key in finishedIds }} finished") else null,
                passed.takeIf { it.size >= 2 }?.let { Stat("Looked at, not played", "${it.size} titles", "opened over two weeks ago and left") },
            ).takeIf { it.isNotEmpty() } ?: listOf(Stat("Time to play", "Not enough yet", "fills in as you use the app")))
        }
        return out
    }

    /**
     * Scores your watching gives titles you haven't scored: a season finished 8.5 (9 if binged), a film
     * finished 7.5 (8.5 watched again), a show dropped after the first episode 5, early on 5.5, mid-season
     * 6.5, a film left before halfway 5. From the viewing log, and Signals for what came before it.
     */
    fun quietScores(log: List<ViewLog.Play>, signals: List<Signals.Title>, seasonSize: (String, Int) -> Int?, now: Long = System.currentTimeMillis()): Map<String, Double> {
        val DAY = 86_400_000L
        val out = HashMap<String, Double>()
        val eps = log.filter { it.type == "series" && it.season != null }
        eps.groupBy { it.id }.forEach { (id, ps) ->
            val done = ps.filter { it.done }
            val bySeason = done.groupBy { it.season!! }
            val finishedSeason = bySeason.any { (s, l) -> seasonSize(id, s)?.let { it > 0 && l.map { p -> p.episode }.distinct().size >= it } == true }
            val binged = done.groupBy { it.at / DAY }.values.any { l -> l.map { it.videoId }.distinct().size >= 3 }
            val last = ps.maxByOrNull { it.at }!!
            out[id] = when {
                finishedSeason -> if (binged) 9.0 else 8.5
                now - last.at < 21 * DAY -> return@forEach
                (last.episode ?: 99) <= 1 && last.season == 1 -> 5.0
                (last.episode ?: 99) <= 3 && last.season == 1 -> 5.5
                else -> 6.5
            }
        }
        log.filter { it.type == "movie" }.groupBy { it.id }.forEach { (id, ps) ->
            val sig = signals.firstOrNull { it.id == id }
            out[id] = when {
                ps.any { it.done } -> if ((sig?.rewatch ?: 0) > 0) 8.5 else 7.5
                ps.all { it.dur > 0 && it.pos * 2 < it.dur } && now - ps.maxOf { it.at } > 7 * DAY -> 5.0
                else -> return@forEach
            }
        }
        // Before the log: what Signals noted.
        signals.filter { it.id !in out }.forEach { t ->
            out[t.id] = when {
                t.type == "movie" && t.finished > 0 -> if (t.rewatch > 0) 8.5 else 7.5
                t.type == "series" && t.finished >= 6 && t.binge >= 3 -> 8.5
                t.type == "series" && t.finished >= 3 -> 7.5
                t.plays > 0 && t.finished == 0 && t.excused == 0 && now - t.lastPlay > 21 * DAY -> 5.5
                else -> return@forEach
            }
        }
        return out
    }

    /** Each kind's (picked, asked) in "which did you enjoy more" (ties left out). */
    fun kindPrefs(events: List<Events.Event>, kindOf: (String) -> String?): Map<String, Pair<Int, Int>> {
        val m = HashMap<String, Pair<Int, Int>>()
        events.filter { it.kind == "prefer" && '>' in it.id }.forEach { e ->
            val (w, l) = e.id.split('>').let { it[0] to it.getOrElse(1) { "" } }
            val kw = kindOf(w); val kl = kindOf(l)
            if (kw == null || kl == null || kw == kl) return@forEach
            m[kw] = (m[kw]?.first ?: 0) + 1 to (m[kw]?.second ?: 0) + 1
            m[kl] = (m[kl]?.first ?: 0) to (m[kl]?.second ?: 0) + 1
        }
        return m
    }

    /** How often you finish each kind: (finished, started), seasons and films together. */
    fun finishRates(log: List<ViewLog.Play>, seasonSize: (String, Int) -> Int?, kindOf: (String) -> String?): Map<String, Pair<Int, Int>> {
        val m = HashMap<String, Pair<Int, Int>>()
        fun count(id: String, done: Boolean) { kindOf(id)?.takeIf { it != "Other" }?.let { k -> val (f, s) = m[k] ?: (0 to 0); m[k] = (f + if (done) 1 else 0) to (s + 1) } }
        log.filter { it.type == "series" && it.done && it.season != null }.groupBy { it.id to it.season!! }.forEach { (k, ps) ->
            val size = seasonSize(k.first, k.second) ?: return@forEach
            if (size > 0) count(k.first, ps.map { it.episode }.distinct().size >= size)
        }
        log.filter { it.type == "movie" && it.dur > 0 }.groupBy { it.id }.forEach { (id, ps) -> count(id, ps.any { it.done }) }
        return m
    }

    /** Your usual sitting (ms) on weekdays or at weekends, from at least three sittings; null before that. */
    fun usualSitting(log: List<ViewLog.Play>, weekend: Boolean): Long? {
        val cal = Calendar.getInstance()
        fun isWeekend(t: Long): Boolean { cal.timeInMillis = t; val d = cal.get(Calendar.DAY_OF_WEEK); return d == Calendar.SATURDAY || d == Calendar.SUNDAY }
        val sittings = ArrayList<MutableList<ViewLog.Play>>()
        log.sortedBy { it.begin }.forEach { p -> val last = sittings.lastOrNull(); if (last != null && p.begin - last.last().at < 20 * 60_000L) last += p else sittings += mutableListOf(p) }
        val l = sittings.filter { isWeekend(it[0].begin) == weekend }.map { s -> s.sumOf { it.watched } }
        return if (l.size >= 3) l.average().toLong() else null
    }

    /** The kind you watch most at this time of day (from three or more plays then), or null. */
    fun kindAt(log: List<ViewLog.Play>, kindOf: (String) -> String?, hour: Int): String? {
        val cal = Calendar.getInstance()
        fun part(h: Int) = when (h) { in 5..11 -> 0; in 12..16 -> 1; in 17..21 -> 2; else -> 3 }
        val now = part(hour)
        val ps = log.filter { cal.timeInMillis = it.at; part(cal.get(Calendar.HOUR_OF_DAY)) == now }
        if (ps.size < 3) return null
        return ps.mapNotNull { kindOf(it.id) }.filter { it != "Other" }.groupingBy { it }.eachCount().maxByOrNull { it.value }?.key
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
