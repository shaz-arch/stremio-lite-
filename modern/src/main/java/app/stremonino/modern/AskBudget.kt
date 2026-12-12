package app.stremonino.modern

/**
 * Questions nobody asked for (Not tonight, or not for you?), kept rare: one a day at most, and none
 * for three days after three in a row went unanswered. Questions you open yourself don't count.
 */
object AskBudget {
    private const val DAY = 86_400_000L
    private fun today() = System.currentTimeMillis() / DAY

    fun may(): Boolean = Shared.text("ask.day") != today().toString() && System.currentTimeMillis() >= (Shared.text("ask.wait").toLongOrNull() ?: 0L)

    fun asked() = Shared.putText("ask.day", today().toString())

    fun answered() = Shared.putText("ask.ignored", "0")

    fun ignored() {
        val n = (Shared.text("ask.ignored").toIntOrNull() ?: 0) + 1
        if (n >= 3) { Shared.putText("ask.wait", (System.currentTimeMillis() + 3 * DAY).toString()); Shared.putText("ask.ignored", "0") }
        else Shared.putText("ask.ignored", n.toString())
    }
}
