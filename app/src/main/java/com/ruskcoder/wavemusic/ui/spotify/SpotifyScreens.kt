package com.ruskcoder.wavemusic.ui.spotify

import android.annotation.SuppressLint
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.webkit.CookieManager
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.ruskcoder.wavemusic.data.spotify.SpotifyAccount
import com.ruskcoder.wavemusic.data.spotify.SpotifyPage
import com.ruskcoder.wavemusic.data.spotify.SpotifyShelf
import com.ruskcoder.wavemusic.data.spotify.SpotifyTrack
import com.ruskcoder.wavemusic.ui.components.EmptyState
import com.ruskcoder.wavemusic.ui.components.ErrorState
import com.ruskcoder.wavemusic.ui.components.FrostedPage
import com.ruskcoder.wavemusic.ui.components.Icons
import com.ruskcoder.wavemusic.ui.components.ItemCard
import com.ruskcoder.wavemusic.ui.components.ItemRow
import com.ruskcoder.wavemusic.ui.components.LoadingState
import com.ruskcoder.wavemusic.ui.components.LocalNowPlaying
import com.ruskcoder.wavemusic.ui.components.SectionHeader
import com.ruskcoder.wavemusic.ui.components.SkeletonList
import com.ruskcoder.wavemusic.ui.components.SongRow
import com.ruskcoder.wavemusic.ui.menus.ExtraAction
import com.ruskcoder.wavemusic.ui.menus.askText
import com.ruskcoder.wavemusic.ui.menus.confirm
import com.ruskcoder.wavemusic.ui.menus.openItem
import com.ruskcoder.wavemusic.ui.menus.showItemMenu
import com.ruskcoder.wavemusic.ui.nav.AppController
import com.ruskcoder.wavemusic.ui.nav.Load
import com.ruskcoder.wavemusic.ui.nav.LocalApp
import com.ruskcoder.wavemusic.ui.nav.LocalNavEntry
import com.ruskcoder.wavemusic.ui.nav.Retry
import com.ruskcoder.wavemusic.ui.nav.Route
import com.ruskcoder.wavemusic.ui.nav.rememberLoad
import com.ruskcoder.wavemusic.ui.screens.BindBar
import com.ruskcoder.wavemusic.ui.screens.HeaderActions
import com.ruskcoder.wavemusic.ui.screens.ImmersiveHeader
import com.ruskcoder.wavemusic.ui.screens.matchesQuery
import com.ruskcoder.wavemusic.ui.screens.pageSearchScroll
import com.ruskcoder.wavemusic.ui.screens.rememberPageSearch
import com.ruskcoder.wavemusic.ui.screens.rememberPageSearchScroll
import com.ruskcoder.wavemusic.ui.screens.searchFill
import com.ruskcoder.wavemusic.ui.settings.Group
import com.ruskcoder.wavemusic.ui.settings.SettingsPage
import com.ruskcoder.wavemusic.ui.settings.SettingsRow
import com.ruskcoder.wavemusic.ui.settings.ToggleRow
import com.ruskcoder.wavemusic.ui.theme.LocalWaveColors
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.distinctUntilChanged

