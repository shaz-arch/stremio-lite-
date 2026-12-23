package app.stremiolite

import android.app.AlertDialog
import android.widget.EditText

/**
 * Your own lists, and ones shared with other people: making, filling, arranging and deleting them, as Modern does.
 * The records and rules are the core's ([MyLists], [SharedLists]); these are ordinary screens, drawn as posters or as text.
 */
object ListsUi {
    private fun raw(app: MainActivity, id: String) = History.rawRemote(app, id)
    private fun put(app: MainActivity, o: org.json.JSONObject) = History.putRemote(app, o)
    private fun many(n: Int, what: String) = "$n $what" + if (n == 1) "" else "s"
    private fun signedIn(app: MainActivity) = (Account.authKey(app) != null).also { if (!it) app.toast("Sign in first") }

    fun all(app: MainActivity) = MyLists.parse(raw(app, MyLists.ID))
    private fun titles(app: MainActivity, l: MyLists.UserList) = MyLists.titles(raw(app, l.titlesId))
    fun has(app: MainActivity, l: MyLists.UserList, id: String) = titles(app, l).any { it.id == id }
    fun toggle(app: MainActivity, l: MyLists.UserList, e: NextWatch.Entry) {
        if (!signedIn(app)) return
        put(app, if (has(app, l, e.id)) MyLists.withoutTitle(raw(app, l.titlesId), l, e.id) else MyLists.withTitle(raw(app, l.titlesId), l, e))
    }

    private fun ask(app: MainActivity, title: String, initial: String, hint: String, ok: String, done: (String) -> Unit) {
        val input = EditText(app).apply { setText(initial); this.hint = hint; setSingleLine(); setSelection(initial.length) }
        PhoneTyping.show(app, AlertDialog.Builder(app).setTitle(title).setNegativeButton("Cancel", null)
            .setPositiveButton(ok) { _, _ -> input.text.toString().trim().takeIf { it.isNotEmpty() }?.let(done) }, input, title)
    }

    /** A new list, with [first] on it when it's made from a title's page. */
    fun make(app: MainActivity, first: NextWatch.Entry? = null, done: () -> Unit = {}) {
        if (!signedIn(app)) return
        ask(app, "New list", "", "Name (e.g. Sunday films)", "Make it") { n ->
            val rec = MyLists.made(raw(app, MyLists.ID), n.take(40))
            put(app, rec)
            val l = MyLists.parse(rec.toString()).last()
            if (first != null) toggle(app, l, first)
            app.toast(if (first != null) "Added to ${l.name}" else "Made ${l.name}")
            done()
        }
    }

    // ---- where the lists are, in the Basket -----------------------------------------------------

    private fun keys(app: MainActivity) = all(app).map { "p:" + it.id } + mine(app).map { "s:" + it.list }
    /** Every list's key in your order; [hidden] ones too. */
    fun ordered(app: MainActivity, hidden: Boolean = false): List<String> {
        val o = raw(app, MyLists.ORDER_ID)
        val not = MyLists.hiddenOf(o)
        return MyLists.arranged(o, keys(app)).filter { hidden || it !in not }
    }

    private fun placeRows(app: MainActivity, key: String, redo: () -> Unit): List<Row> {
        val o = raw(app, MyLists.ORDER_ID)
        val off = key in MyLists.hiddenOf(o)
        val list = ordered(app, hidden = true)
        val i = list.indexOf(key)
        fun shift(by: Int) { put(app, MyLists.shifted(raw(app, MyLists.ORDER_ID), keys(app), key, by)); app.toast("Moved " + if (by < 0) "up" else "down"); redo() }
        return listOfNotNull(
            if (i > 0) Row("Move up in the Basket", action = { shift(-1) }) else null,
            if (i in 0 until list.size - 1) Row("Move down in the Basket", action = { shift(1) }) else null,
            Row("In the Basket", "◄ ${if (off) "Hidden" else "Shown"} ►", action = { put(app, MyLists.hidden(raw(app, MyLists.ORDER_ID), keys(app), key, !off)); redo() }),
        )
    }

    // ---- the screens ----------------------------------------------------------------------------

