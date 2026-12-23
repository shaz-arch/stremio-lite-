package app.stremiolite

/**
 * Streams for a title: asked of every stream add-on that handles it at once (about 10 seconds each).
 *
 * Two ways in:
 *  - [screen]: the full list, best quality first; OK plays the highlighted one.
 *  - [playBest]: waits for the answers, scores every stream ([Best]) and plays the winner,
 *    showing what it picked so you can go back and choose another.
 *
 * The asking itself (AIOStreams first, fail-safes when needed) is shared with the Linux app: [StreamFetch].
 */
object Streams {
    // ---- fetching early --------------------------------------------------------------------

    private const val FRESH_MS = 5 * 60_000L
    private val early = LinkedHashMap<String, StreamFetch>()

    /** Starts asking for a title's streams (and subtitles) before you press play. */
    fun prefetch(app: MainActivity, type: String, id: String) {
        val key = "$type/$id"
        val have = early[key]
        if (have != null && System.currentTimeMillis() - have.started < FRESH_MS) return
        early.remove(key)
        early[key] = StreamFetch(type, id, Home.allAddons())
        while (early.size > 3) early.remove(early.keys.first())
        Subtitles.prefetch(app, type, id)
        if (type == "series" && ':' in id && Settings.skipIntros(app)) Net.async({ Skips.find(id) }) { }
    }

    /**
     * A recent early fetch for this title if it can be trusted, or a fresh one: reused only if it's
     * under 90 seconds old and still running, or finished with every source answering and results.
     */
    private fun fetchFor(type: String, id: String): StreamFetch {
        val key = "$type/$id"
        early[key]?.let { f ->
            val young = System.currentTimeMillis() - f.started < REUSE_MS
            val healthy = !f.done || (f.notes.isEmpty() && f.found.isNotEmpty())
            if (young && healthy) return f
        }
        return StreamFetch(type, id, Home.allAddons()).also { early[key] = it }
    }

    private const val REUSE_MS = 90_000L

    /** Subtitles for the title, picked automatically in the chosen language unless the user picks. */
    private class SubPick(app: MainActivity, type: String, id: String, onChange: () -> Unit) {
        val lang = Settings.subtitleLanguage(app)
        var subs: List<Sub> = emptyList()
        var done = lang.codes.isEmpty()
        var chosen: Sub? = null
        var userPicked = false

        init {
            if (!done) {
                val f = Subtitles.get(app, type, id)
                val apply = {
                    subs = f.found.toList()
                    done = f.done
                    if (!userPicked) chosen = subs.firstOrNull { Subtitles.matches(it, lang) }
                }
                apply()
                f.listen { apply(); onChange() }
            }
        }

        // For the internal player only: keep the selected candidate first, plus two same-language alternatives.
        fun internalCandidates(): List<Sub> {
            val first = chosen ?: return emptyList()
            val language = Languages.all.firstOrNull { Languages.matches(first, it) }
            return (listOf(first) + subs.filter { sub ->
                if (language != null) Languages.matches(sub, language) else sub.lang.equals(first.lang, true)
            }).distinctBy { it.url }.take(3)
        }

        fun internalOff() = lang.codes.isEmpty() || (userPicked && chosen == null)

        fun line(): String {
            val c = chosen
            return when {
                lang.codes.isEmpty() -> "off (change in Settings)"
                !done && subs.isEmpty() -> "looking…"
                c != null -> Subtitles.languageName(c.lang) + " · " + c.addon + "  (${subs.size} found)  ►"
                // Files only: the video itself often carries its own (WEB-DL, "ESub"): the player's subtitle menu.
                subs.isEmpty() -> "no files found · the video may have its own"
                else -> "off  (${subs.size} found, none in ${lang.name} · the video may have its own)  ►"
            }
        }

        /** The same choices as [picker], for the light screens' panel. */
        fun choices(after: () -> Unit): List<Board.Choice> = listOf(Board.Choice({ "Off" }, { chosen == null }) { chosen = null; userPicked = true; after() }) +
            subs.sortedBy { if (Subtitles.matches(it, lang)) 0 else 1 }.map { sub ->
                Board.Choice({ Subtitles.languageName(sub.lang) + " · " + sub.addon }, { sub === chosen }) { chosen = sub; userPicked = true; after() }
            }

