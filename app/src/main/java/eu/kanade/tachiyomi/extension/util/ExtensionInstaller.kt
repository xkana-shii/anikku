package eu.kanade.tachiyomi.extension.util

import android.content.Context
import android.content.Intent
import androidx.core.content.ContextCompat
import androidx.core.net.toUri
import eu.kanade.domain.base.BasePreferences
import eu.kanade.tachiyomi.di.applicationGraph
import eu.kanade.tachiyomi.extension.installer.Installer
import eu.kanade.tachiyomi.extension.model.Extension
import eu.kanade.tachiyomi.extension.model.InstallStep
import eu.kanade.tachiyomi.network.NetworkHelper
import eu.kanade.tachiyomi.network.awaitSuccess
import eu.kanade.tachiyomi.util.storage.getUriCompat
import eu.kanade.tachiyomi.util.system.isPackageInstalled
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.onCompletion
import kotlinx.coroutines.flow.transformWhile
import kotlinx.coroutines.launch
import logcat.LogPriority
import okhttp3.CacheControl
import okhttp3.OkHttpClient
import okhttp3.Request
import tachiyomi.core.common.util.system.logcat
import uy.kohesive.injekt.api.get
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong

/**
 * The installer which installs, updates and uninstalls the extensions.
 *
 * @param context The application context.
 */
internal class ExtensionInstaller(private val context: Context) {

    // ANK -->
    private data class ActiveInstall(val downloadId: Long, val job: Job)

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val nextDownloadId = AtomicLong()
    private val activeInstalls = ConcurrentHashMap<String, ActiveInstall>()
    private val activeSteps = ConcurrentHashMap<Long, MutableStateFlow<InstallStep>>()
    private val httpClient: OkHttpClient by lazy { applicationGraph.networkHelper.client }
    // ANK <--

    private val extensionInstaller = applicationGraph.basePreferences.extensionInstaller()

    /**
     * Downloads the given extension and returns a flow of its step in the installation process.
     * The flow completes once the installation succeeds, fails or is cancelled.
     *
     * @param url The url of the apk.
     * @param extension The extension to install.
     * @param isUpdateForPrivatelyInstalled Whether it updates a privately installed extension, which
     * stays private whatever installer is chosen (Mihon e454cf8e9d).
     */
    fun downloadAndInstall(
        url: String,
        extension: Extension,
        // ANK -->
        isUpdateForPrivatelyInstalled: Boolean = false,
        // ANK <--
    ): Flow<InstallStep> {
        val pkgName = extension.pkgName +
            // KMK -->
            ":${extension.signatureHash}"
        // KMK <--

        // ANK --> Direct download: DownloadManager could leave installs pending forever (mihonapp/mihon#3000)
        cancelInstall(pkgName)

        val downloadId = nextDownloadId.incrementAndGet()
        val step = MutableStateFlow(InstallStep.Pending)
        activeSteps[downloadId] = step

        val job = scope.launch(start = CoroutineStart.LAZY) {
            val tempFile = File(context.cacheDir, "extension_$downloadId.apk")
            try {
                step.value = InstallStep.Downloading
                downloadApk(url, tempFile)
                step.value = InstallStep.Installing
                installApk(downloadId, tempFile, /* ANK --> */ isUpdateForPrivatelyInstalled /* ANK <-- */)
            } catch (e: CancellationException) {
                tempFile.delete()
                step.value = InstallStep.Idle
                throw e
            } catch (e: Exception) {
                logcat(LogPriority.ERROR, e) { "Failed to install extension $pkgName" }
                tempFile.delete()
                step.value = InstallStep.Error
            }
        }
        val install = ActiveInstall(downloadId, job)
        activeInstalls[pkgName] = install
        job.start()

        return step.untilInstallCompleted().onCompletion {
            // A newer install of the same package must keep its own entry
            activeInstalls.remove(pkgName, install)
            activeSteps.remove(downloadId, step)
            job.cancel()
        }
        // ANK <--
    }

