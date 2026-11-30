package com.oas.ghio.oas

import android.app.Application
import com.oas.ghio.AppDispatchers
import com.oas.ghio.settings.AppSettingsManager
import com.oas.ghio.update.ReleaseDownloader
import com.oas.ghio.update.ReleaseUrls
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import timber.log.Timber
import java.io.File
import java.io.IOException
import java.util.zip.ZipFile
import org.json.JSONObject

data class WebConsoleVersion(
    val branch: String?,
    val commit: String?,
    val version: String?,
    val builtAt: String?,
)

sealed interface WebConsoleUpdateState {
    data object Idle : WebConsoleUpdateState
    data class Downloading(val doneBytes: Long, val totalBytes: Long) : WebConsoleUpdateState
    data object Extracting : WebConsoleUpdateState
    data object Done : WebConsoleUpdateState
    data class Failed(val reason: String) : WebConsoleUpdateState
}

/**
 * 从自有 Release（oasx-web-latest）下载最新 oasx-web.zip 并原子替换容器内 /opt/oas/module/server/web/gui。
 */
class WebConsoleUpdater(
    private val app: Application,
    private val settings: AppSettingsManager,
) {
    private val _state = MutableStateFlow<WebConsoleUpdateState>(WebConsoleUpdateState.Idle)
    val state: StateFlow<WebConsoleUpdateState> = _state.asStateFlow()
    private val mutex = Mutex()

    fun resolveUrl(): String {
        val prefix = ReleaseUrls.mirrorPrefix(
            settings.githubMirror.value,
            settings.githubMirrorCustom.value,
        )
        return if (prefix.isEmpty()) OASX_WEB_URL else "$prefix$OASX_WEB_URL"
    }

    /**
     * 读取容器内 `/gui/version.json`（及更新标记时间）的当前网页版本信息。请在 IO 线程调用。
     */
    fun installedVersion(): WebConsoleVersion? {
        val webRoot = File(File(app.filesDir, "rootfs"), "opt/oas/module/server/web")
        val versionFile = File(webRoot, "gui/version.json")
        val markerFile = File(webRoot, "gui-update-marker.json")
        val verJson = runCatching {
            versionFile.takeIf { it.isFile }?.readText()?.let(::JSONObject)
        }.getOrNull()
        val markerJson = runCatching {
            markerFile.takeIf { it.isFile }?.readText()?.let(::JSONObject)
        }.getOrNull()
        if (verJson == null && markerJson == null) return null
        val branch = verJson?.optString("branch")?.takeIf { it.isNotBlank() }
        val commit = verJson?.optString("commit")?.takeIf { it.isNotBlank() }
        val version = verJson?.optString("version")?.takeIf { it.isNotBlank() }
        val builtAt = verJson?.optString("built_at")?.takeIf { it.isNotBlank() }
            ?: markerJson?.optString("asset_updated_at")?.takeIf { it.isNotBlank() }
        return WebConsoleVersion(
            branch = branch,
            commit = commit,
            version = version,
            builtAt = builtAt,
        )
    }

    suspend fun update() = mutex.withLock {
        withContext(AppDispatchers.IO) {
            val oasRoot = File(File(app.filesDir, "rootfs"), "opt/oas")
            if (!oasRoot.exists()) {
                _state.value = WebConsoleUpdateState.Failed("rootfs 尚未部署，无法更新网页控制台")
                return@withContext
            }
            val zipFile = File(app.filesDir, "oasx-web.zip")
            val staging = File(app.filesDir, "webgui.tmp")
            val backup = File(app.filesDir, "webgui.previous")
            try {
                _state.value = WebConsoleUpdateState.Downloading(0L, -1L)
                ReleaseDownloader.download(
                    url = resolveUrl(),
                    target = zipFile,
                    shouldAbort = { false },
                    totalBytes = -1L,
                ) { done, total ->
                    _state.value = WebConsoleUpdateState.Downloading(done, total)
                }
                _state.value = WebConsoleUpdateState.Extracting
                staging.deleteRecursively()
                staging.mkdirs()
                val canonicalStaging = staging.canonicalPath + File.separator
                ZipFile(zipFile).use { zip ->
                    val entries = zip.entries()
                    while (entries.hasMoreElements()) {
                        val entry = entries.nextElement()
                        val out = File(staging, entry.name)
                        if (!out.canonicalPath.startsWith(canonicalStaging) && out != staging) {
                            throw SecurityException("zip entry escapes staging: ${entry.name}")
                        }
                        if (entry.isDirectory) {
                            out.mkdirs()
                        } else {
                            out.parentFile?.mkdirs()
                            zip.getInputStream(entry).use { input ->
                                out.outputStream().use { input.copyTo(it) }
                            }
                        }
                    }
                }
                check(File(staging, "index.html").isFile) { "网页包缺 index.html，内容异常" }
                val targetGui = File(oasRoot, "module/server/web/gui")
                targetGui.parentFile?.mkdirs()
                backup.deleteRecursively()
                if (targetGui.exists() && !targetGui.renameTo(backup)) {
                    throw IllegalStateException("无法备份旧网页目录")
                }
                if (!staging.renameTo(targetGui)) {
                    backup.renameTo(targetGui)
                    throw IOException("无法写入新网页目录")
                }
                backup.deleteRecursively()
                Timber.i("web console bundle updated")
                _state.value = WebConsoleUpdateState.Done
            } catch (e: Exception) {
                Timber.w(e, "web console update failed")
                _state.value = WebConsoleUpdateState.Failed(e.message ?: "更新失败")
            } finally {
                zipFile.delete()
                staging.deleteRecursively()
            }
        }
    }

    companion object {
        const val OASX_WEB_URL =
            "https://github.com/tkazusa0528/OASX-self/releases/download/oasx-web-latest/oasx-web.zip"
    }
}
