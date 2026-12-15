// SPDX-FileCopyrightText: MailCraft contributors
// SPDX-License-Identifier: MIT OR Apache-2.0
package work.mailcraft.personal

import android.content.Intent
import android.net.Uri
import android.provider.Settings
import android.text.format.Formatter
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import java.io.File
import kotlinx.coroutines.CancellationException

private sealed interface UpdateStep {
    data object Checking : UpdateStep

    data object Current : UpdateStep

    data class Available(val release: AppRelease) : UpdateStep

    data class Download(val release: AppRelease) : UpdateStep

    data class Ready(val release: AppRelease, val apk: File) : UpdateStep

    data class Failed(val message: String) : UpdateStep
}

// This dialog has no mailbox state. It can stay open while returning from
// Android's install permission settings, even when the reader locks on exit.
@Composable
internal fun UpdateDialog(dismiss: () -> Unit) {
    val context = LocalContext.current
    var step by remember { mutableStateOf<UpdateStep>(UpdateStep.Checking) }
    var percent by remember { mutableIntStateOf(0) }
    fun allowed() =
        runCatching { context.packageManager.canRequestPackageInstalls() }.getOrDefault(false)
    fun cancel() {
        (step as? UpdateStep.Ready)?.apk?.delete()
        dismiss()
    }
    var canInstall by remember { mutableStateOf(allowed()) }
    val settings =
        rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
            canInstall = allowed()
        }

    LaunchedEffect(step) {
        try {
            when (val current = step) {
                UpdateStep.Checking -> {
                    val release = AppUpdate.check()
                    step =
                        if (release.code > BuildConfig.VERSION_CODE) UpdateStep.Available(release)
                        else UpdateStep.Current
                }
                is UpdateStep.Download -> {
                    val file =
                        AppUpdate.download(context.applicationContext, current.release) {
                            percent = it
                        }
                    canInstall = allowed()
                    step = UpdateStep.Ready(current.release, file)
                }
                else -> Unit
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: UpdateError) {
            step = UpdateStep.Failed(e.reason)
        } catch (_: Exception) {
            step =
                UpdateStep.Failed(
                    "Could not get the update. Check your connection and available storage."
                )
        }
    }

    fun install(ready: UpdateStep.Ready) {
        try {
            when {
                !ready.apk.isFile ->
                    step = UpdateStep.Failed("Android cleared the download. Please retry.")
                !allowed() -> {
                    canInstall = false
                    settings.launch(
                        Intent(
                            Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                            Uri.parse("package:" + context.packageName),
                        )
                    )
                }
                else -> {
                    context.startActivity(AppUpdate.installer(context, ready.apk))
                    dismiss()
                }
            }
        } catch (_: Exception) {
            step =
                UpdateStep.Failed(
                    "Android couldn’t open the installer. Check your device settings."
                )
        }
    }

    AlertDialog(
        onDismissRequest = ::cancel,
        title = { Text("App updates") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(
                    "Installed · v${BuildConfig.VERSION_NAME}",
                    style = MaterialTheme.typography.labelLarge,
                )
                when (val current = step) {
                    UpdateStep.Checking -> {
                        Text("Checking your relay…")
                        LinearProgressIndicator(Modifier.fillMaxWidth())
                    }
                    UpdateStep.Current -> Text("You’re up to date with your relay.")
                    is UpdateStep.Available -> {
                        val size = Formatter.formatShortFileSize(context, current.release.bytes)
                        Text("MailCraft++ v${current.release.name} is available ($size).")
                        Text(
                            "MailCraft++ will download from ${BuildConfig.ORIGIN} and check the signing certificate."
                        )
                    }
                    is UpdateStep.Download -> {
                        Text(if (percent == 100) "Verifying update…" else "Downloading · $percent%")
                        LinearProgressIndicator(
                            progress = { percent / 100f },
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                    is UpdateStep.Ready -> {
                        Text("Version ${current.release.name} verified.")
                        Text(
                            if (canInstall) "Android will ask you to confirm the update."
                            else
                                "Android needs permission to install this update. Turn on “Allow from this source” for MailCraft++, then return here."
                        )
                    }
                    is UpdateStep.Failed -> Text(current.message)
                }
            }
        },
        confirmButton = {
            when (val current = step) {
                UpdateStep.Current -> TextButton(onClick = dismiss) { Text("Done") }
                is UpdateStep.Failed ->
                    TextButton(onClick = { step = UpdateStep.Checking }) { Text("Retry") }
                is UpdateStep.Available ->
                    Button(
                        onClick = {
                            percent = 0
                            step = UpdateStep.Download(current.release)
                        }
                    ) {
                        Text("Download")
                    }
                is UpdateStep.Ready ->
                    Button(onClick = { install(current) }) {
                        Text(if (canInstall) "Install update" else "Open settings")
                    }
                else -> Unit
            }
        },
        dismissButton = {
            if (step != UpdateStep.Current)
                TextButton(onClick = ::cancel) {
                    Text(
                        if (step is UpdateStep.Available || step is UpdateStep.Ready) "Later"
                        else "Cancel"
                    )
                }
        },
    )
}