/** Results from Spotify's search, as rows in the Search tab. */
@Composable
fun rememberSpotifySearch(query: String): LazyListScope.() -> Unit {
    val app = LocalApp.current
    val retry = remember { Retry() }
    val load = rememberLoad("spotify" to query, retry) { app.wave.spotify.api.search(query) }
    val matched by app.wave.spotify.matched.collectAsState()
    val now = LocalNowPlaying.current
    return {
        when (load) {
            Load.Loading -> item(key = "sp-loading") { LoadingState() }
            is Load.Failed -> item(key = "sp-error") { ErrorState(load.message, retry::retry) }
            is Load.Ready -> {
                val r = load.value
                if (r.tracks.isEmpty() && r.playlists.isEmpty() && r.albums.isEmpty()) item(key = "sp-none") { EmptyState("No results for \"$query\"") }
                items(r.tracks, key = { "sp-${it.uri}" }) { t ->
                    SongRow(
                        remember(t) { t.asRow() },
                        onClick = { app.playSpotify(r.tracks, r.tracks.indexOf(t), "Search: $query") },
                        onMore = { app.showSpotifyTrackMenu(t) },
                        onPlayNext = { app.spotifyPlayNext(t) },
                        onAddToQueue = { app.spotifyAddToQueue(t) },
                        current = now.videoId != null && (matched[t.id] == now.videoId || now.videoId == t.uri),
                    )
                }
                if (r.albums.isNotEmpty()) item(key = "sp-albums") { SectionHeader("Albums") }
                items(r.albums, key = { "sp-${it.uri}" }) { a ->
                    val item = a.asItem()
                    ItemRow(item, onClick = { app.openItem(item) }, onMore = { app.showItemMenu(item) })
                }
                if (r.playlists.isNotEmpty()) item(key = "sp-playlists") { SectionHeader("Playlists") }
                items(r.playlists, key = { "sp-${it.uri}" }) { p ->
                    val item = p.asItem()
                    ItemRow(item, onClick = { app.openItem(item) }, onMore = { app.showItemMenu(item) })
                }
            }
        }
    }
}

/** Spotify's home rows as last loaded, kept across tab switches. */
private object SpotifyHomeCache {
    var user: String? = null
    var shelves: List<SpotifyShelf> = emptyList()
}

/**
 * Spotify's home rows (made for you, jump back in) while [enabled]: the rows saved on the phone
 * show at once, then the fresh ones. Loading until there are rows; Failed if none could be had.
 */
@Composable
fun rememberSpotifyHome(enabled: Boolean, refresh: Int): Load<List<SpotifyShelf>> {
    val app = LocalApp.current
    val account by app.wave.spotify.account.state.collectAsState()
    val user = account.profile?.username?.takeIf { enabled && !account.expired }
    var shelves by remember(user) { mutableStateOf(if (user != null && SpotifyHomeCache.user == user) SpotifyHomeCache.shelves else user?.let { app.wave.spotify.api.savedHome() }.orEmpty()) }
    var failed by remember(user) { mutableStateOf<String?>(null) }
    var fetching by remember(user) { mutableStateOf(false) }
    LaunchedEffect(user, refresh) {
        if (user == null || (refresh == 0 && SpotifyHomeCache.user == user)) return@LaunchedEffect
        failed = null
        fetching = true
        try {
            shelves = app.wave.spotify.api.home()
            SpotifyHomeCache.user = user
            SpotifyHomeCache.shelves = shelves
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            android.util.Log.w("WaveSpotify", "Home rows didn't load", e)
            failed = "Couldn't load Spotify's recommendations"
        } finally {
            fetching = false
        }
    }
    val error = failed
    return when {
        shelves.isNotEmpty() -> Load.Ready(shelves, refreshing = fetching)
        error != null -> Load.Failed(error)
        account.expired -> Load.Failed("Sign in to Spotify again")
        else -> Load.Loading
    }
}

fun LazyListScope.spotifyShelves(shelves: List<SpotifyShelf>, app: AppController) = shelves.forEachIndexed { i, shelf ->
    item(key = "sp-h$i") { SectionHeader(shelf.title, strapline = "Spotify") }
    item(key = "sp-r$i") {
        val cards = remember(shelf) { shelf.playlists.map { it.asItem() } + shelf.albums.map { it.asItem() } }
        LazyRow(contentPadding = PaddingValues(horizontal = 14.dp), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
            items(cards, key = { it.key }) { c -> ItemCard(c, onClick = { app.openItem(c) }, onLongClick = { app.showItemMenu(c) }) }
        }
    }
}