    private fun live(title: String, build: () -> List<Row>, show: ((redo: () -> Unit) -> Unit)? = null, app: MainActivity): Screen {
        lateinit var s: Screen
        val redo = { s.rows = build(); app.refresh(s) }
        s = Screen(title, emptyList())
        s.onShow = { redo(); show?.invoke(redo) }
        return s
    }

    fun summary(app: MainActivity): String = (all(app).size + mine(app).size).let { if (it == 0) "make one  ►" else "$it  ►" }

    /** Every list you have, and how to make or join one. */
    fun screen(app: MainActivity): Screen {
        lateinit var s: Screen
        fun build(): List<Row> {
            val o = raw(app, MyLists.ORDER_ID)
            val off = MyLists.hiddenOf(o)
            val own = all(app).associateBy { "p:" + it.id }
            val shared = mine(app).associateBy { "s:" + it.list }
            val order = ordered(app, hidden = true)
            fun not(k: String) = if (k in off) "hidden" else ""
            return listOf(Row("──── Your lists ────")) + order.mapNotNull { own[it] }.map { l ->
                Row(l.name, listOf(many(titles(app, l).size, "title"), l.hours, not("p:" + l.id)).filter { it.isNotEmpty() }.joinToString(" · ") + "  ►", opens = { list(app, l.id) })
            } + listOf(
                Row("New list", "►", action = { make(app) { s.onShow?.invoke() } }),
                Row("──── Shared lists ────"),
            ) + order.mapNotNull { shared[it] }.map { m ->
                val v = views[m.list]
                Row(v?.name ?: m.name, listOf(if (v == null) "" else "${v.toWatch.size} to watch · " + many(v.members.size, "person").replace("persons", "people"), not("s:" + m.list))
                    .filter { it.isNotEmpty() }.joinToString(" · ") + "  ►", opens = { shared(app, m.list) })
            } + listOf(
                Row("Make a shared list", "for a film night with other people  ►", action = { makeShared(app) }),
                Row("Join a list", "with its 6-letter code  ►", action = { join(app) }),
            )
        }
        s = live("Your lists", { build() }, { redo -> refresh(app, force = true) { redo() } }, app)
        return s
    }

    private fun title(app: MainActivity, id: String, type: String, name: String, year: String) =
        Details.screenFor(app, id, type, name, year) ?: Screen(name, listOf(Row("Your add-ons are still loading. Try again in a moment.")))

    /** One of your own lists. */
    fun list(app: MainActivity, id: String): Screen {
        lateinit var s: Screen
        fun build(): List<Row> {
            val l = all(app).firstOrNull { it.id == id } ?: return listOf(Row("This list has been deleted."))
            val t = titles(app, l)
            val redo = { s.onShow?.invoke(); Unit }
            return t.map { e ->
                Row(Marks.title(History.marks(app)[e.id], e.name), listOf(e.year, if (e.type == "movie") "Film" else "Show").filter { it.isNotBlank() }.joinToString("  "),
                    opens = { title(app, e.id, e.type, e.name, e.year) }).about(e.id, e.type, e.name)
            } + (if (t.isEmpty()) listOf(Row("Nothing on it yet. On a film or show's page, choose Lists.")) else emptyList()) + listOfNotNull(
                Row("────────────────────"),
                if (t.isNotEmpty()) Row("Take off or move titles", "►", opens = { edit(app, id) }) else null,
                Row("Rename", l.name + "  ►", action = { ask(app, "Rename ${l.name}", l.name, "Name", "Save") { n -> change(app, MyLists.UserList(l.id, n.take(40), l.from, l.to)); redo() } }),
                Row("Hours", (if (l.timed) l.hours else "none") + "  ►", opens = { hours(app, id) }),
            ) + placeRows(app, "p:$id", redo) + listOfNotNull(
                if (t.isNotEmpty()) Row("Empty it", "►", opens = { confirmScreen(app, "Empty ${l.name}?", "Takes all ${many(t.size, "title")} off this list on every device.", "Yes, empty it") {
                    put(app, MyLists.emptied(raw(app, l.titlesId), l)); app.toast("Emptied ${l.name}"); app.back() } }) else null,
                Row("Delete this list", "►", opens = { confirmScreen(app, "Delete ${l.name}?", "The list goes from every device. The films and shows stay where else you have them.", "Yes, delete it") {
                    put(app, MyLists.emptied(raw(app, l.titlesId), l)); put(app, MyLists.deleted(raw(app, MyLists.ID), l.id)); app.toast("Deleted ${l.name}"); app.back(); app.back() } }),
            )
        }
        s = live(all(app).firstOrNull { it.id == id }?.name ?: "List", { build() }, null, app)
        return s
    }

