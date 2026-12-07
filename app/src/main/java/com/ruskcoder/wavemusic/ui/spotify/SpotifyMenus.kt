package com.ruskcoder.wavemusic.ui.spotify

import android.content.Context
import android.content.Intent
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ruskcoder.wavemusic.data.Song
import com.ruskcoder.wavemusic.data.spotify.LIKED_URI
import com.ruskcoder.wavemusic.data.spotify.SpotifyMatch
import com.ruskcoder.wavemusic.data.spotify.SpotifyPlaylist
import com.ruskcoder.wavemusic.data.spotify.SpotifyTrack
import com.ruskcoder.wavemusic.ui.components.Artwork
import com.ruskcoder.wavemusic.ui.components.EmptyState
import com.ruskcoder.wavemusic.ui.components.Icons
import com.ruskcoder.wavemusic.ui.components.LoadingState
import com.ruskcoder.wavemusic.ui.components.artUrl
import com.ruskcoder.wavemusic.ui.menus.DialogButtons
import com.ruskcoder.wavemusic.ui.menus.ExtraAction
import com.ruskcoder.wavemusic.ui.menus.MenuHeader
import com.ruskcoder.wavemusic.ui.menus.MenuLabel
import com.ruskcoder.wavemusic.ui.menus.MenuRow
import com.ruskcoder.wavemusic.ui.menus.askText
import com.ruskcoder.wavemusic.ui.menus.confirm
import com.ruskcoder.wavemusic.ui.menus.showAddToPlaylist
import com.ruskcoder.wavemusic.ui.nav.AppController
import com.ruskcoder.wavemusic.ui.nav.Route
import com.ruskcoder.wavemusic.ui.theme.LocalWaveColors
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.launch
import java.io.IOException

fun isSpotify(id: String) = id.startsWith("spotify:")

fun spotifyLink(uri: String) =
    if (uri == LIKED_URI) "https://open.spotify.com/collection/tracks" else "https://open.spotify.com/" + uri.removePrefix("spotify:").replace(':', '/')

internal fun shareLink(context: Context, url: String) {
    val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, url)
    context.startActivity(Intent.createChooser(send, "Share").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
}

/** Runs [action], saying why when it fails. */
internal fun AppController.spotifyTask(failed: String, action: suspend () -> Unit) {
    scope.launch {
        try {
            action()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            toast(if (e is IOException && e.message != null) e.message!! else failed)
        }
    }
}

/** Plays Spotify's own radio for a song or playlist. */
fun AppController.spotifyRadio(seed: String, name: String) = spotifyTask("Couldn't start the radio") {
    val spotify = wave.spotify
    val radio = spotify.api.radio(seed)
    val page = spotify.api.page(radio)
    if (page.tracks.isEmpty()) toast("The radio is empty") else playSpotify(page.tracks, 0, name, radio, page.nextOffset)
}

fun AppController.playSpotify(tracks: List<SpotifyTrack>, index: Int, name: String, uri: String? = null, next: Int? = null) {
    if (tracks.isNotEmpty()) wave.spotify.play(tracks, index.coerceIn(tracks.indices), name, uri, next, ::toast)
}

/** Finds [track] on YouTube, then runs [action] with it. */
private fun AppController.withMatch(track: SpotifyTrack, action: (Song) -> Unit) = spotifyTask("Couldn't look up \"${track.title}\"") {
    val song = wave.spotify.youtubeFor(track)
    if (song != null) action(song) else chooseMatch(track)
}

/** Plays [track]'s YouTube match next. */
fun AppController.spotifyPlayNext(track: SpotifyTrack) = withMatch(track) { playNext(listOf(it)) }

/** Adds [track]'s YouTube match to the end of the queue. */
fun AppController.spotifyAddToQueue(track: SpotifyTrack) = withMatch(track) { addToQueue(listOf(it)) }

