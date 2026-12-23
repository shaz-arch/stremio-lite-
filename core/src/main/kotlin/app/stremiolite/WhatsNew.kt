package app.stremiolite

/**
 * Settings › About › What's new, also shown once after an update: plain notes per build, newest
 * first. A build with no note of its own is covered by the next one that has one.
 */
object WhatsNew {
    class Note(val build: Int, val lines: List<String>)

    val NOTES = listOf(
        Note(604, listOf(
            "Classic: previews no longer give up when an old stick says it's short of memory. They pause for a moment and carry on.",
        )),
        Note(603, listOf(
            "Headphones: a tap plays or pauses in the app's own player, two taps go on 10 seconds and three go back. Taking them off pauses.",
            "Films open quicker: the add-on is asked for a link once, not at every step.",
            "Classic: previews now work on the old stick, with a count under the times. Back during the 3-2-1 goes to the title's page.",
        )),
        Note(602, listOf(
            "Classic's own player: the film loads behind the 3-2-1, so it plays as the count ends. OK starts it as soon as it can, Back leaves, any other key stops to choose.",
            "Classic's own player: pictures of where you're moving to, for MKV films up to 1080p. Fewer on an old stick. Switch them off in the player's panel, under Picture.",
            "Classic: your lists and shared lists, fuller title pages, hide spoilers, and a lowest rating for rows.",
        )),
        Note(600, listOf(
            "Classic on a TV: posters everywhere. Lists, Watched, Favourites, Waiting, the log, the calendar, profiles, Settings and signing in are all in the poster look, and it's how the app now opens.",
            "Classic: to go back to text, Settings › App › Home.",
        )),
        Note(599, listOf(
            "Classic: signing in is sturdier. A code still works if the app closed or showed a new one meanwhile, and the screen says what it's doing.",
            "Classic: signing in by typing asks for the email, then the password, each with Type on my phone.",
        )),
        Note(598, listOf(
            "Classic: Settings is in six sections, the same as Modern's: Logins, Watching, Streams, Catalogue, App and Checks.",
            "Classic: Settings › Streams has a best quality and a biggest file for Play best on this device.",
            "Classic: amber is the one look now. Other themes, your own colours, lines and bars, and Drives are gone from the menus.",
            "Classic on a TV: posters (Settings › App › Home) and its own player (Settings › Watching › Player), both off until you switch them on.",
            "Modern: the tests in You › Checks are together under Developer.",
        )),
        Note(343, listOf(
            "Modern: Add to basket is now Check out on a title's page, coloured with a tick once it's on (tap again to take it off), and posters say check out.",
        )),
        Note(342, listOf(
            "Modern: Alerts and Ready light up only for what you haven't looked at: new alerts to act on and new Ready titles are highlighted inside, and opening the folder turns the highlight off.",
        )),
        Note(341, listOf(
            "Modern: Check watchlist sits beside Sort in Check out.",
            "Modern (phone): the background check runs every 3 hours and also notifies films that moved to Ready on another device (not ones you've already seen in the app). You › Checks has Notifications (when it last ran, and a test) and Run the background check now.",
        )),
        Note(339, listOf(
            "Modern: the watchlist row is read whatever kind it is (AIOMetadata's MDBList Watchlist can be films and shows together), checked when Basket opens (at most every 2 minutes), with what it did and Check watchlist now at the top of Check out.",
        )),
        Note(338, listOf(
            "Modern: the streams line at the top of Basket and Browse shows when all's working (green) as well as when there's a problem.",
            "Modern: Waiting is checked when the app opens if the last check is over 6 hours old, so a TV moves films to Ready on its own too.",
            "Modern (phone): notifications as Classic's, every 6 hours in the background: films now available, new episodes and seasons (also in Alerts), and alerts to act on from your other devices.",
        )),
        Note(335, listOf(
            "Modern: Shared lists' page has your lists and Join, with Make a new list on its own page; what you type stays above the keyboard; a smaller Shared list button on title pages; a hiccup on the list service is tried again.",
            "Modern: every Basket folder splits into Films and Shows sections, and the film and TV icons are easier to tell apart.",
        )),
        Note(331, listOf(
            "Modern: Shared lists (Basket › Shared lists): make a list for movie nights or for you and your partner, invite with a 6-letter code, add titles from their page, vote, Watch this plays the top one, and Watched together keeps what you've seen.",
        )),
        Note(330, listOf(
            "Modern: Alerts split into To act on (a stream turned up, checked in Check out, added from your watchlist, stopped playing, anything pinned) at the top until dealt with, and the rest for info. Only the ones to act on count on the Basket tab.",
            "Modern: Continue watching is checked in the background (✓ plays or no stream right now) and has a Films / Shows switch.",
            "Modern: Pinned, your priority list above All. Pin from a title's page or the pin on any Basket list line.",
            "Modern: a film or TV icon on the right of every Basket list line.",
            "Modern: the Calendar drawer shows posters and covers the next 30 days plus episodes just out.",
            "Modern: new titles on your watchlist row go into the basket by themselves, checked and waiting in Check out.",
        )),
        Note(329, listOf(
            "Modern: a new profile's sign-in has Back to your other profiles, even after closing the app; signing in to an account already on the device goes to that profile instead of a second copy.",
            "Modern: You › Share Stremonino, as Classic's: Modern, Classic and Linux links to share (or QR codes on a TV) with both Downloader codes. Classic's share page lists Modern too.",
        )),
        Note(328, listOf(
            "Modern has its own Downloader code: 3823409 (Classic stays 4200313).",
            "Modern: create a free Stremio account on the sign-in screen (after agreeing to Stremio's terms).",
            "Modern: titles newly Ready pop up when Stremonino opens (for TVs, which have no notifications), and the Basket tab shows how many alerts are new.",
        )),
        Note(327, listOf(
            "Modern: Arrange your rows opens on Browse and Index, each its own page; hidden rows sit at the bottom of Browse or their folder, to show again.",
            "Modern: Reset Browse to default and Reset the Index to default, each asked twice.",
            "Modern: an add-on in Your add-ons opens its details (version, server, connection, rows) with Edit its settings, its install link and Remove.",
            "Modern: Install by link and Your add-ons work while add-ons are still loading.",
        )),
        Note(326, listOf(
            "Modern: settings that didn't change when pressed now do (your country, rows' size, services and categories, watched films, follow shows).",
            "Modern: Reload my rows and add-ons says when it's done; Check for updates says when you're on the latest build.",
            "Modern: Theme and clock the same on all your devices, or this device only.",
            "Modern: Your add-ons has Check connections again, Find add-ons (community lists) and Install by link.",
        )),
        Note(324, listOf(
            "Modern: Look — Theme (follow system, dark or light), Clock (Classic's choices, beside the headings or under the menu on a TV) and Ratings (which scores, order, votes, percentages).",
            "Modern: Your keys' Get key opens the key's page (or shows a QR code to scan on a TV).",
            "Modern: Your add-ons (versions, whether each connects, what each gives) and Stream speed (usual speed, recent tests, Test now).",
        )),
        Note(322, listOf(
            "Modern: You is tidied into sections like Classic's Settings: Profiles, Playing, Lists, Your setup, Checks and About, each line showing its value.",
            "Modern: subtitle language, watched films in lists and following shows you start can be changed here (shared with Classic).",
            "Modern: your streams are checked quietly every few hours (every 10 minutes while broken); a problem shows at the top of Basket and Browse. You › Is everything working? checks each link.",
        )),
        Note(320, listOf(
            "Modern: profiles — You › Profiles to add another Stremio account, switch, rename or remove; 'Who's watching?' at start with two or more.",
            "Modern: the kids lock, the same as Classic's and shared with it: parent PIN, age limit, hide Search, bedtime and a daily limit.",
            "A locked profile's You tab, switching and signing out need the PIN; titles over the age limit are left out of rows, lists and search, and won't play.",
        )),
        Note(318, listOf(
            "Modern: subtitles are automatic again (no Subtitles button on the title page): a file in your language from your add-ons, otherwise the video's own.",
            "Modern: mpv (Stremio's player) can be your player (You › Player): it picks the video's own subtitles in the language set in its settings.",
        )),
        Note(317, listOf(
            "Check streams tests that Play best's pick really opens, as Play best does: 'none opens… Wait for a stream' when they're placeholder clips.",
            "Basket fetches the latest from your account whenever it's open (and every minute), so titles played on another device move straight away.",
            "A title's streams and subtitles start coming as soon as its page opens, so the Subtitles choice is ready sooner.",
        )),
        Note(316, listOf(
            "Modern: Autoplay — when an episode ends (or reaches its credits) the next starts after 10 seconds; Play now, Stop or Back.",
            "Modern: Subtitles on a title's page — your usual, another language or add-on found, the file's own, or off; remembered for the film or whole show.",
            "Modern: episodes from the start skip the recap and intro where they're known; You › Playing has Autoplay, Skip intros and the Sleep timer.",
            "Play best checks a stream really opens before playing it and passes by placeholder clips; Choose stream warns about those and not-cached streams.",
            "Subtitles: 'no English subtitles' now says when the video likely has its own (WEB-DL, 'ESub'), in both apps and Check out.",
        )),
        Note(315, listOf(
            "Alerts: what changed in your Basket, newest first by day — titles checked, moves between lists, a stream turning up, release dates set or moved, a show's next episode dated. Shared across your devices.",
            "Check out: 'Take it out' is now 'Remove', and films that play say whether subtitles in your language were found.",
            "Waiting: Your order is the order you added them; date sorts use a show's next episode date.",
        )),
        Note(314, listOf(
            "Modern Basket: All counts every waiting film and followed show; Check out sits under Waiting; Calendar, Watched and Favourites sit a little apart.",
            "Newest / Oldest sort by the real release date. Waiting's films show their release date, and Waiting can be sorted.",
            "Browse: each For you row's All opens just that list.",
        )),
        Note(313, listOf(
            "Modern: For you moves to Browse, as rows after Coming soon (Top picks, Because you watched…, More like your favourites).",
            "Modern: Basket has All, an overview of everything on its way in sections (Continue, Next watch, Ready, Waiting, Check out).",
            "Modern: Coming soon lists are detailed like the rest, with the date and where on a line of their own. Search has New search, and starts fresh each time you open it.",
            "Lists no longer start with About this row.",
        )),
        Note(312, listOf(
            "Watching is now Basket. Add to basket on a title's page starts it: its streams are checked in the background and it waits in Check out (now the last line) for you to choose.",
            "Basket and Check Out are one list: titles show 'checking streams…' until they're checked, then what was found.",
            "Modern: tabs are Basket, Browse, Search, Index and You (settings and your keys); Back from a title returns to your place in any list.",
        )),
        Note(311, listOf(
            "A stream only counts as playing if it really opens: a title whose streams don't open can now Wait for a stream, and Wait for better on it waits for a stream instead.",
            "Modern: Coming soon is now two Browse rows (films, shows) at the end, which you can move or hide in Arrange; See all gives the dated list.",
        )),
        Note(309, listOf(
            "Choosing Next watch or Waiting for a title (from Check Out or its page) takes it out of the basket and Check Out.",
            "Watching: Check Out sits above Basket. Waiting: shows waiting for new episodes come before new seasons.",
            "Clear all (asked twice) on Next watch, Ready, Check Out and Waiting; Sort on catalogue lists.",
            "Modern: the Calendar, and Coming soon (films and shows) at the end of the Index.",
        )),
        Note(306, listOf(
            "Check Out (Watching): basket titles get their streams checked by themselves, then you choose Next watch, Wait for a stream, Wait for better, or take it out.",
            "Next watch only holds what plays; the rest waits for a stream and comes back via Ready. A film with a working stream is ready even before its digital release.",
            "One wait at a time, and Wait for a stream only when nothing plays.",
            "Choose / Check streams: subtitle info and the time it took.",
            "Modern: episode scores, the picked episode's own details, Follow buttons; details from your AIOMetadata.",
        )),
        Note(297, listOf(
            "Modern: Browse shows all your rows (it now reads each add-on's current rows, as Classic does).",
            "Modern: updates install from inside the app (Settings, or the bar at the top when one's ready).",
            "Modern: Settings › Player: VLC or Just Player. Subtitles go to VLC as a file it can read.",
        )),
        Note(259, listOf(
            "Updates install straight from the app (no browser or Downloader): allow Stremonino to install apps the first time.",
        )),
        Note(258, listOf(
            "Search my history (under Watched): anything you've played, on any device.",
            "Backup: keep this device's own settings (keys, kids lock, drives) on your account, locked with your passphrase.",
            "This screen: what's new after each update.",
        )),
        Note(257, listOf(
            "Your profile's name sits beside the line counter at the top.",
            "Settings › Look › Lines and bars: line style, the whole path in the title, counter, clock at the top or bottom, key hints.",
            "Settings › Look › Your own colours (and on Linux: copy kitty's, or use the terminal's own).",
        )),
        Note(254, listOf(
            "Kids lock: bedtime and a daily watch limit; the parent PIN allows the rest of the day.",
            "Watched › Your stats: time watching, films and episodes, your most-watched.",
            "Episode scores (★) in season lists.",
            "Settings › Your keys: send your keys to another device on the same Wi-Fi.",
            "When AIOStreams is down, titles go straight to your fail-safes for 10 minutes, then try it again.",
        )),
    )

    /** Notes for builds after [seen] up to [now], newest first. */
    fun since(seen: Int, now: Int): List<Note> = NOTES.filter { it.build in (seen + 1)..now }

    /** All the notes up to [now]. */
    fun upTo(now: Int): List<Note> = NOTES.filter { it.build <= now }
}