        fun picker(app: MainActivity, after: () -> Unit): Screen {
            val pick = mutableListOf(Row("Off", action = { chosen = null; userPicked = true; app.back(); after() }))
            subs.sortedBy { if (Subtitles.matches(it, lang)) 0 else 1 }.forEach { sub ->
                pick += Row(Subtitles.languageName(sub.lang), sub.addon + if (sub === chosen) "  ✓" else "", action = {
                    chosen = sub; userPicked = true; app.back(); after()
                })
            }
            return Screen("Subtitles", pick)
        }
    }

    // ---- the full list ------------------------------------------------------------------------

    fun screen(app: MainActivity, type: String, id: String, title: String, watch: History.Watch? = null, startAt: Long = 0): Screen {
        val summary = Row("")
        lateinit var screen: Screen
        lateinit var fetch: StreamFetch
        lateinit var subs: SubPick
        lateinit var rebuild: () -> Unit
        val subRow = Row("Subtitles", opens = { subs.picker(app) { rebuild() } })
        subRow.choices = { subs.choices { rebuild() } }
        var started = false
        var checking = false
        val broken = mutableSetOf<Stream>()
        var doneAt = 0L

        rebuild = {
            if (fetch.done && doneAt == 0L) doneAt = System.currentTimeMillis()
            summary.label = when {
                fetch.addons.isEmpty() -> "None of your add-ons offers streams for this title."
                !fetch.done -> "Asking ${fetch.addons.size} add-ons… ${fetch.answered} answered, ${fetch.found.size} streams so far"
                fetch.found.isEmpty() -> "No playable streams found."
                else -> "${fetch.found.size} streams from ${fetch.addons.size} add-on" + (if (fetch.addons.size == 1) "" else "s") + ", in ${(doneAt - fetch.started) / 1000} s"
            }
            subRow.detail = subs.line()
            // In Play best's order: its score for this device first (★ = what it would pick), then the rest.
            val mins = watch?.runtime?.let { Best.minutes(it) } ?: if (type == "movie") 110.0 else 45.0
            val scores = fetch.found.associateWith { Best.score(it, mins) }
            val sorted = fetch.found.sortedWith(
                compareBy<Stream>({ if (scores[it] != null) 0 else 1 }, { -(scores[it] ?: 0.0) }, { if (it.cached == false) 1 else 0 }, { -it.rank }, { it.order })
            )
            val star = sorted.firstOrNull { scores[it] != null && it !in broken }
            screen.busy = !fetch.done
            val rows = mutableListOf(summary, subRow)
            fetch.failsafeLine()?.let { rows += Row(it) }
            fetch.links.forEach { (label, url) -> rows += LinkOut.row(app, "↗ $label", label, url) }
            fetch.hiddenLine()?.let { rows += Row(it) }
            fetch.notes.forEach { rows += Row(it) }
            rows += Row("────────────────────")
            // Once all answers are in, quietly check what the top few links really serve.
            if (fetch.done && !checking) {
                checking = true
                fetch.found.map { it to Best.score(it, 45.0) }.filter { it.second != null }.sortedByDescending { it.second }.take(5).forEach { (st, _) ->
                    Net.async({ StreamCheck.broken(st.url) }) { r -> if (r.getOrDefault(false)) { broken += st; if (app.isTop(screen)) rebuild() } }
                }
            }
            sorted.forEach { s ->
                val detail = (if (s in broken) "✗ no video · " else "") + (if (s.cached == false) "not cached · " else "") + (if (s.langs.isNotEmpty()) s.langs + " · " else "") + s.addon
                rows += Row((if (s === star) "★ " else "") + s.summary, detail, action = {
                    app.toast("Checking the stream…")
                    Net.async({ StreamCheck.broken(s.url) }) { r ->
                        if (r.getOrDefault(false)) app.toast("That release has no playable video. Pick another.")
                        else Player.play(app, s.url, title, listOfNotNull(subs.chosen), watch = watch, internalSubs = subs.internalCandidates(), subtitlesOff = subs.internalOff(), startAt = freshStart(app, watch, startAt))
                    }
                }).also { it.stream = s; it.kind = if (s in broken) "out" else if (s === star) "flag:PLAY BEST'S PICK" else "" }
            }
            val firstStream = rows.size - sorted.size
            val wasOnHeader = StreamBoard.untouched(screen) ?: (app.cursor() < firstStream)
            screen.rows = rows
            // Keep the cursor on the first stream while results are still arriving.
            if (wasOnHeader && sorted.isNotEmpty()) screen.moveTo = firstStream
            app.refresh(screen)
        }

        screen = Screen(title, listOf(summary))
        StreamBoard.list(app, screen, "Streams", title)
        screen.onShow = {
            if (!started) {
                started = true
                subs = SubPick(app, type, id) { rebuild() }
                fetch = fetchFor(type, id).listen { rebuild() }
                rebuild()
            }
        }
        return screen
    }