fun AppController.showSpotifyTrackMenu(track: SpotifyTrack, extras: List<ExtraAction> = emptyList()) {
    menus.show {
        val context = LocalContext.current
        MenuHeader(track.art, track.title, listOfNotNull(track.artists.joinToString(", "), track.album).filter { it.isNotBlank() }.joinToString(" • "))
        MenuRow(Icons.Heart, "Like") { menus.dismiss(); withMatch(track) { like(it, track.id) } }
        MenuRow(Icons.ListPlus, "Add to playlist") { menus.dismiss(); withMatch(track) { showAddToPlaylist(listOf(it), mapOf(it.videoId to track.id)) } }
        MenuRow(Icons.Radio, "Start radio") { menus.dismiss(); spotifyRadio(track.uri, "${track.title} radio") }
        MenuRow(Icons.ListStart, "Play next") { menus.dismiss(); spotifyPlayNext(track) }
        MenuRow(Icons.ListEnd, "Add to queue") { menus.dismiss(); spotifyAddToQueue(track) }
        MenuRow(Icons.Download, "Download") { menus.dismiss(); withMatch(track) { wave.downloads.download(listOf(it)); toast("Downloading") } }
        MenuRow(Icons.Search, "Choose match") { menus.dismiss(); chooseMatch(track) }
        MenuRow(Icons.Share, "Share") { menus.dismiss(); shareLink(context, spotifyLink(track.uri)) }
        extras.forEach { e -> MenuRow(e.icon, e.label, destructive = e.destructive) { menus.dismiss(); e.onClick() } }
    }
}

/** The YouTube songs [track] could be, for picking the right one by hand. */
fun AppController.chooseMatch(track: SpotifyTrack) {
    menus.show {
        var choices by remember { mutableStateOf<Result<List<Song>>?>(null) }
        LaunchedEffect(track.id) {
            choices = try {
                Result.success(wave.spotify.youtubeChoices(track).map { it.first }.take(12))
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Result.failure(e)
            }
        }
        MenuLabel("Which YouTube song is \"${track.title}\"?")
        val found = choices
        when {
            found == null -> LoadingState()
            found.isFailure -> EmptyState("Couldn't search YouTube Music")
            found.getOrThrow().isEmpty() -> EmptyState("Nothing found")
            else -> found.getOrThrow().forEach { s ->
                ChoiceRow(s.artUrl(), s.title, "${s.artist} • ${length(s.durationSec)}") {
                    menus.dismiss()
                    spotifyTask("Couldn't save the match") {
                        wave.spotify.choose(track.id, s)
                        toast("Matched to \"${s.title}\"")
                    }
                }
            }
        }
    }
}

private fun length(sec: Int) = if (sec <= 0) "?" else "%d:%02d".format(sec / 60, sec % 60)

