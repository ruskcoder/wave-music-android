package dev.wave.music.ui.settings

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.wave.music.data.BackupInfo
import dev.wave.music.data.BackupPart
import dev.wave.music.data.ProviderSetting
import dev.wave.music.ui.components.IconCircle
import dev.wave.music.ui.components.Icons
import dev.wave.music.ui.components.WaveIcon
import dev.wave.music.ui.components.controlTint
import dev.wave.music.ui.menus.DialogButtons
import dev.wave.music.ui.nav.AppController
import dev.wave.music.ui.nav.LocalApp
import dev.wave.music.ui.screens.formatBytes
import dev.wave.music.ui.theme.LocalWaveColors
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

// ---- Lyrics ----------------------------------------------------------------------------------------

/** Which lyrics providers are used, and in what order they're asked. */
@Composable
fun LyricsSettingsScreen(contentPadding: PaddingValues) {
    val app = LocalApp.current
    val colors = LocalWaveColors.current
    val settings by app.player.settings.collectAsStateWithLifecycle()
    val providers = settings.lyricsProviders
    fun setProviders(list: List<ProviderSetting>) = app.player.updateSettings { it.copy(lyricsProviders = list) }

    SettingsPage("Lyrics", contentPadding) {
        Group("Matching") {
            ToggleRow(
                "Prefer synced lyrics",
                settings.preferSyncedLyrics,
                description = "Ask every provider for lyrics that follow the music before settling for plain text.",
            ) { on -> app.player.updateSettings { it.copy(preferSyncedLyrics = on) } }
        }
        Group("Providers") {
            providers.forEachIndexed { i, p ->
                ProviderRow(
                    setting = p,
                    position = i + 1,
                    canMoveUp = i > 0,
                    canMoveDown = i < providers.lastIndex,
                    onMoveUp = { setProviders(providers.toMutableList().apply { add(i - 1, removeAt(i)) }) },
                    onMoveDown = { setProviders(providers.toMutableList().apply { add(i + 1, removeAt(i)) }) },
                    onToggle = { on -> setProviders(providers.map { if (it.provider == p.provider) it.copy(enabled = on) else it }) },
                )
            }
        }
        Text(
            "Providers are asked from the top down. The first with lyrics for the song is used" +
                (if (settings.preferSyncedLyrics) ", unless only plain lyrics turn up and a later one has synced ones." else "."),
            fontSize = 13.sp,
            color = colors.contentDim,
            modifier = Modifier.padding(horizontal = 32.dp),
        )
        if (providers.none { it.enabled }) {
            Spacer(Modifier.height(10.dp))
            Text("All providers are off, so no lyrics will be shown.", fontSize = 13.sp, color = colors.accent, modifier = Modifier.padding(horizontal = 32.dp))
        }
    }
}

@Composable
private fun ProviderRow(
    setting: ProviderSetting,
    position: Int,
    canMoveUp: Boolean,
    canMoveDown: Boolean,
    onMoveUp: () -> Unit,
    onMoveDown: () -> Unit,
    onToggle: (Boolean) -> Unit,
) {
    val colors = LocalWaveColors.current
    Row(
        Modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = 72.dp)
            .clickable { onToggle(!setting.enabled) }
            .padding(start = 20.dp, end = 12.dp, top = 12.dp, bottom = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(36.dp).clip(CircleShape).background(controlTint()), contentAlignment = Alignment.Center) {
            Text("$position", fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = if (setting.enabled) colors.content else colors.contentDim)
        }
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(setting.provider.label, fontSize = 18.sp, fontWeight = FontWeight.Medium, color = if (setting.enabled) colors.content else colors.contentDim)
            Text(setting.provider.detail, fontSize = 14.sp, lineHeight = 18.sp, color = colors.contentDim)
        }
        IconCircle(Icons.ChevronUp, onClick = onMoveUp, enabled = canMoveUp, size = 36.dp, iconSize = 18.dp, tint = colors.content)
        IconCircle(Icons.ChevronDown, onClick = onMoveDown, enabled = canMoveDown, size = 36.dp, iconSize = 18.dp, tint = colors.content)
        Spacer(Modifier.width(6.dp))
        Switch(
            checked = setting.enabled,
            onCheckedChange = onToggle,
            colors = SwitchDefaults.colors(
                checkedTrackColor = colors.accent,
                checkedThumbColor = colors.onAccent,
                checkedBorderColor = colors.accent,
                uncheckedTrackColor = controlTint(),
            ),
        )
    }
}

// ---- Backup and restore ------------------------------------------------------------------------------

/**
 * Backs Wave up to a file of the user's choosing and restores from one. A dialog asks what to
 * include each time: settings, playlists and library, sign-ins, and downloaded songs.
 */
