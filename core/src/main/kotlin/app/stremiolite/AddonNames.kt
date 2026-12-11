package app.stremiolite

/**
 * How an add-on's name is shown. Installs made by Stremonino's setup were named "… (Stick)" (from when
 * they were for the stick alone): they show as Stremonino's. Only what's shown changes; the name kept
 * on the account (and hidden rows, which are filed by it) stays as it is.
 */
object AddonNames {
    fun shown(name: String): String {
        if (!name.contains("(stick)", ignoreCase = true)) return name
        val bare = name.replace(Regex("""\s*\(stick\)\s*""", RegexOption.IGNORE_CASE), " ").trim()
        val low = bare.lowercase().replace(" ", "")
        return when {
            "aiostreams" in low -> "Stremonino streams"
            "aiometadata" in low || "catalog" in low -> "Stremonino catalogue"
            else -> "$bare (Stremonino)"
        }
    }
}