@Composable
fun SpotifySettingsScreen(contentPadding: PaddingValues) {
    val app = LocalApp.current
    val context = LocalContext.current
    val spotify = app.wave.spotify
    val account by spotify.account.state.collectAsState()
    val state by spotify.state.collectAsState()
    SettingsPage("Spotify", contentPadding) {
        Group("Account") {
            if (account.signedIn) {
                SettingsRow(account.profile?.name ?: "Signed in", Icons.User)
                if (account.expired) SettingsRow("Sign in again", Icons.LogIn, chevron = true) { app.open(Route.SpotifyLogin) }
                SettingsRow("Sign out of Spotify", Icons.LogOut, destructive = true) {
                    spotify.signOut()
                    app.toast("Signed out of Spotify")
                }
            } else {
                SettingsRow("Sign in to Spotify", Icons.LogIn, chevron = true) { app.open(Route.SpotifyLogin) }
            }
        }
        if (account.signedIn) {
            Group("Sync") {
                ToggleRow("Like songs on Spotify too", account.syncLikes, icon = Icons.Heart) { spotify.account.setSyncLikes(it) }
                val settings by app.player.settings.collectAsState()
                ToggleRow("Liked songs auto playlist", settings.showSpotifyLiked, icon = Icons.Heart) { on -> app.player.updateSettings { it.copy(showSpotifyLiked = on) } }
                SettingsRow(if (state.syncing) "Refreshing…" else "Refresh library", Icons.Refresh) { app.spotifyTask("Couldn't refresh") { spotify.refresh() } }
            }
            Group("Blend") {
                SettingsRow("Create an invitation", Icons.UserPlus) {
                    app.confirm("Create a Blend invitation?", "Anyone with the link can join a Blend with you. Spotify has no way to cancel the link.", "Create", destructive = false) {
                        app.spotifyTask("Couldn't create the invitation") {
                            val invite = spotify.api.createBlend()
                            shareLink(context, if (invite.startsWith("http")) invite else "https://open.spotify.com/blend/taste-match/$invite")
                        }
                    }
                }
                SettingsRow("Join with a link", Icons.Users) {
                    app.askText("Blend invitation link", confirm = "Next") { link ->
                        val id = Regex("""taste-match/([\w-]+)""").find(link)?.groupValues?.get(1)
                        if (id == null) app.toast("Paste a link like open.spotify.com/blend/taste-match/…") else app.spotifyTask("Couldn't open the invitation") { app.openBlend(id) }
                    }
                }
            }
        }
        state.error?.let {
            Text(it, fontSize = 13.sp, color = LocalWaveColors.current.contentDim, modifier = Modifier.padding(start = 32.dp, end = 32.dp, bottom = 12.dp))
        }
        Text(
            "Spotify has no official way to do this, so Wave signs in as you, like its web player. Spotify's terms don't allow it, so use it at your own risk. Songs play from YouTube, and nothing played in Wave is reported to Spotify.",
            fontSize = 13.sp,
            color = LocalWaveColors.current.contentDim,
            modifier = Modifier.padding(horizontal = 32.dp),
        )
    }
}

private suspend fun AppController.openBlend(id: String) {
    val spotify = wave.spotify
    val invite = spotify.api.blendInvite(id)
    val existing = invite.playlistUri
    when {
        invite.canJoin -> confirm(invite.title, invite.subtitle ?: "Join this Blend? A playlist mixing your tastes is added to your library.", "Join", destructive = false) {
            spotifyTask("Couldn't join the Blend") {
                val uri = spotify.api.joinBlend(id)
                toast("Joined the Blend")
                spotify.refresh()
                if (uri != null) open(Route.SpotifyPlaylist(uri, "Blend", null))
            }
        }
        existing != null -> open(Route.SpotifyPlaylist(existing, invite.title, null))
        else -> toast("This invitation can't be joined")
    }
}

