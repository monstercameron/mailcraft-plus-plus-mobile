// SPDX-FileCopyrightText: MailCraft contributors
// SPDX-License-Identifier: MIT OR Apache-2.0
package work.mailcraft.personal

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import androidx.core.content.FileProvider
import java.io.File
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response

class UpdateFileProvider : FileProvider()

internal const val apkMime = "application/vnd.android.package-archive"
private const val maxBytes = 96L * 1024 * 1024

internal class UpdateError(val reason: String) : IOException(reason)

internal data class AppRelease(val name: String, val code: Long, val bytes: Long) {
    companion object {
        // Same decimal version scheme as the Gradle build. Reject suffixes and overflows.
        private val format =
            Regex("""(0|[1-9][0-9]{0,3})[.](0|[1-9][0-9]{0,2})[.](0|[1-9][0-9]{0,2})""")

        fun parse(name: String?, size: Long): AppRelease {
            val match =
                format.matchEntire(name.orEmpty())
                    ?: throw UpdateError("The relay did not provide a valid app version.")
            val (major, minor, patch) = match.destructured
            if (major.toLong() > 2099 || size !in 1..maxBytes)
                throw UpdateError("The relay provided invalid update details.")
            return AppRelease(
                match.value,
                major.toLong() * 1_000_000 + minor.toLong() * 1_000 + patch.toLong(),
                size,
            )
        }
    }
}

internal object AppUpdate {
    // No cookies, reader token, account identity or redirect to a different server.
    private val client by lazy {
        OkHttpClient.Builder()
            .followRedirects(false)
            .followSslRedirects(false)
            .callTimeout(2, TimeUnit.MINUTES)
            .build()
    }

    // Keep verified files available to the system installer across process
    // changes. Drop the previous build's files after upgrade and expire abandoned downloads.
    private val prefix = "mailcraft-${BuildConfig.VERSION_CODE}-"

    fun cleanCache(context: Context) {
        val cutoff = System.currentTimeMillis() - TimeUnit.DAYS.toMillis(1)
        for (dir in listOf(context.cacheDir, File(context.cacheDir, "updates"))) {
            dir.listFiles()
                ?.filter { it.name.startsWith("mailcraft-") && it.extension == "apk" }
                ?.forEach {
                    if (!it.name.startsWith(prefix) || it.lastModified() < cutoff) it.delete()
                }
        }
    }

    private fun request() =
        Request.Builder()
            .url(BuildConfig.ORIGIN + "/android/MailCraft.apk")
            .header("Accept-Encoding", "identity")
            .header("Cache-Control", "no-cache")

    private fun Response.release(): AppRelease {
        if (code == 404) throw UpdateError("This relay has no Android download yet.")
        if (code != 200 || header("Content-Type")?.substringBefore(';') != apkMime)
            throw UpdateError("The relay did not return an Android package.")
        return AppRelease.parse(
            header("X-APK-Version"),
            header("Content-Length")?.toLongOrNull() ?: 0,
        )
    }

    suspend fun check(): AppRelease =
        withContext(Dispatchers.IO) {
            client.newCall(request().head().build()).execute().use { it.release() }
        }

    suspend fun download(context: Context, expected: AppRelease, progress: (Int) -> Unit): File =
        withContext(Dispatchers.IO) {
            if (expected.code <= BuildConfig.VERSION_CODE)
                throw UpdateError("This version is already installed or older.")
            val directory = File(context.cacheDir, "updates")
            directory.mkdirs()
            val temp = File.createTempFile(prefix, ".apk", context.cacheDir)
            try {
                client.newCall(request().get().build()).execute().use { response ->
                    if (response.release() != expected)
                        throw UpdateError("The release changed. Check for updates again.")
                    response.body.byteStream().use { input ->
                        temp.outputStream().use { output ->
                            val buffer = ByteArray(64 * 1024)
                            var total = 0L
                            var last = -1
                            while (true) {
                                currentCoroutineContext().ensureActive()
                                val n = input.read(buffer)
                                if (n < 0) break
                                total += n
                                if (total > expected.bytes)
                                    throw UpdateError("Unexpected download size.")
                                output.write(buffer, 0, n)
                                val percent = (total * 100 / expected.bytes).toInt()
                                if (percent != last) {
                                    progress(percent)
                                    last = percent
                                }
                            }
                            if (total != expected.bytes)
                                throw UpdateError("Incomplete download. Please retry.")
                        }
                    }
                }
                currentCoroutineContext().ensureActive()
                verify(context, temp, expected)
                currentCoroutineContext().ensureActive()
                val ready = File(directory, temp.name)
                if (!temp.renameTo(ready)) throw UpdateError("Could not save the update.")
                ready
            } finally {
                temp.delete()
            }
        }

    // A relay can advertise any version. Only trust this package's current signing
    // certificate set and the version inside the downloaded Android archive.
    internal fun verify(context: Context, apk: File, expected: AppRelease) {
        val pm = context.packageManager
        val flags =
            PackageManager.PackageInfoFlags.of(PackageManager.GET_SIGNING_CERTIFICATES.toLong())
        val installed = pm.getPackageInfo(context.packageName, flags)
        val candidate =
            pm.getPackageArchiveInfo(apk.absolutePath, flags)
                ?: throw UpdateError("Android could not verify this APK.")
        if (
            candidate.packageName != installed.packageName ||
                candidate.versionName != expected.name ||
                candidate.longVersionCode != expected.code ||
                candidate.longVersionCode <= installed.longVersionCode ||
                apk.length() != expected.bytes
        )
            throw UpdateError("The APK does not match the expected MailCraft++ update.")
        val signers = installed.signingInfo?.apkContentsSigners?.toSet()
        if (
            signers.isNullOrEmpty() || candidate.signingInfo?.apkContentsSigners?.toSet() != signers
        )
            throw UpdateError("The signing certificate does not match this app. Update blocked.")
    }

    fun installer(context: Context, apk: File): Intent {
        val uri = FileProvider.getUriForFile(context, context.packageName + ".updates", apk)
        return Intent(Intent.ACTION_VIEW)
            .setDataAndType(uri, apkMime)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
}