    private fun change(app: MainActivity, l: MyLists.UserList) = put(app, MyLists.changed(raw(app, MyLists.ID), l))

    private fun edit(app: MainActivity, id: String): Screen = live("Take off or move titles", {
        val l = all(app).firstOrNull { it.id == id }
        val t = l?.let { titles(app, it) }.orEmpty()
        if (l == null || t.isEmpty()) listOf(Row("Nothing on it."))
        else t.mapIndexed { i, e -> Row("${i + 1}. ${e.name}", e.year + "  ►", opens = { place(app, id, e) }) }
    }, null, app)

    private fun place(app: MainActivity, id: String, e: NextWatch.Entry): Screen = live(e.name, {
        val l = all(app).firstOrNull { it.id == id }
        val t = l?.let { titles(app, it) }.orEmpty()
        val i = t.indexOfFirst { it.id == e.id }
        fun move(by: Int) { if (l != null) MyLists.moved(raw(app, l.titlesId), l, e.id, by)?.let { put(app, it) }; app.refreshTop() }
        if (l == null || i < 0) listOf(Row("Not on this list any more."))
        else listOfNotNull(
            Row("${i + 1} of ${t.size} on ${l.name}"),
            if (i > 0) Row("Move earlier", action = { move(-1) }) else null,
            if (i < t.size - 1) Row("Move later", action = { move(1) }) else null,
            if (i > 0) Row("Move to the front", action = { move(-i) }) else null,
            Row("Take off this list", action = { put(app, MyLists.withoutTitle(raw(app, l.titlesId), l, e.id)); app.toast("Taken off ${l.name}"); app.back() }),
        )
    }, null, app)

    /** While its hours are on, a list goes to the top of the Basket. */
    private fun hours(app: MainActivity, id: String): Screen = live("Hours", {
        val l = all(app).firstOrNull { it.id == id }
        fun pick(title: String, each: (MyLists.UserList, Int) -> MyLists.UserList) = Screen(title, (0..23).map { h ->
            Row(MyLists.clock(h), action = { all(app).firstOrNull { it.id == id }?.let { change(app, each(it, h)) }; app.back() })
        })
        if (l == null) listOf(Row("This list has been deleted."))
        else listOfNotNull(
            Row("Between these hours the list goes to the top of your Basket."),
            Row("From", (if (l.from >= 0) MyLists.clock(l.from) else "not set") + "  ►", opens = { pick("From") { x, h -> MyLists.UserList(x.id, x.name, h, if (x.to >= 0 && x.to != h) x.to else (h + 3) % 24) } }),
            if (l.from >= 0) Row("Until", MyLists.clock(l.to) + "  ►", opens = { pick("Until") { x, h -> MyLists.UserList(x.id, x.name, x.from, h) } }) else null,
            if (l.from >= 0) Row("No hours", action = { change(app, MyLists.UserList(l.id, l.name)); app.refreshTop() }) else null,
        )
    }, null, app)

    // ---- shared with other people ---------------------------------------------------------------

    /** Each shared list as it was last read, for the profile in use. */
    val views = HashMap<String, SharedLists.View>()
    private var readAt = 0L
    private var readFor = ""

    fun mine(app: MainActivity) = SharedLists.memberships(raw(app, SharedLists.ID))
    private fun of(app: MainActivity, list: String) = mine(app).firstOrNull { it.list == list }
    private fun keep(app: MainActivity, m: SharedLists.Membership) = put(app, SharedLists.with(raw(app, SharedLists.ID), m))
    private fun forget(app: MainActivity, list: String) { put(app, SharedLists.without(raw(app, SharedLists.ID), list)); views.remove(list) }

