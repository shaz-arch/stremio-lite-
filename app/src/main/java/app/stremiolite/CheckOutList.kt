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
        val list = checked(app)
        if (list.isEmpty()) return "nothing to decide"
        val ok = list.count { CheckOut.playable(it.id) }
        return "$ok play now · ${list.size - ok} to wait for  ►"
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
            val list = checked(app)
            if (list.isEmpty()) return listOf(Row("Nothing to decide."))
            return list.map { e ->
                Row(Marks.title(Marks.BASKET, e.name) + if (e.year.isNotEmpty()) " (${e.year})" else "", CheckOut.line(e.id) + "  ►", opens = { choose(app, e) })
            } + listOf(Row("────────────────────"), Row("Take all out", "►", opens = {
                confirmScreen(app, "Take all out?", "Takes all ${list.size} out of the basket, on every device.", "Yes, all ${list.size}") {
                    list.forEach { BasketList.done(app, it.id) }; app.toast("Taken out"); app.back()
                }
            }))
        }
        s = Screen("Check Out", build())
        s.onShow = { s.rows = build(); app.refresh(s) }
        return s
    }

    /** One title: its page, then what it can be. */
    private fun choose(app: MainActivity, e: NextWatch.Entry): Screen {
        val rows = mutableListOf(
            Row(CheckOut.line(e.id)),
            Row("Open its page", "►", opens = { Details.screenFor(app, e.id, e.type, e.name, e.year) ?: Screen(e.name, listOf(Row("Your add-ons are still loading. Try again in a moment."))) }),
            Row("────────────────────"),
        )
        CheckOut.choices(e.type, e.id).forEach { c ->
            rows += Row(c.label, action = {
                when (c) {
                    CheckOut.Choice.NEXT -> { if (!NextList.has(app, e.id)) NextList.add(app, e); BasketList.done(app, e.id); app.toast("${e.name}: in Next watch"); app.back() }
                    CheckOut.Choice.WAIT_STREAM -> { Waiting.add(app, WaitingList.Entry(e.id, e.type, e.name, e.year, 0)); BasketList.done(app, e.id); app.toast("${e.name}: waiting for a stream"); app.back() }
                    CheckOut.Choice.WAIT_BETTER -> {
                        app.toast("Checking what's there now…")
                        Waiting.addBetter(app, e.id, e.type, e.name, e.year) { have ->
                            BasketList.done(app, e.id); app.toast("I'll tell you when something better than $have appears"); app.back()
                        }
                    }
                    CheckOut.Choice.REMOVE -> { BasketList.done(app, e.id); app.toast("Taken out: ${e.name}"); app.back() }
                }
            })
        }
        return Screen(e.name, rows)
    }
}
