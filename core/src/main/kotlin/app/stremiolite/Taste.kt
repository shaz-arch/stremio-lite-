package app.stremiolite

/**
 * The after-watch survey and what it learns (Your taste). Rather than "Liked it?", three short steps:
 * what stood out (choices that suit the title's kind), one step deeper on what you picked ("what kind of
 * humour?"), and how one thing sat (too slow / just right / too rushed), which tells what you don't like
 * as well. Whether you liked it is worked out from the answers. Kept on the account (the [NextWatch]
 * record's shape: the verdict in `year`, the answers in `show`).
 */
object Taste {
    const val ID = "stremiolite:taste"

    /** One kind of title's questions. [deeper]: an answer's follow-up choices. [scale]: what's asked last, and its three answers. */
    class Kind(val name: String, val stood: List<String>, val deeper: Map<String, List<String>>, val scale: Pair<String, List<String>>)

    val NOT_WORKED = listOf("Too slow", "Not my humour", "Too long", "Too dark", "Too silly", "Seen enough like it", "The acting")

    private val comedy = Kind("comedy",
        listOf("The humour", "The characters", "Easy to dip into", "The cast", "The era", "The writing"),
        mapOf("The humour" to listOf("Dry and witty", "Silly", "Awkward", "Dark", "Warm")),
        "The humour was" to listOf("Too tame", "Just right", "Too much"))
    private val factual = Kind("factual",
        listOf("The subject", "The story", "The access", "The people", "The presenting"),
        mapOf("The subject" to listOf("Sport", "Nature", "History", "Crime", "Music", "Science", "Food", "People"),
            "The access" to listOf("Behind the scenes", "Archive footage", "First-hand accounts")),
        "The pace was" to listOf("Too slow", "Just right", "Too rushed"))
    private val action = Kind("action",
        listOf("The action", "The world", "The effects", "The cast", "The story", "The fun"),
        mapOf("The action" to listOf("Fights", "Chases", "Big set pieces", "Heists"), "The world" to listOf("Space", "Superheroes", "Fantasy", "Near future")),
        "The tone was" to listOf("Too light", "Just right", "Too serious"))
    private val suspense = Kind("suspense",
        listOf("The tension", "The twists", "The mystery", "The acting", "The look"),
        mapOf("The tension" to listOf("Slow burn", "Edge of the seat", "Creepy"), "The mystery" to listOf("Whodunnit", "Conspiracy", "Puzzle box")),
        "The pace was" to listOf("Too slow", "Just right", "Too rushed"))
    private val drama = Kind("drama",
        listOf("The story", "The characters", "The acting", "The feel", "The music", "The ending"),
        mapOf("The feel" to listOf("Uplifting", "Bittersweet", "Heavy", "Romantic", "Cosy")),
        "The tone was" to listOf("Too light", "Just right", "Too heavy"))
    private val family = Kind("family",
        listOf("The humour", "The look", "The story", "Fun for everyone", "The songs"),
        mapOf("The humour" to listOf("Silly", "Clever", "Warm")),
        "The length was" to listOf("Wanted more", "Just right", "Dragged a bit"))

    /** The questions for a title of [genres] ([type] a film or a show). */
    fun kindOf(type: String, genres: List<String>): Kind {
        val g = genres.joinToString(" ").lowercase()
        return when {
            listOf("documentary", "reality", "talk", "news", "sport", "game show").any { it in g } -> factual
            listOf("animation", "family", "kids").any { it in g } -> family
            "comedy" in g -> comedy
            listOf("action", "adventure", "science fiction", "sci-fi", "fantasy").any { it in g } -> action
            listOf("thriller", "crime", "mystery", "horror").any { it in g } -> suspense
            else -> drama
        }
    }

    const val UP = "up"
    const val DOWN = "down"
    const val MID = "mid"

    class Entry(val id: String, val type: String, val name: String, val verdict: String, val answers: List<String>)

    fun parse(raw: String?): List<Entry> = NextWatch.parse(raw).map { Entry(it.id, it.type, it.name, it.year, it.show.split(';').filter { a -> a.isNotBlank() }) }

    /** [id]'s answers added (the newest replace an older survey of the same title). */
    fun with(raw: String?, id: String, type: String, name: String, verdict: String, answers: List<String>) =
        NextWatch.record(raw, NextWatch.added(NextWatch.parse(raw), NextWatch.Entry(id, type, name, verdict, answers.joinToString(";") { it.replace(";", ",") })), ID)

    /**
     * The verdict from the answers: things that stood out and the scale not at its bad end → liked;
     * "not for me" answers, or nothing that stood out with the scale at its bad end → not; else in between.
     */
    fun verdict(stood: List<String>, scale: String?, kind: Kind, notWorked: List<String>): String {
        if (notWorked.isNotEmpty()) return DOWN
        val bad = scale != null && scale != kind.scale.second[1] && scale != "Wanted more"
        return when {
            stood.isNotEmpty() && !bad -> UP
            stood.isEmpty() && bad -> DOWN
            else -> MID
        }
    }
}