@Composable
private fun ChoiceRow(art: String?, title: String, subtitle: String, onClick: () -> Unit) {
    val colors = LocalWaveColors.current
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable(onClick = onClick).padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Artwork(art, Modifier.size(44.dp), RoundedCornerShape(8.dp))
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(title, fontSize = 15.sp, fontWeight = FontWeight.Medium, color = colors.content, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(subtitle, fontSize = 12.sp, color = colors.contentDim, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

/**
 * Asks which Spotify song [match] is, before anything is written to the account. Null when the
 * user leaves it out.
 */
suspend fun AppController.askSpotify(match: SpotifyMatch): String? {
    val answer = CompletableDeferred<SpotifyTrack?>()
    menus.showDialog {
        // Keyed: the dialog before this one must not be taken for it.
        key(answer) {
            DisposableEffect(Unit) { onDispose { answer.complete(null) } }
            val colors = LocalWaveColors.current
            Text("Which Spotify song is this?", fontSize = 20.sp, fontWeight = FontWeight.Bold, color = colors.content)
            Spacer(Modifier.height(6.dp))
            Text("${match.song.title} • ${match.song.artist} • ${length(match.song.durationSec)}", fontSize = 14.sp, color = colors.contentDim)
            Spacer(Modifier.height(10.dp))
            Column(Modifier.heightIn(max = 320.dp).verticalScroll(rememberScrollState())) {
                match.candidates.take(8).forEach { t ->
                    ChoiceRow(t.art, t.title, "${t.artists.joinToString(", ")} • ${length((t.durationMs / 1000).toInt())}") {
                        answer.complete(t)
                        menus.dismissDialog()
                    }
                }
            }
            DialogButtons("None of these", true, onCancel = menus::dismissDialog, onConfirm = menus::dismissDialog)
        }
    }
    val picked = answer.await() ?: return null
    wave.spotify.choose(picked.id, match.song)
    return picked.id
}

/** Mirrors a like to Spotify, asking when the song isn't certain there. */
internal fun AppController.mirrorLike(song: Song, liked: Boolean, track: String?) = spotifyTask("Couldn't update the like on Spotify") {
    wave.spotify.mirrorLike(song, liked, track)?.let { match ->
        askSpotify(match)?.let { wave.spotify.mirrorLike(song, true, it) }
    }
}

/** The menu for a Spotify playlist, album or Liked Songs. */
fun AppController.showSpotifyMenu(uri: String, title: String, subtitle: String, art: String?) {
    val playlist: SpotifyPlaylist? = wave.spotify.state.value.playlists.firstOrNull { it.uri == uri }
    fun withAll(action: suspend (List<SpotifyTrack>) -> Unit) = spotifyTask("Couldn't load $title") {
        val all = wave.spotify.allTracks(uri)
        if (all.isEmpty()) toast("$title is empty") else action(all)
    }
    fun withSongs(action: (List<Pair<Song, SpotifyTrack>>) -> Unit) = withAll { tracks ->
        if (tracks.size > 10) toast("Matching ${tracks.size} songs…")
        val matched = wave.spotify.youtubeForAll(tracks)
        if (matched.isEmpty()) toast("No YouTube matches found") else {
            if (matched.size < tracks.size) toast("${tracks.size - matched.size} songs have no match")
            action(matched)
        }
    }
    menus.show {
        val context = LocalContext.current
        MenuHeader(art, title, subtitle)
        MenuRow(Icons.PlayFilled, "Play") { menus.dismiss(); withAll { playSpotify(it, 0, title) } }
        MenuRow(Icons.Shuffle, "Shuffle") { menus.dismiss(); withAll { playSpotify(it.shuffled(), 0, title) } }
        MenuRow(Icons.ListEnd, "Add to queue") { menus.dismiss(); withSongs { l -> addToQueue(l.map { it.first }) } }
        MenuRow(Icons.Download, "Download") {
            menus.dismiss()
            withSongs { l ->
                wave.downloads.download(l.map { it.first })
                toast("Downloading ${l.size} songs")
            }
        }
        MenuRow(Icons.ListPlus, "Copy to playlist") {
            menus.dismiss()
            withSongs { l -> showAddToPlaylist(l.map { it.first }, l.associate { it.first.videoId to it.second.id }) }
        }
        if (playlist?.owned == true) {
            MenuRow(Icons.SquarePen, "Rename") {
                menus.dismiss()
                askText("Rename playlist", playlist.name) { name -> spotifyTask("Couldn't rename") { wave.spotify.rename(uri, name) } }
            }
        }
        if (playlist != null) {
            val label = if (playlist.owned) "Delete" else "Remove from library"
            MenuRow(Icons.Trash, label, destructive = true) {
                menus.dismiss()
                confirm("$label?", "\"${playlist.name}\" will be taken out of your Spotify library.", if (playlist.owned) "Delete" else "Remove") {
                    spotifyTask("Couldn't remove it") {
                        wave.spotify.remove(uri)
                        if ((navigator.top?.route as? Route.SpotifyPlaylist)?.uri == uri) navigator.pop()
                    }
                }
            }
        }
        // Your own playlists can also invite people to add songs.
        com.ruskcoder.wavemusic.ui.menus.ShareRow(
            onShare = { shareLink(context, spotifyLink(uri)) },
            onInvite = if (playlist != null && playlist.owned && !playlist.isBlend) ({
                spotifyTask("Couldn't make an invite link") { shareLink(context, wave.spotify.api.inviteLink(uri)) }
            }) else null,
        )
    }
}