    /** Reads every shared list again, no more than every five minutes unless [force]; [done] after each. */
    fun refresh(app: MainActivity, force: Boolean = false, done: () -> Unit) {
        val who = Profiles.current(app)?.id.orEmpty()
        if (who != readFor) { views.clear(); readFor = who; readAt = 0 }
        if (Account.authKey(app) == null || System.currentTimeMillis() - readAt < (if (force) 5_000 else 300_000)) return
        readAt = System.currentTimeMillis()
        mine(app).forEach { m -> run(app, m, { SharedLists.load(it) }) { done() } }
    }

    /** Does [work] on the list and keeps what comes back; [done] is given what went wrong, or null. */
    private fun run(app: MainActivity, m: SharedLists.Membership, work: (SharedLists.Membership) -> SharedLists.View, done: (String?) -> Unit) {
        val who = readFor
        Net.async({ work(m) }) { r ->
            if (who != readFor) return@async
            r.onSuccess {
                views[m.list] = it
                if (it.name.isNotEmpty() && it.name != m.name) of(app, m.list)?.let { k -> keep(app, SharedLists.Membership(k.list, k.member, k.token, it.name, k.me)) }
                done(null)
            }.onFailure { e ->
                if (e is SharedLists.Refused && e.gone) { forget(app, m.list); done("${m.name}: ${e.message}") }
                else done(if (e is SharedLists.Refused) e.message else Net.describe(e))
            }
        }
    }

    fun onShared(m: SharedLists.Membership, id: String) = views[m.list]?.items?.any { it.title == id } == true

    /** A title onto a shared list, or off it (yours, or any if the list is). */
    fun toggleShared(app: MainActivity, m: SharedLists.Membership, e: NextWatch.Entry, done: () -> Unit) {
        val v = views[m.list]
        val there = v?.items?.firstOrNull { it.title == e.id }
        if (there != null && !v.canRemove(there)) { app.toast("${there.byName} added it: only they or the list's owner can take it off"); return }
        run(app, m, { if (there != null) SharedLists.remove(it, e.id) else SharedLists.add(it, e.id, e.type, e.name, e.year) }) { bad ->
            app.toast(bad ?: if (there != null) "Taken off ${m.name}" else "Added to ${m.name}"); done()
        }
    }

    private fun me(app: MainActivity) = mine(app).lastOrNull()?.me ?: Profiles.current(app)?.name?.takeIf { !ProfileName.isAuto(it) }.orEmpty()

    private fun enter(app: MainActivity, said: String, work: () -> SharedLists.Membership) {
        app.toast(said)
        Net.async(work) { r ->
            r.onSuccess { m -> keep(app, m); app.push(shared(app, m.list)) }
                .onFailure { app.toast((it as? SharedLists.Refused)?.message ?: Net.describe(it)) }
        }
    }

    private fun makeShared(app: MainActivity) {
        if (!signedIn(app)) return
        ask(app, "Name the list", "", "e.g. Friday films", "Next") { name ->
            ask(app, "Your name on it", me(app), "The others see this", "Make it") { who -> enter(app, "Making it…") { SharedLists.create(name.take(40), who.take(30)) } }
        }
    }

    private fun join(app: MainActivity) {
        if (!signedIn(app)) return
        ask(app, "The list's code", "", "6 letters and numbers", "Next") { code ->
            ask(app, "Your name on it", me(app), "The others see this", "Join") { who -> enter(app, "Joining…") { SharedLists.join(code, who.take(30)) } }
        }
    }