/** Spotify's own sign-in page; the web session it leaves is kept. The password never passes through Wave. */
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun SpotifyLoginScreen(contentPadding: PaddingValues) {
    val app = LocalApp.current
    val colors = LocalWaveColors.current
    var loading by remember { mutableStateOf(true) }
    var done by remember { mutableStateOf(false) }
    val entry = LocalNavEntry.current
    androidx.compose.runtime.SideEffect {
        entry?.title = "Sign in to Spotify"
        entry?.barSolid = 1f
    }
    FrostedPage {
        AndroidView(
            factory = { context ->
                // A dead session would be taken for a new sign-in.
                app.wave.spotify.clearCookies()
                WebView(context).apply {
                    layoutParams = android.view.ViewGroup.LayoutParams(android.view.ViewGroup.LayoutParams.MATCH_PARENT, android.view.ViewGroup.LayoutParams.MATCH_PARENT)
                    setBackgroundColor(colors.background.toArgb())
                    settings.javaScriptEnabled = true
                    settings.domStorageEnabled = true
                    CookieManager.getInstance().setAcceptCookie(true)
                    CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)
                    fun check() {
                        val cookie = CookieManager.getInstance().getCookie("https://open.spotify.com")
                        if (done || !SpotifyAccount.hasSession(cookie)) return
                        done = true
                        app.navigator.pop()
                        app.spotifyTask("Signed in, but Spotify didn't respond") { app.toast("Signed in as ${app.wave.spotify.signIn(cookie!!).name}") }
                    }
                    webViewClient = object : WebViewClient() {
                        override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
                            loading = true
                            check()
                        }

                        override fun onPageFinished(view: WebView?, url: String?) {
                            loading = false
                            check()
                        }

                        override fun doUpdateVisitedHistory(view: WebView?, url: String?, isReload: Boolean) = check()

                        // Links into the Spotify app would leave the sign-in.
                        override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest) = request.url.scheme != "https"
                    }
                    loadUrl("https://accounts.spotify.com/login?continue=" + Uri.encode("https://open.spotify.com/"))
                }
            },
            modifier = Modifier.fillMaxSize().padding(top = contentPadding.calculateTopPadding()),
        )
        if (loading) {
            Box(Modifier.fillMaxSize().padding(top = contentPadding.calculateTopPadding()), contentAlignment = Alignment.TopCenter) {
                LinearProgressIndicator(color = colors.accent)
            }
        }
    }
}

@Composable
fun ScrobblingScreen(contentPadding: PaddingValues) {
    val app = LocalApp.current
    val context = LocalContext.current
    val scrobbler = app.wave.scrobbler
    val state by scrobbler.state.collectAsState()
    SettingsPage("Scrobbling", contentPadding) {
        Group("ListenBrainz") {
            if (state.listenBrainzUser != null) {
                SettingsRow(state.listenBrainzUser!!, Icons.User)
                SettingsRow("Disconnect", Icons.LogOut, destructive = true) { scrobbler.disconnectListenBrainz() }
            } else {
                SettingsRow("Connect", Icons.LogIn, chevron = true) {
                    app.askText("ListenBrainz user token", confirm = "Connect") { token ->
                        app.spotifyTask("Couldn't connect") { app.toast("Connected as ${scrobbler.connectListenBrainz(token)}") }
                    }
                }
            }
        }
        Group("Last.fm") {
            if (state.lastFmUser != null) {
                SettingsRow(state.lastFmUser!!, Icons.User)
                SettingsRow("Disconnect", Icons.LogOut, destructive = true) { scrobbler.disconnectLastFm() }
            } else {
                SettingsRow(if (state.lastFmKey.isEmpty()) "API key" else "API key added", Icons.Code, chevron = true) {
                    app.askText("Last.fm API key", state.lastFmKey) { scrobbler.setLastFmApp(it, state.lastFmSecret) }
                }
                SettingsRow(if (state.lastFmSecret.isEmpty()) "Shared secret" else "Shared secret added", Icons.Lock, chevron = true) {
                    app.askText("Last.fm shared secret", state.lastFmSecret) { scrobbler.setLastFmApp(state.lastFmKey, it) }
                }
                SettingsRow("Connect", Icons.LogIn, chevron = true) {
                    app.spotifyTask("Couldn't connect") {
                        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(scrobbler.startLastFm())).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                    }
                }
                if (state.lastFmPending) {
                    SettingsRow("I've allowed it", Icons.CircleCheck) {
                        app.spotifyTask("Couldn't connect") { app.toast("Connected as ${scrobbler.finishLastFm()}") }
                    }
                }
            }
        }
        Text(
            "Songs count once you've heard half of them, or four minutes. Your ListenBrainz token is on its settings page; a Last.fm API key is free at last.fm/api.",
            fontSize = 13.sp,
            color = LocalWaveColors.current.contentDim,
            modifier = Modifier.padding(horizontal = 32.dp),
        )
    }
}