    // ANK -->
    private suspend fun downloadApk(url: String, target: File) {
        val request = Request.Builder()
            .url(url)
            .cacheControl(CacheControl.FORCE_NETWORK)
            .build()
        httpClient.newCall(request).awaitSuccess().use { response ->
            response.body.byteStream().use { input ->
                target.outputStream().use { output ->
                    val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
                    while (true) {
                        currentCoroutineContext().ensureActive()
                        val read = input.read(buffer)
                        if (read < 0) break
                        output.write(buffer, 0, read)
                    }
                }
            }
        }
    }
    // ANK <--

    /**
     * Starts the installation of the downloaded extension.
     *
     * @param tempFile The downloaded apk, removed once the installer no longer needs it.
     */
    private fun installApk(
        downloadId: Long,
        tempFile: File,
        // ANK -->
        isUpdateForPrivatelyInstalled: Boolean = false,
        // ANK <--
    ) {
        // ANK -->
        val installer = if (isUpdateForPrivatelyInstalled) {
            BasePreferences.ExtensionInstaller.PRIVATE
        } else {
            extensionInstaller.get()
        }
        // ANK <--
        when (installer) {
            BasePreferences.ExtensionInstaller.LEGACY -> {
                val intent = Intent(context, ExtensionInstallActivity::class.java)
                    .setDataAndType(tempFile.getUriCompat(context), APK_MIME)
                    .putExtra(EXTRA_DOWNLOAD_ID, downloadId)
                    .setFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION)

                context.startActivity(intent)
            }
            BasePreferences.ExtensionInstaller.PRIVATE -> {
                try {
                    val installed = ExtensionLoader.installPrivateExtensionFile(context, tempFile)
                    updateInstallStep(downloadId, if (installed) InstallStep.Installed else InstallStep.Error)
                } finally {
                    tempFile.delete()
                }
            }
            else -> {
                val intent = ExtensionInstallService.getIntent(
                    context,
                    downloadId,
                    tempFile.getUriCompat(context),
                    installer,
                )
                ContextCompat.startForegroundService(context, intent)
            }
        }
    }

    /**
     * Cancels the extension's download and removes it from the installer queue.
     */
    fun cancelInstall(pkgName: String) {
        // ANK -->
        val install = activeInstalls.remove(pkgName) ?: return
        install.job.cancel()
        Installer.cancelInstallQueue(context, install.downloadId)
        // ANK <--
    }

    /**
     * Starts an intent to uninstall the extension by the given package name.
     *
     * @param pkgName The package name of the extension to uninstall
     */
    fun uninstallApk(pkgName: String) {
        if (context.isPackageInstalled(pkgName)) {
            @Suppress("DEPRECATION")
            val intent = Intent(Intent.ACTION_UNINSTALL_PACKAGE, "package:$pkgName".toUri())
                .setFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(intent)
        } else {
            ExtensionLoader.uninstallPrivateExtension(context, pkgName)
            ExtensionInstallReceiver.notifyRemoved(context, pkgName)
        }
    }

    /**
     * Sets the step of the installation of an extension.
     *
     * @param downloadId The id of the download.
     * @param step New install step.
     */
    fun updateInstallStep(downloadId: Long, step: InstallStep) {
        // ANK -->
        activeSteps[downloadId]?.value = step
        // ANK <--
    }

    companion object {
        const val APK_MIME = "application/vnd.android.package-archive"
        const val EXTRA_DOWNLOAD_ID = "ExtensionInstaller.extra.DOWNLOAD_ID"
    }
}

// ANK -->
/** Emits install steps up to and including the first terminal step, then completes. */
internal fun Flow<InstallStep>.untilInstallCompleted(): Flow<InstallStep> = transformWhile {
    emit(it)
    !it.isCompleted()
}
// ANK <--