    // ---- play the best one ----------------------------------------------------------------------

    /**
     * Waits for the add-ons (and subtitles), picks the best stream for an old 1080p stick and plays it.
     * [runtime] is the title's running time text ("1h 52m", "45min"), used to work out bitrates.
     */
    /**
     * [checkOnly]: find the best stream and say what it is, without playing it (so nothing is filed as
     * watched); Play now and Add to Next watch are offered instead.
     */
    fun playBest(app: MainActivity, type: String, id: String, title: String, runtime: String, watch: History.Watch? = null, startAt: Long = 0, checkOnly: Boolean = false): Screen {
        if (type == "series" && ':' in id && Settings.skipIntros(app) && Skips.known(id) == null) Net.async({ Skips.find(id) }) { }
        val status = Row("")
        val pickRow = Row("")
        lateinit var screen: Screen
        lateinit var fetch: StreamFetch
        lateinit var subs: SubPick
        var started = false
        var active = false
        var played = false
        var picked: Stream? = null
        val tried = mutableSetOf<Stream>()
        var askedAt = 0L
        // Nothing here plays (none found, none suits the device, or every try failed).
        var nothingPlays = false
        lateinit var start: Runnable
        val minutes = Best.minutes(runtime) ?: if (type == "movie") 110.0 else 45.0
        // Episodes: prefer the same release as the last episode played (steady quality, subtitles in sync).
        val showId = watch?.id?.takeIf { type == "series" }
        val prefer = showId?.let { StreamMemory.lastFor(it) }

        fun rows(): List<Row> {
            val list = mutableListOf(status)
            pickRow.stream = picked
            screen.busy = picked == null && !nothingPlays
            // A film with nothing that plays: one press puts it in Waiting, checked until a stream turns up.
            if (nothingPlays && type == "movie" && !Waiting.has(app, id)) list += Row("Tell me when a stream is available", "►", action = {
                Waiting.add(app, WaitingList.Entry(id, type, title, "", 0))
                app.toast("Added to Waiting: you'll be told when a stream is available")
                screen.rows = rows(); app.refresh(screen)
            })
            if (picked != null) list += pickRow
            // Only checking: the choice of what to do with it.
            if (checkOnly && picked != null && !played) {
                list += Row("Play now", "►", action = { start.run() })
                val nextId = watch?.id ?: id
                if (!NextList.has(app, nextId)) list += Row("Add to Next watch", action = {
                    NextList.add(app, NextWatch.Entry(nextId, if (watch != null) watch.type else type, watch?.name ?: title, ""))
                    app.toast("Added to Next watch"); screen.rows = rows(); app.refresh(screen)
                })
            }
            if (fetch.done) list += Row("Why this stream?", "►", opens = { why(app, fetch, minutes, picked, tried, prefer) })
            list += Row("────────────────────")
            // Back from the player part-way: carry on from there. "Play" once it's finished.
            val resume = if (played && watch != null) History.resumeAt(app, watch.videoId).takeIf { it > 0 } else null
            if (picked != null && resume != null) list += Row("Resume from ${History.clock(resume)}", "►", action = {
                picked?.let { Player.play(app, it.url, title, listOfNotNull(subs.chosen), watch = watch, internalSubs = subs.internalCandidates(), subtitlesOff = subs.internalOff(), startAt = resume) }
            })
            // Only checked so far: "Play now" is already there.
            if (picked != null && !(checkOnly && !played)) list += Row(if (resume != null) "Play from the start" else "Play", action = {
                picked?.let { Player.play(app, it.url, title, listOfNotNull(subs.chosen), watch = watch, internalSubs = subs.internalCandidates(), subtitlesOff = subs.internalOff(), startAt = if (resume != null) 0 else freshStart(app, watch, startAt)) }
            })
            // The next episode straight from here, without going back to the episode list.
            if (watch != null && !checkOnly) Binge.nextWatch(watch)?.let { nw ->
                list += Row("Play next episode: ${watch.nextLabel ?: nw.label}", "►", opens = {
                    Streams.playBest(app, nw.type, nw.videoId, "${nw.name} ${nw.label.substringBefore(' ')}", nw.runtime, nw, 0)
                })
            }
            list += Row("Choose a different stream", opens = { screen(app, type, id, title, watch, startAt) })
            return list
        }

        /** The light screen has nothing lit while it's about to play: now there's something to choose. */
        fun readyToChoose() { if (screen.board != null) screen.moveTo = screen.rows.lastIndex }

        lateinit var retry: () -> Boolean
        start = Runnable {
            val s = picked
            if (s != null && active && !played) {
                played = true
                tried += s
                // Check what the link really serves first: a broken release gives a tiny error clip.
                Net.async({ StreamCheck.broken(s.url) }) { r ->
                    if (!active || picked !== s) return@async
                    if (r.getOrDefault(false)) {
                        val next = if (tried.size >= 6) null else Best.pick(fetch.found.filter { it !in tried }, minutes, prefer)
                        if (next == null) {
                            status.label = "That release has no playable video, and there's no other good one. Choose below."
                            nothingPlays = true
                            if (type == "movie" && NextList.has(app, id)) {
                                Waiting.unplayable(app, id, title)
                                status.label += " It's back in Waiting until one plays."
                            }
                            screen.rows = rows(); readyToChoose(); app.refresh(screen)
                        } else {
                            picked = next
                            played = false
                            status.label = "Skipped a broken release (no playable video). Trying the next one…"
                            pickRow.label = next.summary
                            pickRow.detail = next.addon
                            screen.rows = rows(); screen.moveTo = 0; app.refresh(screen)
                            Net.later(300, start)
                        }
                        return@async
                    }
                    showId?.let { StreamMemory.remember(it, s) }
                    app.onPlayerFailed = { retry() }
                    val from = app.failedAt.takeIf { it > 0 && tried.size > 1 } ?: freshStart(app, watch, startAt)
                    app.failedAt = 0
                    Player.play(app, s.url, title, listOfNotNull(subs.chosen), watch = watch, internalSubs = subs.internalCandidates(), subtitlesOff = subs.internalOff(), startAt = from)
                }
            }
        }

        // The stream died straight away: count down to the next-best one (up to 3 more tries).
        retry = {
            val next = if (tried.size >= 4) null else Best.pick(fetch.found.filter { it !in tried }, minutes, prefer)
            if (next == null) {
                status.label = "That stream didn't start, and there's no other good one. Choose below."
                nothingPlays = true
                screen.rows = rows()
                readyToChoose()
                app.refresh(screen)
                false
            } else {
                picked = next
                played = false
                status.label = "That stream didn't start. Trying the next one in 3 seconds… (Back to stop)"
                pickRow.label = next.summary
                pickRow.detail = next.addon
                screen.rows = rows()
                screen.moveTo = 0
                app.refresh(screen)
                Net.later(3_000, start)
                true
            }
        }

        fun update() {
            if (picked != null) return
            // Subtitles: go as soon as one in your language has arrived (the same one that would be
            // chosen anyway); if none has yet, wait for every subtitle add-on to answer, as before.
            val waitingSubs = !subs.done && subs.chosen == null
            if (!fetch.done || waitingSubs) {
                status.label = "Finding the best stream… ${fetch.answered} of ${fetch.addons.size} add-ons, ${fetch.found.size} streams" +
                    if (fetch.done && waitingSubs) " · getting subtitles" else ""
                screen.rows = rows()
                app.refresh(screen)
                return
            }
            val best = Best.pick(fetch.found, minutes, prefer)
            if (best == null) {
                status.label = if (fetch.found.isEmpty()) "No playable streams found." else "No stream suits this device. Choose one below."
                nothingPlays = true
                val r = rows()
                screen.rows = r
                // Ready on "Tell me when a stream is available" when it's there, else on choosing one.
                screen.moveTo = r.indexOfFirst { it.label.startsWith("Tell me when") }.takeIf { it >= 0 } ?: r.lastIndex
                app.refresh(screen)
                return
            }
            picked = best
            val sub = subs.chosen?.let { " · subtitles " + Subtitles.languageName(it.lang) } ?: ""
            val from = if (startAt > 0) " from ${History.clock(startAt)}" else ""
            val took = (System.currentTimeMillis() - (if (askedAt > 0) askedAt else fetch.started)) / 100 / 10.0
            pickRow.label = best.summary
            pickRow.detail = best.addon
            if (checkOnly) {
                status.label = "Available: found in $took s (${fetch.found.size} streams). Not playing.$sub"
                screen.rows = rows()
                screen.moveTo = 2
                app.refresh(screen)
                return
            }
            status.label = "Found in $took s (${fetch.found.size} streams). Playing$from…$sub"
            screen.rows = rows()
            screen.moveTo = 0
            app.refresh(screen)
            // A short pause so you can read the pick, and press Back if it's wrong.
            Net.later(1_000, start)
        }

        screen = Screen("Play: $title", listOf(status))
        StreamBoard.stage(app, screen, title, watch?.id ?: id)
        screen.onShow = {
            active = true
            if (!started) {
                started = true
                askedAt = System.currentTimeMillis()
                subs = SubPick(app, type, id) { update() }
                fetch = fetchFor(type, id).listen { update() }
                // An early fetch started before Play best was pressed: count from when it began.
                askedAt = minOf(askedAt, fetch.started)
                update()
            } else if (played) {
                val p = watch?.let { History.progress(app, it.videoId) }
                status.label = when {
                    p == null -> "Played. Press OK below to play again or choose another."
                    p.done -> "Watched ✓"
                    else -> "Stopped at ${History.clock(p.position)}" + (if (p.duration > 0) " of ${History.clock(p.duration)}" else "")
                }
                screen.rows = rows()
                // Ready on Resume (or Play) when it's drawn as buttons; Classic's text starts at the top.
                screen.moveTo = if (screen.board != null) screen.rows.indexOfFirst { it.action != null && (it.label.startsWith("Resume") || it.label.startsWith("Play")) }.coerceAtLeast(0) else 0
                app.refresh(screen)
            }
        }
        screen.onHide = {
            active = false
            Net.cancel(start)
            // Left before it started (Back during the pause): don't play it later.
            if (picked != null && !played) played = true
        }
        return screen
    }

