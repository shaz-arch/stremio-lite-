package app.stremiolite.linux

import app.stremiolite.Http

fun main(args: Array<String>) {
    if (args.contains("--version")) {
        println("Stremonino for Linux, build ${Updates.current}")
        return
    }
    Http.userAgent = "Stremonino/${Updates.current} (Linux)"
    LinuxPlatform.install()
    Profiles.start()
    app.stremiolite.Guide.dir = java.io.File(Store.dir, "guides")
    app.stremiolite.AgeRatings.dir = Store.root
    SpeedCheck.apply()
    app.stremiolite.SoundPick.wanted = { Prefs.audioDesc }
    TvRemote.start()
    MyFiles.Share.keepUp()
    if (Account.authKey != null && Profiles.all().size <= 1) App.later(300) { WhatsNewUi.maybeShow() }
    App.run(
        when {
            Profiles.all().size > 1 -> Profiles.chooser()
            Account.authKey != null -> Home.screen()
            else -> SignIn.screen()
        }
    )
}