@Composable
fun BackupScreen(contentPadding: PaddingValues) {
    val app = LocalApp.current
    val colors = LocalWaveColors.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val wave = app.wave
    var working by remember { mutableStateOf<String?>(null) }
    var progress by remember { mutableStateOf(0f) }
    val chosen = remember { mutableStateListOf<BackupPart>() }

    val create = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) { uri: Uri? ->
        if (uri == null) return@rememberLauncherForActivityResult
        val parts = chosen.toSet()
        working = "Backing up…"
        progress = 0f
        scope.launch {
            runCatching { wave.backup.export(uri, parts) { p -> progress = p } }
                .onSuccess { app.toast("Backup saved") }
                .onFailure { app.toast("Couldn't save the backup: ${it.message}") }
            working = null
        }
    }

    val open = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            runCatching { wave.backup.inspect(uri) }
                .onSuccess { info ->
                    app.askBackupParts(
                        title = "Restore from backup",
                        message = "Replaces what's on this phone. Wave restarts afterwards.",
                        available = BackupPart.entries.filter { it in info.parts },
                        sizeOf = { if (it == BackupPart.Downloads) formatBytes(info.downloadBytes) else null },
                        confirm = "Restore",
                    ) { parts -> restore(app, context, uri, parts, info, onWorking = { working = it }, onProgress = { progress = it }) }
                }
                .onFailure { app.toast(it.message ?: "Couldn't read that file") }
        }
    }

    SettingsPage("Backup and restore", contentPadding) {
        Group("Back up") {
            SettingsRow(
                "Back up now",
                Icons.Archive,
                description = "Save settings, playlists, sign-ins and downloaded songs to a file you choose.",
                chevron = true,
            ) {
                if (working != null) return@SettingsRow
                val songs = wave.backup.downloadFiles()
                app.askBackupParts(
                    title = "What to back up",
                    message = null,
                    available = BackupPart.entries.filter { it != BackupPart.Downloads || songs.isNotEmpty() },
                    preselected = setOf(BackupPart.Settings, BackupPart.Library),
                    sizeOf = { if (it == BackupPart.Downloads) formatBytes(songs.sumOf { f -> f.length() }) else null },
                    confirm = "Choose file",
                ) { parts ->
                    chosen.clear()
                    chosen.addAll(parts)
                    create.launch("wave-backup-${SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())}.zip")
                }
            }
        }
        Group("Restore") {
            SettingsRow(
                "Restore from a backup",
                Icons.ArchiveRestore,
                description = "Pick a Wave backup file, then choose what to bring back.",
                chevron = true,
            ) {
                if (working == null) open.launch(arrayOf("application/zip", "application/octet-stream", "application/x-zip-compressed"))
            }
        }
        working?.let { label ->
            Column(Modifier.fillMaxWidth().padding(horizontal = 32.dp)) {
                Text(label, fontSize = 14.sp, fontWeight = FontWeight.Medium, color = colors.content)
                Spacer(Modifier.height(8.dp))
                LinearProgressIndicator(
                    progress = { progress },
                    modifier = Modifier.fillMaxWidth().clip(CircleShape),
                    color = colors.accent,
                    trackColor = controlTint(),
                )
            }
        }
    }
}

private fun restore(
    app: AppController,
    context: Context,
    uri: Uri,
    parts: Set<BackupPart>,
    info: BackupInfo,
    onWorking: (String?) -> Unit,
    onProgress: (Float) -> Unit,
) {
    onWorking("Restoring…")
    onProgress(0f)
    // Nothing may be reading the files being replaced.
    app.player.stop()
    app.scope.launch {
        runCatching { app.wave.backup.restore(uri, parts, info.downloadBytes, onProgress) }
            .onSuccess {
                app.toast("Restored. Restarting Wave…")
                kotlinx.coroutines.delay(900)
                restartApp(context)
            }
            .onFailure {
                onWorking(null)
                app.toast("Couldn't restore: ${it.message}")
            }
    }
}

/** Starts Wave afresh, so every part of it reads the restored data. */
private fun restartApp(context: Context) {
    val launch = context.packageManager.getLaunchIntentForPackage(context.packageName) ?: return
    context.startActivity(Intent.makeRestartActivityTask(launch.component))
    Runtime.getRuntime().exit(0)
}

/** A dialog of checkboxes, one per backup part, then [onConfirm] with the ones picked. */
private fun AppController.askBackupParts(
    title: String,
    message: String?,
    available: List<BackupPart>,
    preselected: Set<BackupPart> = available.toSet(),
    sizeOf: (BackupPart) -> String?,
    confirm: String,
    onConfirm: (Set<BackupPart>) -> Unit,
) {
    val picked = mutableStateListOf<BackupPart>().apply { addAll(available.filter { it in preselected }) }
    menus.showDialog {
        val colors = LocalWaveColors.current
        Text(title, fontSize = 20.sp, fontWeight = FontWeight.Bold, color = colors.content)
        if (message != null) {
            Spacer(Modifier.height(6.dp))
            Text(message, fontSize = 14.sp, color = colors.contentDim)
        }
        Spacer(Modifier.height(8.dp))
        available.forEach { part ->
            val checked = part in picked
            Row(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .clickable { if (checked) picked.remove(part) else picked.add(part) }
                    .padding(vertical = 8.dp, horizontal = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    Modifier.size(24.dp).clip(CircleShape).background(if (checked) colors.accent else controlTint()),
                    contentAlignment = Alignment.Center,
                ) {
                    if (checked) WaveIcon(Icons.Check, size = 15.dp, tint = colors.onAccent)
                }
                Spacer(Modifier.width(14.dp))
                Text(part.label, fontSize = 16.sp, fontWeight = FontWeight.Medium, color = colors.content, modifier = Modifier.weight(1f))
                sizeOf(part)?.let { Text(it, fontSize = 13.sp, color = colors.contentDim) }
            }
        }
        if (available.isEmpty()) Text("This backup is empty.", fontSize = 14.sp, color = colors.contentDim)
        DialogButtons(confirm, picked.isNotEmpty(), onCancel = menus::dismissDialog, onConfirm = {
            menus.dismissDialog()
            onConfirm(picked.toSet())
        })
    }
}
