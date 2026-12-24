package com.mackandall.jdvr.data

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/**
 * App-wide preferences (the Settings section): things set once. Per-screen actions stay on the
 * screens. Compose state, so screens follow a change at once.
 */
class Prefs(
    context: Context,
) {
    private val p = context.getSharedPreferences("prefs", Context.MODE_PRIVATE)

    /** Guide: the programme's details beside the grid ("side") or above it ("top", grid full width). */
    var guideInfo by mutableStateOf(p.getString("guideInfo", BOTTOM) ?: BOTTOM)
        private set

    /** Guide beside layout: the details on the "right" (as before) or the "left" of the grid. */
    var guideSide by mutableStateOf(p.getString("guideSide", RIGHT) ?: RIGHT)
        private set

    /** Back from live TV to the guide: the channel keeps playing in the details picture. */
    var guideKeepPlaying by mutableStateOf(p.getBoolean("guideKeepPlaying", true))

    // OK on a programme on now in the guide: false = its actions (as before), true = watch the channel
    // (hold OK, or Menu, for the actions).
    var guideOkWatch by mutableStateOf(p.getBoolean("guideOkWatch", false))

    // CH+/CH− in the guide: channels per press (0 = a screenful), and whether holding them speeds up.
    var guidePageRows by mutableStateOf(p.getInt("guidePageRows", 0).takeIf { it in GUIDE_PAGE_ROWS } ?: 0)
    var guideFastHold by mutableStateOf(p.getBoolean("guideFastHold", false))
        private set

    // Back in the guide, scrolled down: to the top channel first (as Channels DVR does), then out.
    var guideBackTop by mutableStateOf(p.getBoolean("guideBackTop", true))
        private set

    /** The channel's sound while it plays in the guide: "on", "lower" or "mute". */
    var guideSound by mutableStateOf(p.getString("guideSound", LOWER) ?: LOWER)
        private set

    /** Back in the guide while a channel plays there: "stop" it, or "full" screen again. */
    var guideBack by mutableStateOf(p.getString("guideBack", STOP) ?: STOP)
        private set

    /** Picture in picture: its corner ("br", "tr", "bl", "tl") and size (small, medium, large). */
    var pipCorner by mutableStateOf(p.getString("pipCorner", "br") ?: "br")
        private set
    var pipSize by mutableStateOf(p.getString("pipSize", MEDIUM) ?: MEDIUM)
        private set

    /** A border round the small live pictures (the guide's and picture in picture): "off", "thin" or "medium". */
    var pictureBorder by mutableStateOf(p.getString("pictureBorder", OFF_BORDER) ?: OFF_BORDER)
        private set

    /** Multiview: who makes the pictures, "auto" (the server for TVs that can't play several), "tv" or "server". */
    var multiviewMode by mutableStateOf(p.getString("multiviewMode", MV_AUTO) ?: MV_AUTO)
        private set

    /** Multiview on this TV: most pictures at once (0 = automatic: 4 on a Shield, 2 elsewhere). */
    var multiviewMax by mutableIntStateOf(p.getInt("multiviewMax", 0))
        private set

    fun changeMultiviewMode(v: String) {
        multiviewMode = v
        p.edit().putString("multiviewMode", v).apply()
    }

    fun changeMultiviewMax(v: Int) {
        multiviewMax = v
        p.edit().putInt("multiviewMax", v).apply()
    }

    /** Live TV with a second picture open: holding OK swaps the two (off: holding OK is just a press). */
    var holdOkSwap by mutableStateOf(p.getBoolean("holdOkSwap", true))
        private set

    /** ▲ over live TV: the next channel ("channel", as before), the favourites bar, or nothing. CH+ always changes channel. */
    var liveUp by mutableStateOf(p.getString("liveUp", UP_CHANNEL)?.takeIf { it in setOf(UP_CHANNEL, UP_FAVOURITES, UP_NOTHING) } ?: UP_CHANNEL)
        private set

    fun changeLiveUp(v: String) {
        liveUp = v
        p.edit().putString("liveUp", v).apply()
    }

    /** Live TV: OK pressed twice quickly goes back to the channel watched before (off: OK opens the controls at once). */
    var okTwiceLast by mutableStateOf(p.getBoolean("okTwiceLast", false))
        private set

    fun changeOkTwiceLast(v: Boolean) {
        okTwiceLast = v
        p.edit().putBoolean("okTwiceLast", v).apply()
    }

    /** The screen JDVR opens on: a Screen key (home, guide, livetv, recorded). */
    var startScreen by mutableStateOf(p.getString("startScreen", "home")?.takeIf { it in START_SCREENS } ?: "home")
        private set

    fun changeStartScreen(v: String) {
        startScreen = v
        p.edit().putString("startScreen", v).apply()
    }

    /** Live TV: changing channel while behind live asks first (what you were watching is left behind). */
    var askBehindLive by mutableStateOf(p.getBoolean("askBehindLive", true))
        private set

    fun changeAskBehindLive(v: Boolean) {
        askBehindLive = v
        p.edit().putBoolean("askBehindLive", v).apply()
    }

    /** OK on live TV pauses at once; holding it opens the controls. Off: OK opens the controls, as before. */
    var okPauses by mutableStateOf(p.getBoolean("okPauses", false))
        private set

    fun changeOkPauses(v: Boolean) {
        okPauses = v
        p.edit().putBoolean("okPauses", v).apply()
    }

    /** A faint sound every this many minutes while paused, so a Bluetooth speaker doesn't switch itself off: 0 never. */
    var speakerNudgeMinutes by mutableStateOf(p.getInt("speakerNudgeMinutes", 0))
        private set

    fun changeSpeakerNudgeMinutes(v: Int) {
        speakerNudgeMinutes = v
        p.edit().putInt("speakerNudgeMinutes", v).apply()
    }

    /** How long the screen stays on while playback is paused, in minutes: 0 not at all, [AWAKE_ALWAYS] for as long as it's paused. */
    var pauseAwakeMinutes by mutableStateOf(p.getInt("pauseAwakeMinutes", 60))
        private set

    fun changePauseAwakeMinutes(v: Int) {
        pauseAwakeMinutes = v
        p.edit().putInt("pauseAwakeMinutes", v).apply()
    }

    /** NextPVR: the channel group that holds the favourite channels (NextPVR has no favourites of its own). */
    var favouritesGroup by mutableStateOf(p.getString("favouritesGroup", FAVOURITES_GROUP)?.ifBlank { null } ?: FAVOURITES_GROUP)
        private set

    fun changeFavouritesGroup(v: String) {
        favouritesGroup = v
        p.edit().putString("favouritesGroup", v).apply()
    }

    /** The favourites bar shows the recent channels (▲ in the bar changes it). */
    var favouritesBarRecent by mutableStateOf(p.getBoolean("favouritesBarRecent", false))
        private set

    fun changeFavouritesBarRecent(v: Boolean) {
        favouritesBarRecent = v
        p.edit().putBoolean("favouritesBarRecent", v).apply()
    }

    /** The favourites bar with no favourites yet: the recent channels instead ("recent"), or just how to add some ("none"). */
    var favouritesFallback by mutableStateOf(p.getString("favouritesFallback", RECENT) ?: RECENT)
        private set

    fun changeFavouritesFallback(v: String) {
        favouritesFallback = v
        p.edit().putString("favouritesFallback", v).apply()
    }

    /** The speaker sound plays whenever JDVR is open with nothing playing (false: only while paused). */
    var speakerNudgeAnywhere by mutableStateOf(p.getBoolean("speakerNudgeAnywhere", false))
        private set

    fun changeSpeakerNudgeAnywhere(v: Boolean) {
        speakerNudgeAnywhere = v
        p.edit().putBoolean("speakerNudgeAnywhere", v).apply()
    }

    /** Guide and search: a programme's actions "docked" on the right, or "floating" in the middle. */
    var programActions by mutableStateOf(p.getString("programActions", DOCKED) ?: DOCKED)
        private set

    /**
     * The programme panel's layout (guide, search, live TV info): "classic" (titles over two
     * columns of buttons), "top" (the programme's picture on top, as tall as the buttons leave
     * room for) or "side" (the picture beside one column of buttons).
     */
    var panelLayout by mutableStateOf(p.getString("panelLayout", CLASSIC) ?: CLASSIC)
        private set

    /**
     * Pop-ups over a picture (the programme panel, the players' bars and questions, Up Next, the
     * mini guide): "off" keeps each as it is; "light", "medium" and "strong" let more of the picture
     * through. Strong is as far as it goes: text stays readable over a busy picture.
     */
    var seeThrough by mutableStateOf(p.getString("seeThrough", OFF) ?: OFF)
        private set

    /** The most opaque a pop-up over a picture may be ([seeThrough]); 1 = as each is drawn. */
    val seeThroughAlpha: Float
        get() =
            when (seeThrough) {
                LIGHT -> 0.93f
                MEDIUM -> 0.87f
                STRONG -> 0.8f
                else -> 1f
            }

    /**
     * The bar under live TV and recordings: "full" (edge to edge) or floating in the middle at
     * "small", "medium" or "large"; the smaller ones keep the main buttons and put the rest behind ⋯.
     */
    var playbackBar by mutableStateOf(p.getString("playbackBar", FULL) ?: FULL)
        private set

    /** Commercials in recordings: "ask" (a Skip prompt), "auto" or "off". */
    var commercialSkip by mutableStateOf(p.getString("commercialSkip", ASK) ?: ASK)
        private set

    /** Intros / recaps / previews: "ask", "auto" or "off". */
    var introSkip by mutableStateOf(p.getString("introSkip", ASK) ?: ASK)
        private set

    /** The channel group the guide shows ("" = the first, all channels). */
    var channelGroup by mutableStateOf(p.getString("channelGroup", "") ?: "")
        private set

    fun changeChannelGroup(v: String) {
        channelGroup = v
        p.edit().putString("channelGroup", v).apply()
    }

    /** Libraries kept out of the menu (by id); new ones show up. */
    var hiddenLibraries by mutableStateOf(p.getStringSet("hiddenLibraries", emptySet())?.toSet() ?: emptySet())
        private set

    /** Libraries left without a "Recently added" row on Home (by id); new ones get one. */
    var homeHiddenLibraries by mutableStateOf(p.getStringSet("homeHiddenLibraries", emptySet())?.toSet() ?: emptySet())
        private set

    fun toggleHomeLibrary(id: String) {
        homeHiddenLibraries = if (id in homeHiddenLibraries) homeHiddenLibraries - id else homeHiddenLibraries + id
        p.edit().putStringSet("homeHiddenLibraries", homeHiddenLibraries).apply()
    }

    /** Libraries listed newest first (by id); the rest are A–Z. */
    var newestLibraries by mutableStateOf(p.getStringSet("newestLibraries", emptySet())?.toSet() ?: emptySet())
        private set

    fun changeLibraryNewest(
        libraryId: String,
        newest: Boolean,
    ) {
        newestLibraries = if (newest) newestLibraries + libraryId else newestLibraries - libraryId
        p.edit().putStringSet("newestLibraries", newestLibraries).apply()
    }

    /** A library's own view ("banner" or "shows", by library id); a library not listed follows Recorded Shows. */
    var libraryViews by mutableStateOf(
        p.getStringSet("libraryViews", emptySet()).orEmpty().mapNotNull { e -> e.split('=', limit = 2).takeIf { it.size == 2 }?.let { it[0] to it[1] } }.toMap(),
    )
        private set

    /** Whether a library shows banners: its own choice, else Recorded Shows' (posters for By date). */
    fun libraryBanner(libraryId: String): Boolean = (libraryViews[libraryId] ?: recordingsView) == BANNER

    fun changeLibraryView(
        libraryId: String,
        banner: Boolean,
    ) {
        libraryViews = libraryViews + (libraryId to if (banner) BANNER else SHOWS)
        p.edit().putStringSet("libraryViews", libraryViews.map { (k, v) -> "$k=$v" }.toSet()).apply()
    }

    /** Recorded Shows: "current" (the live recordings folder), "archived", or "all". */
    var recordingsFilter by mutableStateOf(p.getString("recordingsFilter", CURRENT) ?: CURRENT)

    // Recorded Shows as cards per show (SHOWS), one line per recording by date (BY_DATE), or a banner per show (BANNER).
    var recordingsView by mutableStateOf(p.getString("recordingsView", SHOWS) ?: SHOWS)
        private set

    /** The Banner view's info panel: the show's wide picture ("wide") or its poster ("poster"). */
    var bannerPanel by mutableStateOf(p.getString("bannerPanel", WIDE) ?: WIDE)
        private set

    fun changeBannerPanel(v: String) {
        bannerPanel = v
        p.edit().putString("bannerPanel", v).apply()
    }

    /** The Banner view's focus: moves down the list ("moves"), or stays in the middle while the list scrolls ("middle"). */
    var bannerFocus by mutableStateOf(p.getString("bannerFocus", MOVES) ?: MOVES)
        private set

    fun changeBannerFocus(v: String) {
        bannerFocus = v
        p.edit().putString("bannerFocus", v).apply()
    }

    /** The Banner view's focus outline, in dp: 3 (thick), 1 (thin) or 0 (none: the taller banner alone shows focus). */
    var bannerOutline by mutableStateOf(p.getInt("bannerOutline", 3))
        private set

    fun changeBannerOutline(v: Int) {
        bannerOutline = v
        p.edit().putInt("bannerOutline", v).apply()
    }

    /** The Banner view's motion as focus moves: "smooth", "quick" (short, no zoom) or "none" (instant: fastest on a slow TV). */
    var bannerMotion by mutableStateOf(p.getString("bannerMotion", QUICK) ?: QUICK)
        private set

    fun changeBannerMotion(v: String) {
        bannerMotion = v
        p.edit().putString("bannerMotion", v).apply()
    }

    /** The Banner view's order: newest first ("newest") or by name ("az", with jumps by letter). */
    var bannerOrder by mutableStateOf(p.getString("bannerOrder", NEWEST) ?: NEWEST)
        private set

    fun changeBannerOrder(v: String) {
        bannerOrder = v
        p.edit().putString("bannerOrder", v).apply()
    }

    /** The Banner view: a show's own banner picture where it has one, rather than its backdrop and logo. */
    var bannerOwnArt by mutableStateOf(p.getBoolean("bannerOwnArt", false))
        private set

    fun changeBannerOwnArt(v: Boolean) {
        bannerOwnArt = v
        p.edit().putBoolean("bannerOwnArt", v).apply()
    }

    /** A show's episodes: "list" (rows plus the focused episode's details) or "tiles" (web client style). */
    var episodeView by mutableStateOf(p.getString("episodeView", LIST) ?: LIST)
        private set

    fun changeEpisodeView(v: String) {
        episodeView = v
        p.edit().putString("episodeView", v).apply()
    }

    /** Subtitles and closed captions when something starts: "off", or "on" when there are any. */
    var subtitles by mutableStateOf(p.getString("subtitles", OFF) ?: OFF)
        private set

    fun changeSubtitles(v: String) {
        subtitles = v
        p.edit().putString("subtitles", v).apply()
    }

    /** Teletext subtitles (Australia, Europe): white on a black box (false), or each line in the colour broadcast (true). */
    var teletextColours by mutableStateOf(p.getBoolean("teletextColours", false).also { com.mackandall.jdvr.player.TeletextStyle.colours = it })
        private set

    fun changeTeletextColours(v: Boolean) {
        teletextColours = v
        com.mackandall.jdvr.player.TeletextStyle.colours = v
        p.edit().putBoolean("teletextColours", v).apply()
    }

    /** The guide's background: the picture of the programme the cursor rests on, after this many seconds (0: off). */
    var guideArtSeconds by mutableStateOf(p.getInt("guideArtSeconds", 3))
        private set

    fun changeGuideArtSeconds(v: Int) {
        guideArtSeconds = v
        p.edit().putInt("guideArtSeconds", v).apply()
    }

    /** How many hours the guide spans (SageTV's wider guide); programme names shorten to fit. */
    var guideHours by mutableStateOf(p.getInt("guideHours", 2).takeIf { it in GUIDE_HOURS } ?: 2)
        private set

    fun changeGuideHours(v: Int) {
        guideHours = v
        p.edit().putInt("guideHours", v).apply()
    }

    /** Shorter programme names in narrow guide cells ("Law & Order: Special Victims Unit" → "L&O: SVU"). */
    var guideShortNames by mutableStateOf(p.getBoolean("guideShortNames", true))
        private set

    fun changeGuideShortNames(v: Boolean) {
        guideShortNames = v
        p.edit().putBoolean("guideShortNames", v).apply()
    }

    /**
     * Guide rows: "standard" (about 4 channels on screen, the band above or below the guide), "medium"
     * (about 6: shorter rows, still with the episode line) or "compact" (about 8: one line per
     * programme, its title and marks). Before there were three it was the on/off "guideCompact".
     */
    var guideRows by mutableStateOf(p.getString("guideRows", null)?.takeIf { it in GUIDE_ROWS } ?: if (p.getBoolean("guideCompact", false)) ROWS_COMPACT else ROWS_STANDARD)
        private set

    fun changeGuideRows(v: String) {
        guideRows = v
        p.edit().putString("guideRows", v).apply()
    }

    /** The guide's channel column: "both" the number and the logo, the "number" alone, or the "logo" alone. */
    var guideChannels by mutableStateOf(p.getString("guideChannels", CH_BOTH)?.takeIf { it in GUIDE_CHANNELS } ?: CH_BOTH)
        private set

    fun changeGuideChannels(v: String) {
        guideChannels = v
        p.edit().putString("guideChannels", v).apply()
    }

    /** A tab at the end of a guide row counting that channel's recordings past the window. */
    var guideLaterTabs by mutableStateOf(p.getBoolean("guideLaterTabs", true))
        private set

    fun changeGuideLaterTabs(v: Boolean) {
        guideLaterTabs = v
        p.edit().putBoolean("guideLaterTabs", v).apply()
    }

    /** ◄ from what's on now reaches the channel's logo; OK there opens its schedule, down the screen by day. */
    var guideChannelSchedule by mutableStateOf(p.getBoolean("guideChannelSchedule", true))
        private set

    fun changeGuideChannelSchedule(v: Boolean) {
        guideChannelSchedule = v
        p.edit().putBoolean("guideChannelSchedule", v).apply()
    }

    /** The player's progress bar: silver (the theme's text colour), apart from the amber commercial marks; off: the theme's focus colour. */
    var progressSilver by mutableStateOf(p.getBoolean("progressSilver", true))
        private set

    fun changeProgressSilver(v: Boolean) {
        progressSilver = v
        p.edit().putBoolean("progressSilver", v).apply()
    }

    /** Record series opens the series options first (which episodes, channel, keep…); off: set up with the server's defaults. */
    var seriesOptionsFirst by mutableStateOf(p.getBoolean("seriesOptionsFirst", true))
        private set

    fun changeSeriesOptionsFirst(v: Boolean) {
        seriesOptionsFirst = v
        p.edit().putBoolean("seriesOptionsFirst", v).apply()
    }

    /** The colour theme (Settings › Appearance): a key of [com.mackandall.jdvr.ui.Palettes]. */
    var theme by mutableStateOf(p.getString("theme", "midnight") ?: "midnight")
        private set

    /** A light theme's backdrop (Settings › Backdrop): a key of [com.mackandall.jdvr.ui.Washes]. */
    var wash by mutableStateOf(p.getString("wash", "blue") ?: "blue")
        private set

    /** Gemstone's colour (the theme gallery's swatches): a key of [com.mackandall.jdvr.ui.Gems]. */
    var gem by mutableStateOf(p.getString("gem", "sapphire") ?: "sapphire")
        private set

    fun changeGem(v: String) {
        gem = v
        com.mackandall.jdvr.ui.Jc.palette =
            com.mackandall.jdvr.ui
                .paletteFor(theme, v)
        p.edit().putString("gem", v).apply()
    }

    init {
        com.mackandall.jdvr.ui.Jc.palette =
            com.mackandall.jdvr.ui
                .paletteFor(theme, gem)
        com.mackandall.jdvr.ui.Jc.wash =
            com.mackandall.jdvr.ui
                .washFor(wash)
    }

    fun changeWash(v: String) {
        wash = v
        com.mackandall.jdvr.ui.Jc.wash =
            com.mackandall.jdvr.ui
                .washFor(v)
        p.edit().putString("wash", v).apply()
    }

    fun changeTheme(v: String) {
        theme = v
        com.mackandall.jdvr.ui.Jc.palette =
            com.mackandall.jdvr.ui
                .paletteFor(v, gem)
        p.edit().putString("theme", v).apply()
    }

    /**
     * Live TV's pause, rewind and skips: the "full" info bar, one "slim" strip, or "buttons": the strip,
     * and under OK the strip with the controls in one row. Before there were three it was on/off "slimPause".
     */
    var pauseDisplay by mutableStateOf(p.getString("pauseDisplay", null)?.takeIf { it in PAUSE_DISPLAYS } ?: if (p.getBoolean("slimPause", false)) PAUSE_SLIM else PAUSE_FULL)
        private set

    fun changePauseDisplay(v: String) {
        pauseDisplay = v
        p.edit().putString("pauseDisplay", v).apply()
    }

    /** The box at the top while a recording, an archive item or live TV plays (with the info bar). */
    var infoBoxTop by mutableStateOf(p.getBoolean("infoBoxTop", true))
        private set

    fun changeInfoBoxTop(v: Boolean) {
        infoBoxTop = v
        p.edit().putBoolean("infoBoxTop", v).apply()
    }

    /** A details page's buttons: with their labels, or icons alone (the label over the focused one). */
    var iconButtons by mutableStateOf(p.getBoolean("iconButtons", false))
        private set

    fun changeIconButtons(v: Boolean) {
        iconButtons = v
        p.edit().putBoolean("iconButtons", v).apply()
    }

    /** A recorded show's page: the show's seasons in the libraries below its recordings. */
    var moreSeasons by mutableStateOf(p.getBoolean("moreSeasons", true))
        private set

    fun changeMoreSeasons(v: Boolean) {
        moreSeasons = v
        p.edit().putBoolean("moreSeasons", v).apply()
    }

    /** Up Next: near the end of a show's recording or archive episode, a card naming the next one. */
    var upNext by mutableStateOf(p.getBoolean("upNext", true))
        private set

    fun changeUpNext(v: Boolean) {
        upNext = v
        p.edit().putBoolean("upNext", v).apply()
    }

    /** Seconds the Up Next card counts down before playing the next episode; 0: it waits for OK. */
    var upNextCountdown by mutableStateOf(p.getInt("upNextCountdown", 10))
        private set

    fun changeUpNextCountdown(v: Int) {
        upNextCountdown = v
        p.edit().putInt("upNextCountdown", v).apply()
    }

    /** Seconds before the last commercial break (where the show ends) that the card shows: the credits. */
    var upNextBeforeBreak by mutableStateOf(p.getInt("upNextBeforeBreak", 40))
        private set

    fun changeUpNextBeforeBreak(v: Int) {
        upNextBeforeBreak = v
        p.edit().putInt("upNextBeforeBreak", v).apply()
    }

    /** Seconds before the end of a file without commercial marks (cut archives) that the card shows. */
    var upNextBeforeEnd by mutableStateOf(p.getInt("upNextBeforeEnd", 45))
        private set

    fun changeUpNextBeforeEnd(v: Int) {
        upNextBeforeEnd = v
        p.edit().putInt("upNextBeforeEnd", v).apply()
    }

    /** Count down to the next recorded episode even when episodes between are missing; off: wait for OK then. */
    var upNextSkipGaps by mutableStateOf(p.getBoolean("upNextSkipGaps", true))
        private set

    fun changeUpNextSkipGaps(v: Boolean) {
        upNextSkipGaps = v
        p.edit().putBoolean("upNextSkipGaps", v).apply()
    }

    /**
     * Live TV (full screen, the guide's picture, Multiview): after this many hours with no key
     * pressed, ask "Still watching?" when the next programme starts, and stop if nobody answers, so
     * a TV switched off with JDVR still playing doesn't hold a tuner forever. 0: never ask.
     */
    var liveStillWatchingHours by mutableStateOf(p.getInt("liveStillWatchingHours", 4))
        private set

    fun changeLiveStillWatchingHours(v: Int) {
        liveStillWatchingHours = v
        p.edit().putInt("liveStillWatchingHours", v).apply()
    }

    /** The guide: a NEW badge on first-run programmes (a series not marked repeat, as the web guide's New). */
    var guideNewBadge by mutableStateOf(p.getBoolean("guideNewBadge", true))
        private set

    fun changeGuideNewBadge(v: Boolean) {
        guideNewBadge = v
        p.edit().putBoolean("guideNewBadge", v).apply()
    }

    /** "[NEW]" / "(New)" written into programme titles by some guide sources: taken out (it marks the programme new instead). */
    var guideRemoveNewText by mutableStateOf(p.getBoolean("guideRemoveNewText", true))
        private set

    fun changeGuideRemoveNewText(v: Boolean) {
        guideRemoveNewText = v
        p.edit().putBoolean("guideRemoveNewText", v).apply()
    }

    /**
     * Live channels play the server's HLS copy alone (one connection to the source, as Jellyfin's own
     * apps), instead of the direct stream with the copy beside it for pause and rewind.
     */
    var liveViaServerCopy by mutableStateOf(p.getBoolean("liveViaServerCopy", false))
        private set

    fun changeLiveViaServerCopy(v: Boolean) {
        liveViaServerCopy = v
        p.edit().putBoolean("liveViaServerCopy", v).apply()
    }

    /** After this many episodes played by Up Next with no key pressed, ask "Still watching?"; 0: never. */
    var stillWatchingAfter by mutableStateOf(p.getInt("stillWatchingAfter", 3))
        private set

    fun changeStillWatchingAfter(v: Int) {
        stillWatchingAfter = v
        p.edit().putInt("stillWatchingAfter", v).apply()
    }

    /** Weather on Home (Open-Meteo): on/off, the town (name and coordinates), °F or °C. */
    var weatherOn by mutableStateOf(p.getBoolean("weatherOn", true))
        private set
    var weatherPlace by mutableStateOf(
        p.getString("weatherName", null)?.let { n -> Place(n, p.getFloat("weatherLat", 0f).toDouble(), p.getFloat("weatherLon", 0f).toDouble()) },
    )
        private set
    var fahrenheit by mutableStateOf(p.getBoolean("fahrenheit", true))
        private set

    fun changeWeatherOn(v: Boolean) {
        weatherOn = v
        p.edit().putBoolean("weatherOn", v).apply()
    }

    fun changeWeatherPlace(v: Place) {
        weatherPlace = v
        p
            .edit()
            .putString("weatherName", v.name)
            .putFloat("weatherLat", v.latitude.toFloat())
            .putFloat("weatherLon", v.longitude.toFloat())
            .apply()
    }

    // Navigation sounds: Android TV's own ticks when the TV's System sounds are on (true), or none.
    var navSounds by mutableStateOf(p.getBoolean("navSounds", true))
        private set

    fun changeNavSounds(v: Boolean) {
        navSounds = v
        p.edit().putBoolean("navSounds", v).apply()
    }

    fun changeFahrenheit(v: Boolean) {
        fahrenheit = v
        p.edit().putBoolean("fahrenheit", v).apply()
    }

    // Your week's calendar (the TV's Google account, through Android's calendar store): on unless
    // turned off; the permission is asked the first time Your week opens.
    var calendarOn by mutableStateOf(p.getBoolean("calendarOn", true))
        private set
    var calendarAsked by mutableStateOf(p.getBoolean("calendarAsked", false))
        private set

    // Calendars chosen differently from the default (holidays off, the rest on): "id=1" / "id=0".
    var calendarChoices by mutableStateOf(p.getStringSet("calendarChoices", emptySet())?.toSet() ?: emptySet())
        private set

    fun changeCalendarOn(v: Boolean) {
        calendarOn = v
        p.edit().putBoolean("calendarOn", v).apply()
    }

    fun markCalendarAsked() {
        calendarAsked = true
        p.edit().putBoolean("calendarAsked", true).apply()
    }

    fun calendarShown(c: TvCalendar): Boolean =
        when {
            "${c.id}=1" in calendarChoices -> true
            "${c.id}=0" in calendarChoices -> false
            else -> !c.holidays
        }

    // Events hidden on this TV (their event id: every day of a repeating one), and the ones to be
    // reminded of. Nothing changes in Google.
    var hiddenEvents by mutableStateOf(p.getStringSet("hiddenEvents", emptySet())?.toSet() ?: emptySet())
        private set
    var remindEvents by mutableStateOf(p.getStringSet("remindEvents", emptySet())?.toSet() ?: emptySet())
        private set

    // Reminders on screen before an event: for the ones chosen (Remind me), for all, or none; and how long before.
    var eventReminders by mutableStateOf(p.getString("eventReminders", REMIND_CHOSEN) ?: REMIND_CHOSEN)
        private set
    var reminderMinutes by mutableStateOf(p.getInt("reminderMinutes", 30))
        private set

    fun hideEvent(eventId: Long) {
        hiddenEvents = hiddenEvents + eventId.toString()
        p.edit().putStringSet("hiddenEvents", hiddenEvents).apply()
    }

    fun unhideAllEvents() {
        hiddenEvents = emptySet()
        p.edit().putStringSet("hiddenEvents", hiddenEvents).apply()
    }

    fun toggleRemind(eventId: Long) {
        val id = eventId.toString()
        remindEvents = if (id in remindEvents) remindEvents - id else remindEvents + id
        p.edit().putStringSet("remindEvents", remindEvents).apply()
    }

    fun reminds(eventId: Long): Boolean =
        when (eventReminders) {
            REMIND_ALL -> true
            REMIND_CHOSEN -> eventId.toString() in remindEvents
            else -> false
        }

    fun changeEventReminders(v: String) {
        eventReminders = v
        p.edit().putString("eventReminders", v).apply()
    }

    /** Calendar events coloured by time (green ahead, red from the reminder time to its end, grey after), or by their calendar. */
    var eventTimeColours by mutableStateOf(p.getBoolean("eventTimeColours", true))
        private set

    /** Your week's day cards: up to 4 lines each, under the weather on the sky (off: as many as fit). */
    var weekShortDays by mutableStateOf(p.getBoolean("weekShortDays", true))
        private set

    fun changeWeekShortDays(v: Boolean) {
        weekShortDays = v
        p.edit().putBoolean("weekShortDays", v).apply()
    }

    /** Home's Now playing tile: its LED equalizer moves with the music (off: still bars). */
    var musicEqualizer by mutableStateOf(p.getBoolean("musicEqualizer", true))
        private set

    fun changeMusicEqualizer(v: Boolean) {
        musicEqualizer = v
        p.edit().putBoolean("musicEqualizer", v).apply()
    }

    /** The queue opened from Home's Now playing tile: "auto" (two columns unless the TV's text is large), "1" or "2". */
    var musicQueueColumns by mutableStateOf(p.getString("musicQueueColumns", AUTO) ?: AUTO)
        private set

    fun changeMusicQueueColumns(v: String) {
        musicQueueColumns = v
        p.edit().putString("musicQueueColumns", v).apply()
    }

    /** That queue closes by itself after this many seconds with no key pressed (0: only with List). */
    var musicQueueClose by mutableIntStateOf(p.getInt("musicQueueClose", 60))
        private set

    fun changeMusicQueueClose(v: Int) {
        musicQueueClose = v
        p.edit().putInt("musicQueueClose", v).apply()
    }

    /** Behind Music's album, artist and Now playing pages: the artist's fanart ("fanart"), the cover blurred ("cover"), or nothing ("off"). */
    var musicBackgrounds by mutableStateOf(p.getString("musicBackgrounds", "fanart") ?: "fanart")
        private set

    fun changeMusicBackgrounds(v: String) {
        musicBackgrounds = v
        p.edit().putString("musicBackgrounds", v).apply()
    }

    /** A track picked in Music's Recently played plays its album from there ("album"), or the list from there ("list"). */
    var musicPickPlays by mutableStateOf(p.getString("musicPickPlays", "album") ?: "album")
        private set

    fun changeMusicPickPlays(v: String) {
        musicPickPlays = v
        p.edit().putString("musicPickPlays", v).apply()
    }

    /** Music's Recently played shows the last this many days (0: everything, up to 200 tracks). */
    var musicPlayedDays by mutableIntStateOf(p.getInt("musicPlayedDays", 14))
        private set

    fun changeMusicPlayedDays(v: Int) {
        musicPlayedDays = v
        p.edit().putInt("musicPlayedDays", v).apply()
    }

    /** When the queue reaches its last track, add Jellyfin's Instant Mix from it rather than stopping at the end. */
    var musicKeepPlaying by mutableStateOf(p.getBoolean("musicKeepPlaying", false))
        private set

    fun changeMusicKeepPlaying(v: Boolean) {
        musicKeepPlaying = v
        p.edit().putBoolean("musicKeepPlaying", v).apply()
    }

    /** Home's list tiles (Recording now/next, Needs attention) are one stop each, opened with OK (off: ▼ goes through every line). */
    var homeListsWithOk by mutableStateOf(p.getBoolean("homeListsWithOk", true))
        private set

    fun changeHomeListsWithOk(v: Boolean) {
        homeListsWithOk = v
        p.edit().putBoolean("homeListsWithOk", v).apply()
    }

    /** Home's weather tile also lists today's next calendar events (the weather alone: off). */
    var weatherTileEvents by mutableStateOf(p.getBoolean("weatherTileEvents", true))
        private set

    fun changeWeatherTileEvents(v: Boolean) {
        weatherTileEvents = v
        p.edit().putBoolean("weatherTileEvents", v).apply()
    }

    fun changeEventTimeColours(v: Boolean) {
        eventTimeColours = v
        p.edit().putBoolean("eventTimeColours", v).apply()
    }

    fun changeReminderMinutes(v: Int) {
        reminderMinutes = v
        p.edit().putInt("reminderMinutes", v).apply()
    }

    fun changeCalendarShown(
        c: TvCalendar,
        v: Boolean,
    ) {
        calendarChoices = calendarChoices.filterNot { it.startsWith("${c.id}=") }.toSet() + "${c.id}=${if (v) 1 else 0}"
        p.edit().putStringSet("calendarChoices", calendarChoices).apply()
    }

    // ---- the menu (Settings › Menu) ---------------------------------------------------------

    /** The menu's entries in order, by key ([MENU_DEFAULT]); "libraries" is the libraries' place. */
    var menuOrder by mutableStateOf(normalizeMenu(p.getString("menuOrder", null)))
        private set

    /** Menu entries left out (by key). Home always stays. */
    var hiddenMenu by mutableStateOf(p.getStringSet("hiddenMenu", emptySet())?.toSet() ?: emptySet())
        private set

    /** The libraries' order in the menu (by id); new ones go after these, in the server's order. */
    var libraryOrder by mutableStateOf(p.getString("libraryOrder", "")!!.split(',').filter { it.isNotEmpty() })
        private set

    /** Libraries under one "Libraries" entry that opens and closes, or each listed on its own. */
    var librariesGrouped by mutableStateOf(p.getBoolean("librariesGrouped", true))
        private set

    /** How the Libraries group is when the menu opens: [OPEN], [CLOSED] or [LAST] (as last left). */
    var librariesStart by mutableStateOf(p.getString("librariesStart", LAST) ?: LAST)
        private set

    /** Whether the Libraries group was last left open. */
    var librariesOpen by mutableStateOf(p.getBoolean("librariesOpen", false))
        private set

    /** Settings and Sign out as icons beside JDVR at the top of the menu, or as the last entries. */
    var menuIcons by mutableStateOf(p.getBoolean("menuIcons", true))
        private set

    /** Themes (by id) whose icon strip was turned on, or off, by hand; the rest follow [stripByDefault]. */
    private var stripOn by mutableStateOf(p.getStringSet("stripOn", emptySet())?.toSet() ?: emptySet())
    private var stripOff by mutableStateOf(p.getStringSet("stripOff", emptySet())?.toSet() ?: emptySet())

    /** Channels JDVR starts with its icon strip; every other theme without. */
    private fun stripByDefault() = com.mackandall.jdvr.ui.Jc.Style == com.mackandall.jdvr.ui.UiStyle.Channels

    /** The menu's places as an icon strip down the left of the screens, for the current theme. */
    val iconStrip: Boolean get() = theme in stripOn || (theme !in stripOff && stripByDefault())

    fun changeIconStrip(v: Boolean) {
        stripOn = if (v) stripOn + theme else stripOn - theme
        stripOff = if (v) stripOff - theme else stripOff + theme
        p.edit().putStringSet("stripOn", stripOn).putStringSet("stripOff", stripOff).apply()
    }

    /** Themes (by id) whose strip was set to stay shown, or to hide, by hand; the rest follow [stripByDefault]. */
    private var stripShown by mutableStateOf(p.getStringSet("stripShown", emptySet())?.toSet() ?: emptySet())
    private var stripHides by mutableStateOf(p.getStringSet("stripHides", emptySet())?.toSet() ?: emptySet())

    /**
     * The icon strip hides until ◄ from the screen's left edge brings it out (◄ again opens the
     * menu). Channels JDVR keeps its strip shown, as Channels DVR does; the other themes hide it.
     */
    val iconStripHidden: Boolean get() = iconStrip && (theme in stripHides || (theme !in stripShown && !stripByDefault()))

    /** Settings › Icon strip: [STRIP_HIDDEN], [STRIP_SHOWN] or [STRIP_OFF], for the current theme. */
    val iconStripMode: String get() = if (!iconStrip) STRIP_OFF else if (iconStripHidden) STRIP_HIDDEN else STRIP_SHOWN

    fun changeIconStripMode(mode: String) {
        changeIconStrip(mode != STRIP_OFF)
        if (mode == STRIP_OFF) return
        stripShown = if (mode == STRIP_SHOWN) stripShown + theme else stripShown - theme
        stripHides = if (mode == STRIP_HIDDEN) stripHides + theme else stripHides - theme
        p.edit().putStringSet("stripShown", stripShown).putStringSet("stripHides", stripHides).apply()
    }

    /**
     * How the server's problems reach this TV: [PROBLEMS_POPUP], [PROBLEMS_QUIET] (a count in the
     * menu, a mark on its edge, the Home tile), [PROBLEMS_SILENT] (only on the Problems page), or ""
     * to follow the server's "pop up when the app opens" switch.
     */
    var problemsShow by mutableStateOf(p.getString("problemsShow", "") ?: "")
        private set

    /** In [PROBLEMS_QUIET]: still pop up for a recording that failed outright. */
    var problemsPopupFailed by mutableStateOf(p.getBoolean("problemsPopupFailed", false))
        private set

    fun changeProblemsShow(v: String) {
        problemsShow = v
        p.edit().putString("problemsShow", v).apply()
    }

    fun changeProblemsPopupFailed(v: Boolean) {
        problemsPopupFailed = v
        p.edit().putBoolean("problemsPopupFailed", v).apply()
    }

    /** [problemsShow] with "" resolved by the server's switch. */
    fun problemsMode(serverPopup: Boolean): String = problemsShow.ifEmpty { if (serverPopup) PROBLEMS_POPUP else PROBLEMS_QUIET }

    fun changeMenuOrder(v: List<String>) {
        menuOrder = v
        p.edit().putString("menuOrder", v.joinToString(",")).apply()
    }

    fun toggleMenu(key: String) {
        if (key == "home") return
        hiddenMenu = if (key in hiddenMenu) hiddenMenu - key else hiddenMenu + key
        p.edit().putStringSet("hiddenMenu", hiddenMenu).apply()
    }

    fun changeLibraryOrder(v: List<String>) {
        libraryOrder = v
        p.edit().putString("libraryOrder", v.joinToString(",")).apply()
    }

    fun changeLibrariesGrouped(v: Boolean) {
        librariesGrouped = v
        p.edit().putBoolean("librariesGrouped", v).apply()
    }

    fun changeLibrariesStart(v: String) {
        librariesStart = v
        p.edit().putString("librariesStart", v).apply()
    }

    fun changeLibrariesOpen(v: Boolean) {
        librariesOpen = v
        p.edit().putBoolean("librariesOpen", v).apply()
    }

    /** The menu's icons: a set from ui/MenuIcons.kt ("line", "solid", "tile"), or OFF. */
    var menuIconSet by mutableStateOf(p.getString("menuIconSet", "line") ?: "line")
        private set

    /** How the icons move with focus: OFF, MAGNIFY (the focused one) or WAVE (and its neighbours). */
    var menuIconMotion by mutableStateOf(p.getString("menuIconMotion", MAGNIFY) ?: MAGNIFY)
        private set

    /** How big the focused icon gets: SMALL, MEDIUM or LARGE (never past its row). */
    var menuIconSize by mutableStateOf(p.getString("menuIconSize", MEDIUM) ?: MEDIUM)
        private set

    /** Home's tiles (Settings › Home): ON, OFF, or AUTO (only when there is something to show). */
    var homeTiles by mutableStateOf(parseTiles(p.getString("homeTiles", null)))
        private set

    fun homeTile(key: String): String = homeTiles[key] ?: HOME_PRESETS.getValue(STANDARD).getValue(key)

    fun changeHomeTile(
        key: String,
        v: String,
    ) {
        homeTiles = HOME_TILES.associateWith { homeTile(it) } + (key to v)
        p.edit().putString("homeTiles", homeTiles.entries.joinToString(",") { "${it.key}=${it.value}" }).apply()
    }

    init {
        // 2026-12: the Tuners tile is off by default (Recording now's heading has the count, Home's
        // heading the drive). Turned off once on TVs that had it on; turning it on again sticks.
        if (!p.getBoolean("tunersTileDropped", false)) {
            if (homeTiles["tuners"] == ON) changeHomeTile("tuners", OFF)
            p.edit().putBoolean("tunersTileDropped", true).apply()
        }
    }

    /** Jellyfin: Home's rows follow the web client's Home ([ROWS_WEB]), or JDVR's own ([ROWS_OWN]). */
    var homeRows by mutableStateOf(p.getString("homeRows", ROWS_WEB) ?: ROWS_WEB)
        private set

    fun changeHomeRows(v: String) {
        homeRows = v
        p.edit().putString("homeRows", v).apply()
    }

    /**
     * Following the web: its Home rows turned off here (Settings › Home › Home rows), by section
     * ("media", "resume", "nextup"); libraries' Recently added rows are [homeHiddenLibraries]. My
     * media is off to begin with (the menu has the libraries).
     */
    var homeRowsOff by mutableStateOf(p.getStringSet("homeRowsOff", null)?.toSet() ?: setOf("media"))
        private set

    fun homeRowShown(key: String) = key !in homeRowsOff

    fun changeHomeRow(
        key: String,
        shown: Boolean,
    ) {
        homeRowsOff = if (shown) homeRowsOff - key else homeRowsOff + key
        p.edit().putStringSet("homeRowsOff", homeRowsOff).apply()
    }

    /** New recordings' key: following the web, a switch of its own (off: the Recordings row has them). */
    fun freshKey(nextPvr: Boolean) = if (!nextPvr && homeRows == ROWS_WEB) "freshWeb" else "fresh"

    fun applyHomePreset(name: String) {
        HOME_PRESETS[name]?.forEach { (k, v) -> changeHomeTile(k, v) }
    }

    /** The preset Home matches now, or null (set by hand). */
    fun homePreset(): String? = HOME_PRESETS.entries.firstOrNull { (_, tiles) -> tiles.all { (k, v) -> homeTile(k) == v } }?.key

    private fun parseTiles(v: String?): Map<String, String> =
        v
            .orEmpty()
            .split(',')
            .mapNotNull { it.split('=').takeIf { kv -> kv.size == 2 }?.let { kv -> kv[0] to kv[1] } }
            .toMap()

    fun changeMenuIconSet(v: String) {
        menuIconSet = v
        p.edit().putString("menuIconSet", v).apply()
    }

    fun changeMenuIconMotion(v: String) {
        menuIconMotion = v
        p.edit().putString("menuIconMotion", v).apply()
    }

    fun changeMenuIconSize(v: String) {
        menuIconSize = v
        p.edit().putString("menuIconSize", v).apply()
    }

    fun changeMenuIcons(v: Boolean) {
        menuIcons = v
        p.edit().putBoolean("menuIcons", v).apply()
    }

    /** The standard order, everything shown (libraries too). */
    fun resetMenu() {
        changeMenuOrder(MENU_DEFAULT)
        changeLibraryOrder(emptyList())
        hiddenMenu = emptySet()
        hiddenLibraries = emptySet()
        p
            .edit()
            .putStringSet("hiddenMenu", hiddenMenu)
            .putStringSet("hiddenLibraries", hiddenLibraries)
            .apply()
    }

    fun toggleLibrary(id: String) {
        hiddenLibraries = if (id in hiddenLibraries) hiddenLibraries - id else hiddenLibraries + id
        p.edit().putStringSet("hiddenLibraries", hiddenLibraries).apply()
    }

    fun changeRecordingsFilter(v: String) {
        recordingsFilter = v
        p.edit().putString("recordingsFilter", v).apply()
    }

    fun changeRecordingsView(v: String) {
        recordingsView = v
        p.edit().putString("recordingsView", v).apply()
    }

    fun changeGuideInfo(v: String) {
        guideInfo = v
        p.edit().putString("guideInfo", v).apply()
    }

    fun changeGuideSide(v: String) {
        guideSide = v
        p.edit().putString("guideSide", v).apply()
    }

    fun changeGuidePageRows(v: Int) {
        guidePageRows = v
        p.edit().putInt("guidePageRows", v).apply()
    }

    fun changeGuideBackTop(v: Boolean) {
        guideBackTop = v
        p.edit().putBoolean("guideBackTop", v).apply()
    }

    fun changeGuideFastHold(v: Boolean) {
        guideFastHold = v
        p.edit().putBoolean("guideFastHold", v).apply()
    }

    fun changeGuideOkWatch(v: Boolean) {
        guideOkWatch = v
        p.edit().putBoolean("guideOkWatch", v).apply()
    }

    fun changeGuideKeepPlaying(v: Boolean) {
        guideKeepPlaying = v
        p.edit().putBoolean("guideKeepPlaying", v).apply()
    }

    fun changeGuideSound(v: String) {
        guideSound = v
        p.edit().putString("guideSound", v).apply()
    }

    fun changeGuideBack(v: String) {
        guideBack = v
        p.edit().putString("guideBack", v).apply()
    }

    fun changePipCorner(v: String) {
        pipCorner = v
        p.edit().putString("pipCorner", v).apply()
    }

    fun changePipSize(v: String) {
        pipSize = v
        p.edit().putString("pipSize", v).apply()
    }

    fun changeHoldOkSwap(v: Boolean) {
        holdOkSwap = v
        p.edit().putBoolean("holdOkSwap", v).apply()
    }

    fun changePictureBorder(v: String) {
        pictureBorder = v
        p.edit().putString("pictureBorder", v).apply()
    }

    fun changePlaybackBar(v: String) {
        playbackBar = v
        p.edit().putString("playbackBar", v).apply()
    }

    fun changePanelLayout(v: String) {
        panelLayout = v
        p.edit().putString("panelLayout", v).apply()
    }

    fun changeSeeThrough(v: String) {
        seeThrough = v
        p.edit().putString("seeThrough", v).apply()
    }

    fun changeProgramActions(v: String) {
        programActions = v
        p.edit().putString("programActions", v).apply()
    }

    fun changeCommercialSkip(v: String) {
        commercialSkip = v
        p.edit().putString("commercialSkip", v).apply()
    }

    fun changeIntroSkip(v: String) {
        introSkip = v
        p.edit().putString("introSkip", v).apply()
    }

    /** Holding OK (or Menu) on a poster, card or episode: "off" (as a press), "menu" (quick actions) or "details" (its details page). */
    var holdOk by mutableStateOf(p.getString("holdOk", HOLD_OFF) ?: HOLD_OFF)
        private set

    fun changeHoldOk(v: String) {
        holdOk = v
        p.edit().putString("holdOk", v).apply()
    }

    companion object {
        const val PAUSE_FULL = "full"
        const val PAUSE_SLIM = "slim"
        const val PAUSE_BUTTONS = "buttons"
        private val PAUSE_DISPLAYS = setOf(PAUSE_FULL, PAUSE_SLIM, PAUSE_BUTTONS)

        const val UP_CHANNEL = "channel"
        const val UP_FAVOURITES = "favourites"
        const val UP_NOTHING = "nothing"
        val START_SCREENS = setOf("home", "guide", "livetv", "recorded")
        const val AWAKE_ALWAYS = -1
        const val FAVOURITES_GROUP = "Favourites"
        const val RECENT = "recent"
        const val NONE = "none"
        const val ROWS_STANDARD = "standard"
        const val ROWS_MEDIUM = "medium"
        const val ROWS_COMPACT = "compact"
        val GUIDE_ROWS = listOf(ROWS_STANDARD, ROWS_MEDIUM, ROWS_COMPACT)
        const val CH_BOTH = "both"
        const val CH_NUMBER = "number"
        const val CH_LOGO = "logo"
        val GUIDE_CHANNELS = listOf(CH_BOTH, CH_NUMBER, CH_LOGO)
        const val STRIP_HIDDEN = "hidden"
        const val STRIP_SHOWN = "shown"
        const val STRIP_OFF = "off"

        const val MV_AUTO = "auto"
        const val MV_TV = "tv"
        const val MV_SERVER = "server"
        const val OFF_BORDER = "off"
        const val THIN_BORDER = "thin"
        const val MEDIUM_BORDER = "medium"

        // Home's tiles, row by row, and the presets of Settings › Home.
        val HOME_TILES = listOf("live", "weather", "now", "music", "next", "attention", "tuners", "fresh", "freshWeb", "libraries")

        // Home's rows under the tiles (Jellyfin): the web client's Home sections, or JDVR's own.
        const val ROWS_WEB = "web"
        const val ROWS_OWN = "own"
        const val PROBLEMS_POPUP = "popup"
        const val PROBLEMS_QUIET = "quiet"
        const val PROBLEMS_SILENT = "silent"
        const val CALM = "calm"
        const val STANDARD = "standard"
        const val EVERYTHING = "everything"
        val HOME_PRESETS =
            linkedMapOf(
                CALM to mapOf("live" to "on", "weather" to "off", "now" to "auto", "music" to "auto", "next" to "on", "attention" to "auto", "tuners" to "off", "fresh" to "on", "freshWeb" to "off", "libraries" to "on"),
                STANDARD to mapOf("live" to "on", "weather" to "on", "now" to "auto", "music" to "auto", "next" to "on", "attention" to "auto", "tuners" to "off", "fresh" to "on", "freshWeb" to "off", "libraries" to "on"),
                EVERYTHING to mapOf("live" to "on", "weather" to "on", "now" to "on", "music" to "auto", "next" to "on", "attention" to "on", "tuners" to "on", "fresh" to "on", "freshWeb" to "off", "libraries" to "on"),
            )
        const val MAGNIFY = "magnify"
        const val WAVE = "wave"
        const val SMALL = "small"
        const val MEDIUM = "medium"
        const val LARGE = "large"
        const val HOLD_OFF = "off"
        const val HOLD_MENU = "menu"
        const val HOLD_DETAILS = "details"
        // The guide's widths, in hours (Settings › Guide, ⏪/⏩ and the Hours button in the guide).
        val GUIDE_HOURS = listOf(2, 3, 4, 6, 8)

        // CH+/CH− page sizes; 0 = a screenful.
        val GUIDE_PAGE_ROWS = listOf(0, 5, 10, 15, 20, 25, 50)
        const val RIGHT = "right"
        const val LEFT = "left"
        const val LOWER = "lower"
        const val MUTE = "mute"
        const val STOP = "stop"
        const val FULL = "full"
        const val SIDE = "side"
        const val TOP = "top"
        const val BOTTOM = "bottom"
        const val DOCKED = "docked"
        const val FLOATING = "floating"
        const val CLASSIC = "classic"
        const val LIGHT = "light"
        const val STRONG = "strong"
        const val ASK = "ask"
        const val AUTO = "auto"
        const val OFF = "off"
        const val REMIND_CHOSEN = "chosen"
        const val REMIND_ALL = "all"
        const val ON = "on"
        const val CURRENT = "current"
        const val ARCHIVED = "archived"
        const val ALL = "all"
        const val SHOWS = "shows"
        const val BY_DATE = "date"
        const val BANNER = "banner"
        const val WIDE = "wide"
        const val POSTER = "poster"
        const val MOVES = "moves"
        const val MIDDLE = "middle"
        const val SMOOTH = "smooth"
        const val QUICK = "quick"
        const val NONE_MOTION = "none"
        const val NEWEST = "newest"
        const val AZ = "az"
        const val LIST = "list"
        const val TILES = "tiles"
        const val OPEN = "open"
        const val CLOSED = "closed"
        const val LAST = "last"
        val MENU_DEFAULT = listOf("search", "home", "problems", "guide", "livetv", "recorded", "libraries", "music", "scheduled", "series", "trash")

        /** A saved order, minus keys no longer known, plus new ones at the end. */
        fun normalizeMenu(saved: String?): List<String> {
            val known =
                saved
                    .orEmpty()
                    .split(',')
                    .filter { it in MENU_DEFAULT }
                    .distinct()
            // An entry added in a later version goes after the one it follows by default (Problems
            // under Home), not at the end.
            val result = known.toMutableList()
            MENU_DEFAULT.forEachIndexed { i, k ->
                if (k in result) return@forEachIndexed
                val after = MENU_DEFAULT.take(i).lastOrNull { it in result }
                result.add(if (after == null) 0 else result.indexOf(after) + 1, k)
            }
            return result
        }
    }
}
