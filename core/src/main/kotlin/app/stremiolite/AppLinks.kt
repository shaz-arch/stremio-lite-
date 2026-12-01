package app.stremiolite

/** Where anyone can download Stremonino (always the newest build). */
object AppLinks {
    private const val BASE = "https://github.com/shaz-arch/stremio-lite-/releases/latest/download/"
    const val ANDROID = BASE + "stremonino.apk"
    const val LINUX = BASE + "stremonino-linux.jar"
    /** Modern: the poster app for phones, Fire TV 4K and Android TV (Android 8+). */
    const val MODERN = BASE + "stremonino-modern.apk"
    const val PAGE = "https://github.com/shaz-arch/stremio-lite-/releases/latest"
    /** The Downloader app's short code for the Android app (Fire Stick, Android TV). */
    const val DOWNLOADER_CODE = "4200313"
    /** The Downloader app's short code for Modern. */
    const val MODERN_CODE = "3823409"

    fun message(): String = "Stremonino, a simple Stremio app:\n" +
        "Android phone, Fire Stick or Android TV: $ANDROID\n" +
        "On a Fire Stick, in the Downloader app just type the code $DOWNLOADER_CODE\n" +
        "Modern (posters; phones, Fire TV 4K, Android TV): $MODERN, or Downloader code $MODERN_CODE\n" +
        "Linux (needs Java 17): $LINUX\n" +
        "Sign in with your own Stremio account."
}
