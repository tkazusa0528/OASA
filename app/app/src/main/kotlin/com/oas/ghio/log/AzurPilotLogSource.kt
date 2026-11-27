package com.oas.ghio.log

import android.content.Context
import java.io.File

/**
 * AzurPilot 侧日志目录（proot 内 `/opt/azurpilot/log`，实体在内部存储 rootfs 下）的唯一访问口
 *
 * App 进程直接可读，不走 wrapper HTTP：wrapper 的 /logs 只服务 mtime 最新的一个 txt，
 * 历史 txt 与 error 现场根本拿不到；路径拼法与 `ProotHost` 的 installDir 一致
 *
 * adb 读不到内部存储（release 无 run-as），所以查看/导出都得在 App 进程内做
 */
/**
 * AzurPilot 侧日志目录（proot 内 `/opt/azurpilot/log`，实体在内部存储 rootfs 下）的唯一访问口
 *
 * App 进程直接可读，不走 wrapper HTTP：wrapper 的 /logs 只服务 mtime 最新的一个 txt，
 * 历史 txt 与 error 现场根本拿不到；路径拼法与 `ProotHost` 的 installDir 一致
 *
 * adb 读不到内部存储（release 无 run-as），所以查看/导出都得在 App 进程内做
 *
 * The single access point to the AzurPilot-side log directory (`/opt/azurpilot/log`
 * inside proot, physically under the internal-storage rootfs).
 *
 * The app process reads it directly instead of going through the wrapper HTTP API: the
 * wrapper's /logs only serves the txt with the newest mtime — historical txts and error
 * scenes are unreachable through it; the path layout matches ProotHost's installDir.
 *
 * adb cannot read internal storage (no run-as on release builds), so both viewing and
 * exporting must happen inside the app process.
 */
class AzurPilotLogSource(context: Context) {

    private val logDir: File = File(context.filesDir, "rootfs/opt/oas/log")

    /** 日志根目录实体 / The physical log root directory. */
    fun logDir(): File = logDir

    /** 按天日志 `yyyy-MM-dd_{config}.txt`，mtime 倒序 / Daily logs `yyyy-MM-dd_{config}.txt`, newest mtime first. */
    fun dailyLogs(): List<File> = runCatching {
        logDir.listFiles()
            ?.filter { it.isFile && it.name.endsWith(".txt") }
            ?.sortedByDescending { it.lastModified() }
            .orEmpty()
    }.getOrDefault(emptyList())

    /** 错误现场 `error/<配置>_<毫秒时间戳>/` 或旧式 `error/<毫秒时间戳>/`，时间戳倒序 / Error scenes `error/<script>_<millis>/` or legacy `error/<millis>/`, newest first. */
    fun errorDirs(): List<File> = runCatching {
        File(logDir, "error").listFiles()
            ?.mapNotNull { dir ->
                if (!dir.isDirectory) return@mapNotNull null
                parseErrorSceneDir(dir.name)?.let { meta -> dir to meta.timestampMillis }
            }
            ?.sortedByDescending { it.second }
            ?.map { it.first }
            .orEmpty()
    }.getOrDefault(emptyList())

    /** 按名单取按天日志；拒绝路径段，防路由参数越出日志目录 / Resolves a daily log by name; path segments are rejected so a route argument cannot escape the log directory. */
    fun dailyFile(name: String): File? =
        name.takeIf { it.isNotBlank() && !it.contains('/') && !it.contains("..") }
            ?.let { File(logDir, it) }
            ?.takeIf { it.isFile }

    /** 按目录名取错误现场；校验规范名称并禁止路径穿越 / Resolves an error scene by directory name after validating format and rejecting path traversal. */
    fun errorDir(name: String): File? =
        name.takeIf {
            it.isNotBlank() && !it.contains('/') && !it.contains("..") && parseErrorSceneDir(it) != null
        }
            ?.let { File(File(logDir, "error"), it) }
            ?.takeIf { it.isDirectory }

    /**
     * 解析后的错误现场目录元信息 / Parsed metadata of an error-scene directory name.
     *
     * @property scriptName 配置名（新格式 `<script>_<ts>` 时有值，旧格式纯时间戳为 null）/ Script config name when present.
     * @property timestampMillis 毫秒时间戳 / Timestamp in milliseconds.
     */
    data class ErrorSceneMeta(
        val scriptName: String?,
        val timestampMillis: Long,
    )

    companion object {
        private const val MIN_TIMESTAMP_DIGITS = 10

        /**
         * 解析 `error/` 子目录名：支持 OAS `<script>_<timestamp_ms>` 与旧式纯 `<timestamp_ms>`。
         *
         * Parses an `error/` subdirectory name, supporting both OAS `<script>_<timestamp_ms>`
         * and legacy pure `<timestamp_ms>`.
         */
        fun parseErrorSceneDir(dirName: String): ErrorSceneMeta? {
            if (dirName.isBlank()) return null
            if (dirName.all(Char::isDigit)) {
                return dirName.toLongOrNull()?.let { ErrorSceneMeta(scriptName = null, timestampMillis = it) }
            }
            val splitIndex = dirName.lastIndexOf('_')
            if (splitIndex <= 0 || splitIndex >= dirName.length - 1) return null
            val scriptName = dirName.substring(0, splitIndex)
            val timestampPart = dirName.substring(splitIndex + 1)
            if (timestampPart.length < MIN_TIMESTAMP_DIGITS || !timestampPart.all(Char::isDigit)) {
                return null
            }
            return timestampPart.toLongOrNull()?.let {
                ErrorSceneMeta(scriptName = scriptName, timestampMillis = it)
            }
        }
    }
}
