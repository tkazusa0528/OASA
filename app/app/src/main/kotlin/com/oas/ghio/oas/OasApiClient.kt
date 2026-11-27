package com.oas.ghio.oas

import com.oas.ghio.AppDispatchers
import com.oas.ghio.proot.RuntimeConnection
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import org.json.JSONTokener
import timber.log.Timber
import java.io.IOException
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.TimeUnit

data class OasConfigsSnapshot(
    val configs: List<String>,
    val running: Set<String>,
)

data class OasScheduledTask(
    val name: String,
    val nextRun: String,
)

data class OasScheduleSnapshot(
    val running: OasScheduledTask?,
    val pending: List<OasScheduledTask>,
    val waiting: List<OasScheduledTask>,
)

data class OasLogWindow(
    val lines: List<String>,
    val liveCursor: String?,
)

data class OasTaskStatRow(
    val task: String,
    val runs: Int,
    val battles: Int,
)

data class OasEventRow(
    val kind: String,
    val time: String,
    val detail: String,
)

data class OasStatsSnapshot(
    val runtimeSeconds: Long = 0L,
    val totalTasks: Int = 0,
    val totalBattles: Int = 0,
    val tasks: List<OasTaskStatRow> = emptyList(),
    val events: List<OasEventRow> = emptyList(),
)

/**
 * OAS 原生 FastAPI 客户端：直接对接容器内 server.py 暴露的配置、任务、调度、参数、统计与日志流。
 */
class OasApiClient(private val controlTokenProvider: () -> String = { "" }) {

    private val client = OkHttpClient.Builder()
        .connectTimeout(4_000, TimeUnit.MILLISECONDS)
        .readTimeout(15_000, TimeUnit.MILLISECONDS)
        .build()

    private val streamClient = client.newBuilder()
        .readTimeout(0, TimeUnit.MILLISECONDS)
        .retryOnConnectionFailure(false)
        .build()

    private val emptyBody = ByteArray(0).toRequestBody("text/plain; charset=utf-8".toMediaType())

    private fun buildUrl(path: String, query: Map<String, String> = emptyMap()): HttpUrl {
        val base = RuntimeConnection.endpoint.httpBase.toHttpUrlOrNull()
            ?: throw IOException("运行时地址无效")
        val builder = base.newBuilder()
        path.trimStart('/').split('/').filter { it.isNotEmpty() }.forEach { segment ->
            builder.addPathSegment(segment)
        }
        query.forEach { (k, v) -> builder.addQueryParameter(k, v) }
        return builder.build()
    }

    private fun toHttpException(path: String, code: Int, body: String): IOException {
        val trimmed = body.trim()
        val detail = runCatching {
            if (trimmed.isEmpty()) null else {
                val obj = JSONObject(trimmed)
                val raw = when {
                    obj.has("detail") -> obj.opt("detail")
                    obj.has("message") -> obj.opt("message")
                    obj.has("error") -> obj.opt("error")
                    else -> null
                }
                when {
                    raw == null || raw == JSONObject.NULL -> null
                    raw is JSONObject -> raw.optString("message").takeIf { it.isNotBlank() }
                    else -> raw.toString().takeIf { it.isNotBlank() }
                }
            }
        }.getOrNull()
        Timber.w("OAS %s -> HTTP %d %s", path, code, detail.orEmpty())
        return IOException(detail ?: "HTTP $code · $path")
    }

