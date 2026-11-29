package com.ruskcoder.wavemusic.ui.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ruskcoder.wavemusic.data.WhatsNew
import com.ruskcoder.wavemusic.data.WhatsNewEntry
import com.ruskcoder.wavemusic.ui.components.GlassPanel
import com.ruskcoder.wavemusic.ui.components.IconCircle
import com.ruskcoder.wavemusic.ui.components.Icons
import com.ruskcoder.wavemusic.ui.components.WaveIcon
import com.ruskcoder.wavemusic.ui.nav.LocalApp
import com.ruskcoder.wavemusic.ui.nav.Route
import com.ruskcoder.wavemusic.ui.theme.LocalWaveColors

/** The What's new button for the Options bar, with a dot while there's an entry not yet seen. */
@Composable
fun WhatsNewButton(unread: Boolean, onClick: () -> Unit) {
    val colors = LocalWaveColors.current
    Box {
        IconCircle(Icons.Sparkles, onClick = onClick, tint = colors.content)
        if (unread) {
            Box(
                Modifier
                    .align(Alignment.TopEnd)
                    .offset(x = (-8).dp, y = 8.dp)
                    .size(9.dp)
                    .clip(CircleShape)
                    .background(colors.accent),
            )
        }
    }
}

/** Every release, newest first, each on its own card with a short summary of what changed. */
@Composable
fun WhatsNewScreen(contentPadding: PaddingValues) {
    val app = LocalApp.current
    val colors = LocalWaveColors.current
    val context = LocalContext.current
    val entries = remember { WhatsNew.entries(context) }

    // Opening the list is what clears the dot: everything on it has now been seen.
    LaunchedEffect(entries) {
        val newest = entries.firstOrNull()?.key ?: return@LaunchedEffect
        if (app.player.settings.value.whatsNewSeen != newest) app.player.updateSettings { it.copy(whatsNewSeen = newest) }
    }

    SettingsPage("What's new", contentPadding) {
        if (entries.isEmpty()) {
            Text(
                "Nothing here yet",
                fontSize = 15.sp,
                color = colors.contentDim,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth().padding(vertical = 48.dp),
            )
        }
        entries.forEach { entry ->
            GlassPanel(Modifier.padding(bottom = 12.dp)) {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .clickable { app.open(Route.WhatsNewEntry(entry.key)) }
                        .padding(start = 18.dp, end = 12.dp, top = 16.dp, bottom = 16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        EntryHeader(entry)
                        Text(entry.summary, fontSize = 14.sp, lineHeight = 19.sp, color = colors.contentDim, maxLines = 3, overflow = TextOverflow.Ellipsis)
                    }
                    WaveIcon(Icons.ChevronRight, size = 22.dp, tint = colors.contentDim)
                }
            }
        }
    }
}

/** One release in full: every area, each a group of bullet points. */
@Composable
fun WhatsNewDetailScreen(key: String, contentPadding: PaddingValues) {
    val colors = LocalWaveColors.current
    val context = LocalContext.current
    val entry = remember(key) { WhatsNew.entries(context).find { it.key == key } }

    SettingsPage(entry?.let { "Version ${it.version}" } ?: "What's new", contentPadding) {
        if (entry == null) return@SettingsPage
        Text(
            entry.displayDate,
            fontSize = 16.sp,
            fontWeight = FontWeight.Medium,
            color = colors.contentDim,
            modifier = Modifier.padding(start = 32.dp, end = 32.dp, top = 4.dp, bottom = 16.dp),
        )
        entry.changes.forEach { (area, items) ->
            Group(area) {
                Column(
                    Modifier.padding(horizontal = 18.dp, vertical = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    items.forEach { item ->
                        Row {
                            Text("•", fontSize = 16.sp, color = colors.content, modifier = Modifier.padding(end = 10.dp))
                            Text(item, fontSize = 16.sp, lineHeight = 22.sp, color = colors.content)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun EntryHeader(entry: WhatsNewEntry) {
    val colors = LocalWaveColors.current
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text("Version ${entry.version}", fontSize = 17.sp, fontWeight = FontWeight.SemiBold, color = colors.content, modifier = Modifier.weight(1f))
        Text(entry.displayDate, fontSize = 13.sp, color = colors.contentDim)
    }
}