    /** When resuming, pick up from the latest saved position (it moves on each time you watch a bit more). */
    private fun freshStart(app: MainActivity, watch: History.Watch?, startAt: Long): Long =
        if (startAt > 0 && watch != null) History.resumeAt(app, watch.videoId).takeIf { it > 0 } ?: startAt else startAt

    /** Every stream Play best considered, best score first, and why any were left out. */
    private fun why(app: MainActivity, fetch: StreamFetch, minutes: Double, picked: Stream?, tried: Set<Stream>, prefer: Pref? = null): Screen {
        // Scored as Play best did, with the nudge towards last episode's release.
        val scored = fetch.found.map { s -> s to Best.score(s, minutes)?.let { it + Best.match(s, prefer) } }
        val rows = mutableListOf<Row>()
        rows += Row("${fetch.found.size} streams from ${fetch.addons.size} add-ons, in ${(System.currentTimeMillis() - fetch.started) / 1000} s")
        fetch.failsafeLine()?.let { rows += Row(it) }
        prefer?.let { p ->
            val last = listOf(p.group.ifEmpty { "group not shown" }, p.quality, p.source).filter { it.isNotBlank() }.joinToString(" · ")
            rows += Row("Binge: last episode was $last")
        }
        fetch.notes.forEach { rows += Row("Problem: $it") }
        fetch.hiddenLine()?.let { rows += Row(it) }
        rows += Row("──── Score · stream ────")
        scored.filter { it.second != null }.sortedByDescending { it.second }.forEach { (s, sc) ->
            val mark = when {
                s === picked -> "  ◄ picked"
                s in tried -> "  ✗ failed"
                else -> ""
            }
            val same = if (prefer != null && prefer.group.isNotEmpty() && s.group == prefer.group) "  = last release" else if (Best.overLimit(s)) "  over your limit" else ""
            rows += Row("${sc!!.toInt().toString().padStart(4)}  ${s.summary}", s.addon + (if (s.group.isNotEmpty()) " · ${s.group}" else "") + same + mark)
                .also { r -> r.stream = s; if (s === picked) r.kind = "flag:PICKED"; else if (s in tried) r.kind = "out"; if (PosterHome.on(app)) r.detail = "score ${sc.toInt()} · " + r.detail.replace("  ◄ picked", "") }
        }
        val out = scored.filter { it.second == null }
        if (out.isNotEmpty()) {
            rows += Row("──── Left out ────")
            out.forEach { (s, _) -> rows += Row("      ${s.summary}", Best.whyOut(s)).also { it.stream = s; it.kind = "out" } }
        }
        return Screen("Why this stream?", rows).also { StreamBoard.list(app, it, "Why this stream?", "Highest score first") }
    }
}
