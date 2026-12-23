package app.stremiolite

/**
 * Check Out on Android ([CheckOut]): the basket's titles once their streams are checked, each with
 * what it can be (Next watch, Wait for a stream, Wait for a better version, or out). The checks run
 * quietly from Home, a few at a time, never while something plays.
 */
object CheckOutList {
    private var running = false

    private fun checked(c: android.content.Context) = BasketList.all(c).filter { NextStatus.of(it.id) != null }

    fun summary(app: MainActivity): String {
        val all = BasketList.all(app)
        if (all.isEmpty()) return "empty  ►"
        val list = checked(app)
        val ok = list.count { CheckOut.playable(it.id) }
        val checking = all.size - list.size
        return listOfNotNull(ok.takeIf { it > 0 }?.let { "$it play now" }, (list.size - ok).takeIf { it > 0 }?.let { "$it to wait for" },
            checking.takeIf { it > 0 }?.let { "$it checking" }).joinToString(" · ") + "  ►"
    }

    /** Checks the basket's titles (they move here) and Next watch's films, in the background. */
    fun start(app: MainActivity) {
        if (running || Account.authKey(app) == null) return
        val todo = NextStatus.missing(BasketList.all(app) + NextList.all(app).filter { !it.isEpisode }).distinctBy { it.id }
        if (todo.isEmpty()) { moveNotReady(app); return }
        running = true
        val addons = Home.allAddons()
        val key = Settings.tmdbKey(app)
        val region = Settings.watchRegion(app)
        fun step(i: Int) {
            if (i >= todo.size) { running = false; moveNotReady(app); Home.redraw(); return }
            if (app.playerOpen) { Net.later(10_000) { step(i) }; return }
            Net.async({ NextStatus.check(addons, todo[i], System.currentTimeMillis(), key, region) }) { _ -> step(i + 1) }
        }
        step(0)
    }

    /** Next watch only holds what plays: the rest waits for a stream (and comes back via Ready). */
    private fun moveNotReady(app: MainActivity) {
        val out = CheckOut.notReady(NextList.all(app)).filter { !Waiting.has(app, it.id) && !Waiting.watchingForBetter(app, it.id) }
        out.forEach { e ->
            Waiting.add(app, WaitingList.Entry(e.id, e.type, e.name, e.year, 0))
            NextList.remove(app, e.id)
        }
    }

    fun screen(app: MainActivity): Screen {
        lateinit var s: Screen
        fun build(): List<Row> {
            // Everything in the basket: still being checked, or checked with what it can be.
            val list = BasketList.all(app)
            if (list.isEmpty()) return listOf(Row("Empty: add titles with Add to basket on their page."))
            return list.map { e ->
                val label = Marks.title(Marks.BASKET, e.name) + if (e.year.isNotEmpty()) " (${e.year})" else ""
                if (NextStatus.of(e.id) == null) Row(label, "checking streams…  ►",
                    opens = { Details.screenFor(app, e.id, e.type, e.name, e.year) ?: Screen(e.name, listOf(Row("Your add-ons are still loading. Try again in a moment."))) }).about(e.id, e.type, e.name)
                else Row(label, CheckOut.line(e.id) + CheckOut.subs(e.id, Settings.subtitleLanguage(app)).let { if (it.isEmpty()) "" else " · $it" } + "  ►", opens = { choose(app, e) }).about(e.id, e.type, e.name)
            } + listOf(Row("────────────────────"), Row("Empty the basket", "►", opens = {
                confirmScreen(app, "Take all out?", "Takes all ${list.size} out of the basket, on every device.", "Yes, all ${list.size}") {
                    list.forEach { BasketList.done(app, it.id) }; app.toast("Taken out"); app.back()
                }
            }))
        }
        s = Screen("Check out", build())
        s.onShow = { s.rows = build(); app.refresh(s) }
        return s
    }

    /** One title: its page, then what it can be. */
    private fun choose(app: MainActivity, e: NextWatch.Entry): Screen {
        val rows = mutableListOf(
            Row(CheckOut.line(e.id)),
            *listOfNotNull(CheckOut.subs(e.id, Settings.subtitleLanguage(app)).takeIf { it.isNotEmpty() }?.let { Row(it) }).toTypedArray(),
            Row("Open its page", "►", opens = { Details.screenFor(app, e.id, e.type, e.name, e.year) ?: Screen(e.name, listOf(Row("Your add-ons are still loading. Try again in a moment."))) }),
            Row("────────────────────"),
        )
        CheckOut.choices(e.type, e.id).forEach { c ->
            rows += Row(c.label, action = { decide(app, e, c) { app.back() } })
        }
        return Screen(e.name, rows)
    }

    /** Puts [e] where you chose, then runs [done]. */
    fun decide(app: MainActivity, e: NextWatch.Entry, c: CheckOut.Choice, done: () -> Unit) {
        when (c) {
            CheckOut.Choice.NEXT -> { if (!NextList.has(app, e.id)) NextList.add(app, e); BasketList.done(app, e.id); app.toast("${e.name}: in Next watch"); done() }
            CheckOut.Choice.WAIT_STREAM -> { Waiting.add(app, WaitingList.Entry(e.id, e.type, e.name, e.year, 0)); BasketList.done(app, e.id); app.toast("${e.name}: waiting for a stream"); done() }
            CheckOut.Choice.WAIT_BETTER -> {
                app.toast("Checking what's there now…")
                Waiting.addBetter(app, e.id, e.type, e.name, e.year) { have ->
                    BasketList.done(app, e.id); app.toast("I'll tell you when something better than $have appears"); done()
                }
            }
            CheckOut.Choice.REMOVE -> { BasketList.done(app, e.id); app.toast("Taken out: ${e.name}"); done() }
        }
    }
}