    private suspend fun execute(method: String, path: String, query: Map<String, String> = emptyMap()): String =
        withContext(AppDispatchers.IO) {
            val url = buildUrl(path, query)
            val reqBuilder = Request.Builder().url(url)
            val token = controlTokenProvider()
            if (token.isNotEmpty()) reqBuilder.header("X-Oas-Android-Token", token)
            when (method) {
                "GET" -> reqBuilder.get()
                "POST" -> reqBuilder.post(emptyBody)
                "PUT" -> reqBuilder.put(emptyBody)
                "DELETE" -> reqBuilder.delete()
                else -> reqBuilder.method(method, emptyBody)
            }
            client.newCall(reqBuilder.build()).execute().use { resp ->
                val text = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) throw toHttpException(path, resp.code, text)
                text
            }
        }

    suspend fun getConfigs(): OasConfigsSnapshot {
        val raw = execute("GET", "/android/configs")
        val obj = JSONObject(raw)
        return OasConfigsSnapshot(
            configs = parseStringList(obj.optJSONArray("configs")),
            running = parseStringList(obj.optJSONArray("running")).toSet(),
        )
    }

    suspend fun newConfigName(): String {
        val raw = execute("GET", "/config_new_name")
        return JSONTokener(raw).nextValue().toString()
    }

    suspend fun createConfig(newName: String, template: String = "template") {
        execute("POST", "/config_copy", mapOf("file" to newName, "template" to template))
    }

    suspend fun renameConfig(oldName: String, newName: String) {
        execute("PUT", "/config", mapOf("old_name" to oldName, "new_name" to newName))
    }

    suspend fun deleteConfig(name: String) {
        execute("DELETE", "/config", mapOf("name" to name))
    }

    suspend fun getTaskNames(script: String, language: String = "zh-CN"): Map<String, String> {
        val raw = execute("GET", "/$script/tasks", mapOf("language" to language))
        val arr = JSONArray(raw)
        val map = LinkedHashMap<String, String>()
        val isZh = language.lowercase(Locale.ROOT).startsWith("zh")
        map["Script"] = if (isZh) "脚本设置" else "Script"
        map["GlobalGame"] = if (isZh) "全局配置" else "Global Game"
        for (i in 0 until arr.length()) {
            val item = arr.optJSONObject(i) ?: continue
            val cmd = item.optString("command")
            if (cmd.isEmpty()) continue
            val label = item.optString("name").ifEmpty { cmd }
            map[cmd] = label
        }
        return map
    }

    suspend fun getSchedule(script: String): OasScheduleSnapshot {
        val raw = execute("GET", "/$script/schedule")
        val root = JSONObject(raw)
        val obj = root.optJSONObject("schedule") ?: root
        return OasScheduleSnapshot(
            running = parseScheduledTask(obj.optJSONObject("running")),
            pending = parseScheduledList(obj.optJSONArray("pending")),
            waiting = parseScheduledList(obj.optJSONArray("waiting")),
        )
    }

    suspend fun getTaskArgs(script: String, task: String): JSONObject {
        val raw = execute("GET", "/$script/$task/args")
        return JSONObject(raw)
    }

    suspend fun setArgValue(
        script: String,
        task: String,
        group: String,
        arg: String,
        types: String,
        value: String,
    ): Boolean {
        val raw = execute(
            "PUT",
            "/$script/$task/$group/$arg/value",
            mapOf("types" to types, "value" to value),
        )
        return raw.trim().equals("true", ignoreCase = true)
    }

    suspend fun syncNextRun(script: String, task: String, targetDt: String = ""): Boolean {
        val raw = execute("PUT", "/$script/$task/sync_next_run", mapOf("target_dt" to targetDt))
        return raw.trim().equals("true", ignoreCase = true)
    }

    suspend fun getLogWindow(script: String, limitLines: Int = 200): OasLogWindow {
        val raw = execute("GET", "/logs/$script", mapOf("limit_lines" to limitLines.toString()))
        val obj = JSONObject(raw)
        val arr = obj.optJSONArray("lines") ?: JSONArray()
        val lines = ArrayList<String>(arr.length())
        for (i in 0 until arr.length()) {
            val lineObj = arr.optJSONObject(i)
            val text = lineObj?.optString("text")
            if (text != null) lines.add(text)
        }
        val cursor = obj.optString("live_cursor").takeIf { it.isNotEmpty() }
        return OasLogWindow(lines, cursor)
    }

    fun streamLogs(script: String, cursor: String? = null): Flow<String> = callbackFlow {
        val query = if (!cursor.isNullOrBlank()) mapOf("cursor" to cursor) else emptyMap()
        val url = buildUrl("/logs/$script/stream", query)
        val reqBuilder = Request.Builder().url(url).header("Accept", "text/event-stream")
        val token = controlTokenProvider()
        if (token.isNotEmpty()) reqBuilder.header("X-Oas-Android-Token", token)
        val call = streamClient.newCall(reqBuilder.build())
        val worker = Thread {
            runCatching {
                call.execute().use { resp ->
                    if (!resp.isSuccessful) return@use
                    val source = resp.body?.source() ?: return@use
                    var eventName = ""
                    while (!source.exhausted() && !Thread.currentThread().isInterrupted) {
                        val line = source.readUtf8Line() ?: break
                        when {
                            line.isEmpty() -> eventName = ""
                            line.startsWith("event:") -> {
                                eventName = line.removePrefix("event:").trim()
                            }
                            line.startsWith("data:") -> {
                                val payload = line.removePrefix("data:").trim()
                                if (payload.isEmpty()) continue
                                emitSseLogPayload(eventName, payload) { trySend(it) }
                            }
                        }
                    }
                }
            }
        }.apply { isDaemon = true; name = "oas-sse-logs" }
        worker.start()
        awaitClose {
            call.cancel()
            worker.interrupt()
        }
    }.flowOn(AppDispatchers.IO)

    private fun emitSseLogPayload(
        eventName: String,
        payload: String,
        emit: (String) -> Unit,
    ) {
        val obj = runCatching { JSONObject(payload) }.getOrNull()
        if (obj == null) {
            if (eventName.isEmpty() || eventName == "append") emit(payload)
            return
        }
        // OAS SSE append 帧把新增行放在 lines[].text；ready / heartbeat / rotate 控制帧跳过
        val linesArr = obj.optJSONArray("lines")
        if (linesArr != null) {
            for (i in 0 until linesArr.length()) {
                val text = linesArr.optJSONObject(i)?.optString("text").orEmpty()
                if (text.isNotEmpty()) emit(text)
            }
            return
        }
        if (eventName in SSE_CONTROL_EVENTS) return
        if (eventName == "error") {
            val msg = obj.optString("message")
            if (msg.isNotEmpty()) emit("[ERROR] $msg")
            return
        }
        val single = obj.optString("text")
        if (single.isNotEmpty()) emit(single)
    }

    private companion object {
        val SSE_CONTROL_EVENTS = setOf("ready", "heartbeat", "rotate")
    }

    suspend fun getStats(script: String): OasStatsSnapshot {
        val today = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())
        val raw = execute("GET", "/stats/$script", mapOf("date" to today))
        val obj = JSONObject(raw)
        val summary = obj.optJSONObject("summary") ?: obj
        val runtimeSec = summary.optDouble(
            "total_runtime_seconds",
            summary.optDouble("runtime_seconds", 0.0),
        ).toLong()
        val totalTasks = summary.optInt(
            "total_task_run_count",
            summary.optInt("task_count", summary.optInt("total_tasks", 0)),
        )
        val totalBattles = summary.optInt(
            "total_battle_count",
            summary.optInt("battle_count", summary.optInt("total_battles", 0)),
        )
        val taskRows = ArrayList<OasTaskStatRow>()
        val tasksObj = obj.optJSONObject("tasks")
        if (tasksObj != null) {
            val keys = tasksObj.keys()
            while (keys.hasNext()) {
                val taskKey = keys.next()
                val t = tasksObj.optJSONObject(taskKey) ?: continue
                val runs = t.optInt("run_count", t.optInt("runs", 0))
                val battles = t.optJSONObject("battle")?.optInt("count", 0)
                    ?: t.optInt("battles", t.optInt("battle_count", 0))
                taskRows.add(OasTaskStatRow(task = taskKey, runs = runs, battles = battles))
            }
        } else {
            val tasksArr = obj.optJSONArray("tasks") ?: JSONArray()
            for (i in 0 until tasksArr.length()) {
                val t = tasksArr.optJSONObject(i) ?: continue
                val name = t.optString("task").ifEmpty { t.optString("name") }
                if (name.isEmpty()) continue
                taskRows.add(
                    OasTaskStatRow(
                        task = name,
                        runs = t.optInt("runs", t.optInt("count", 0)),
                        battles = t.optInt("battles", t.optInt("battle_count", 0)),
                    )
                )
            }
        }
        val eventsArr = obj.optJSONArray("events") ?: JSONArray()
        val eventRows = ArrayList<OasEventRow>(eventsArr.length())
        for (i in 0 until eventsArr.length()) {
            val e = eventsArr.optJSONObject(i) ?: continue
            eventRows.add(
                OasEventRow(
                    kind = e.optString("kind", "cooperation"),
                    time = e.optString("time", e.optString("timestamp", "")),
                    detail = e.optString("message").ifEmpty { e.optString("detail", "") },
                )
            )
        }
        return OasStatsSnapshot(runtimeSec, totalTasks, totalBattles, taskRows, eventRows)
    }

    private fun parseScheduledTask(obj: JSONObject?): OasScheduledTask? {
        if (obj == null) return null
        val name = obj.optString("name")
        if (name.isEmpty()) return null
        return OasScheduledTask(name, obj.optString("next_run"))
    }

    private fun parseScheduledList(arr: JSONArray?): List<OasScheduledTask> {
        if (arr == null) return emptyList()
        val list = ArrayList<OasScheduledTask>(arr.length())
        for (i in 0 until arr.length()) {
            parseScheduledTask(arr.optJSONObject(i))?.let(list::add)
        }
        return list
    }

    private fun parseStringList(arr: JSONArray?): List<String> {
        if (arr == null) return emptyList()
        val list = ArrayList<String>(arr.length())
        for (i in 0 until arr.length()) {
            val s = arr.optString(i)
            if (s.isNotEmpty()) list.add(s)
        }
        return list
    }
}
