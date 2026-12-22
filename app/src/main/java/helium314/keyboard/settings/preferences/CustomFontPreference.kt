// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.settings.preferences

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.graphics.Typeface
import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.core.content.edit
import helium314.keyboard.keyboard.KeyboardSwitcher
import helium314.keyboard.keyboard.KeyboardTypeface
import helium314.keyboard.latin.R
import helium314.keyboard.latin.common.FileUtils
import helium314.keyboard.latin.utils.DeviceProtectedUtils
import helium314.keyboard.latin.utils.prefs
import helium314.keyboard.settings.Setting
import helium314.keyboard.settings.dialogs.ConfirmationDialog
import helium314.keyboard.settings.dialogs.InfoDialog
import java.io.File

@Composable
fun CustomFontPreference(
    setting: Setting,
    fontFile: File,
    title: Int,
    namePrefKey: String? = null,
    isEmojiFont: Boolean = false,
) {
    val ctx = LocalContext.current
    val prefs = ctx.prefs()
    var showDialog by rememberSaveable { mutableStateOf(false) }
    var showErrorDialog by rememberSaveable { mutableStateOf(false) }
    var revision by remember { mutableIntStateOf(0) }

    val hasFont = remember(revision, fontFile) { fontFile.exists() && fontFile.length() > 0L }
    val storedName = remember(revision, namePrefKey) {
        namePrefKey?.let { prefs.getString(it, null) }?.takeIf { it.isNotBlank() }
    }
    val description = when {
        !hasFont -> stringResource(R.string.custom_font_default)
        storedName != null -> storedName
        else -> stringResource(R.string.custom_font_loaded)
    }

    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        if (it.resultCode != Activity.RESULT_OK) return@rememberLauncherForActivityResult
        val uri = it.data?.data ?: return@rememberLauncherForActivityResult
        val tempFile = File(DeviceProtectedUtils.getFilesDir(ctx), "temp_file")
        val loaded = try {
            FileUtils.copyContentUriToNewFile(uri, ctx, tempFile)
            if (!tempFile.exists() || tempFile.length() == 0L) {
                false
            } else {
                // Verify Android can parse the font before replacing the existing file.
                Typeface.createFromFile(tempFile)
                val moved = tempFile.renameTo(fontFile) || (fontFile.delete() && tempFile.renameTo(fontFile))
                if (moved) {
                    if (namePrefKey != null) {
                        val displayName = queryDisplayName(ctx, uri)
                        prefs.edit {
                            if (displayName != null) putString(namePrefKey, displayName)
                            else remove(namePrefKey)
                        }
                    }
                    KeyboardTypeface.clearCache()
                    KeyboardSwitcher.getInstance().setThemeNeedsReload()
                    revision++
                    true
                } else {
                    false
                }
            }
        } catch (_: Exception) {
            false
        } finally {
            if (tempFile.exists()) tempFile.delete()
        }
        if (!loaded) {
            showErrorDialog = true
        }
    }
    val intent = Intent(Intent.ACTION_OPEN_DOCUMENT)
        .addCategory(Intent.CATEGORY_OPENABLE)
        .setType("*/*")
    Preference(
        name = setting.title,
        description = description,
        onClick = {
            if (hasFont)
                showDialog = true
            else launcher.launch(intent)
        },
    )
    if (showDialog) {
        val previewFamily = remember(revision, fontFile) {
            runCatching { FontFamily(Typeface.createFromFile(fontFile)) }.getOrNull()
        }
        ConfirmationDialog(
            onDismissRequest = { showDialog = false },
            onConfirmed = { launcher.launch(intent) },
            onNeutral = {
                showDialog = false
                fontFile.delete()
                if (namePrefKey != null) {
                    prefs.edit { remove(namePrefKey) }
                }
                KeyboardTypeface.clearCache()
                KeyboardSwitcher.getInstance().setThemeNeedsReload()
                revision++
            },
            neutralButtonText = stringResource(R.string.delete),
            confirmButtonText = stringResource(R.string.load),
            title = { Text(stringResource(title)) },
            content = {
                Column {
                    if (storedName != null) {
                        Text(
                            text = storedName,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    if (previewFamily != null) {
                        Text(
                            text = stringResource(
                                if (isEmojiFont) R.string.custom_emoji_font_preview_sample
                                else R.string.custom_font_preview_sample
                            ),
                            fontFamily = previewFamily,
                            style = MaterialTheme.typography.titleLarge,
                            modifier = Modifier.padding(top = 8.dp),
                        )
                    }
                }
            },
        )
    }
    if (showErrorDialog)
        InfoDialog(stringResource(R.string.file_read_error)) { showErrorDialog = false }
}

private fun queryDisplayName(context: Context, uri: Uri): String? = runCatching {
    context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
        if (cursor.moveToFirst()) {
            val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
            if (idx >= 0) cursor.getString(idx)?.takeIf { it.isNotBlank() } else null
        } else {
            null
        }
    }
}.getOrNull()