    /** One shared list: what's to watch, most votes first, then what you've watched together, and who's in it. */
    fun shared(app: MainActivity, list: String): Screen {
        lateinit var s: Screen
        var note = ""
        fun build(): List<Row> {
            val m = of(app, list) ?: return listOf(Row(note.ifEmpty { "You're not in this list any more." }))
            val v = views[list] ?: return listOf(Row(note.ifEmpty { "Getting the list…" }))
            val redo = { s.rows = build(); app.refresh(s) }
            fun does(said: String, work: (SharedLists.Membership) -> SharedLists.View) = run(app, m, work) { bad -> app.toast(bad ?: said); redo() }
            fun item(i: SharedLists.Item) = Row(i.name, (if (i.votes > 0) many(i.votes, "vote") + (if (i.mine) " ✓" else "") else "by ${i.byName}") + "  ►", opens = { sharedItem(app, list, i.title) })
                .about(i.title, i.type, i.name)
            val rows = ArrayList<Row>()
            if (v.toWatch.isEmpty()) rows += Row("Nothing to watch yet. On a film or show's page, choose Lists, then ${v.name}.")
            else { rows += Row("──── To watch ────"); rows += v.toWatch.map { item(it) } }
            if (v.watchedTogether.isNotEmpty()) { rows += Row("──── Watched together ────"); rows += v.watchedTogether.map { item(it) } }
            rows += Row("──── Who's in it ────")
            rows += Row("Code to join", v.code)
            v.members.forEach { p ->
                val what = listOf(if (p.id == v.me) "you" else "", if (p.id == v.owner) "made it" else "").filter { it.isNotEmpty() }.joinToString(" · ")
                rows += if (v.isOwner && p.id != v.me) Row(p.name, "remove  ►", opens = { confirmScreen(app, "Remove ${p.name}?", "They can't see or add to ${v.name} any more.", "Yes, remove them") {
                    app.back(); does("Removed ${p.name}") { SharedLists.removeMember(it, p.id) } } }) else Row(p.name, what.ifEmpty { "in it" })
            }
            rows += Row("────────────────────")
            if (v.isOwner) {
                rows += Row("Rename", v.name + "  ►", action = { ask(app, "Rename ${v.name}", v.name, "Name", "Save") { n -> does("Renamed") { SharedLists.rename(it, n.take(40)) } } })
                rows += Row("Change the code", "the old one stops working", action = { does("New code made") { SharedLists.newCode(it) } })
            }
            rows += placeRows(app, "s:$list") { redo() }
            rows += if (v.isOwner) Row("Delete this list", "►", opens = { confirmScreen(app, "Delete ${v.name}?", "It goes for everyone in it.", "Yes, delete it") { leave(app, m) { SharedLists.delete(it) } } })
                else Row("Leave this list", "►", opens = { confirmScreen(app, "Leave ${v.name}?", "You'd need its code to come back.", "Yes, leave it") { leave(app, m) { SharedLists.leave(it) } } })
            return rows
        }
        s = live(of(app, list)?.name ?: "Shared list", { build() }, { redo -> of(app, list)?.let { m -> run(app, m, { SharedLists.load(it) }) { bad -> note = bad.orEmpty(); redo() } } }, app)
        return s
    }

    private fun leave(app: MainActivity, m: SharedLists.Membership, work: (SharedLists.Membership) -> Unit) = Net.async({ work(m) }) { r ->
        val e = r.exceptionOrNull()
        if (e == null || (e is SharedLists.Refused && e.gone)) { forget(app, m.list); app.toast("Done"); app.back(); app.back() }
        else app.toast((e as? SharedLists.Refused)?.message ?: Net.describe(e))
    }

    private fun sharedItem(app: MainActivity, list: String, id: String): Screen {
        lateinit var s: Screen
        fun build(): List<Row> {
            val m = of(app, list)
            val v = views[list]
            val i = v?.items?.firstOrNull { it.title == id }
            if (m == null || i == null) return listOf(Row("Not on this list any more."))
            fun does(said: String, back: Boolean = false, work: (SharedLists.Membership) -> SharedLists.View) =
                run(app, m, work) { bad -> app.toast(bad ?: said); if (bad == null && back) app.back() else { s.rows = build(); app.refresh(s) } }
            return listOfNotNull(
                Row("Added by", i.byName),
                if (i.voters.isNotEmpty()) Row("Voted for by", i.voters.joinToString(", ")) else null,
                if (i.watched == 0L) Row(if (i.mine) "Take my vote off" else "Vote for it", action = { does(if (i.mine) "Vote taken off" else "Voted") { SharedLists.vote(it, id) } }) else null,
                Row("Open it", "►", opens = { title(app, i.title, i.type, i.name, i.year) }),
                Row(if (i.watched > 0) "Put back in To watch" else "We watched it together", action = { does(if (i.watched > 0) "Back in To watch" else "Moved to Watched together") { SharedLists.watched(it, id) } }),
                if (v.canRemove(i)) Row("Take off this list", action = { does("Taken off", back = true) { SharedLists.remove(it, id) } }) else null,
            )
        }
        s = live(views[list]?.items?.firstOrNull { it.title == id }?.name ?: "Shared list", { build() }, null, app)
        return s
    }
}
