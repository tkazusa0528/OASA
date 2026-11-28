package com.oas.ghio.oas

import com.oas.ghio.AppDispatchers
import com.oas.ghio.settings.AppSettingsManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import org.json.JSONObject
import timber.log.Timber
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * OAS 控制台状态仓库：维护实例配置、调度队列、任务字典、日志与今日统计，供主页与调度页绑定。
 */
class OasConsoleRepository(
    private val scope: CoroutineScope,
    val api: OasApiClient,
    private val settings: AppSettingsManager,
) {
    private val _selectedConfig = MutableStateFlow<String?>(null)
    val selectedConfig: StateFlow<String?> = _selectedConfig.asStateFlow()

    private val _configs = MutableStateFlow<List<String>>(emptyList())
    val configs: StateFlow<List<String>> = _configs.asStateFlow()

    private val _runningConfigs = MutableStateFlow<Set<String>>(emptySet())
    val runningConfigs: StateFlow<Set<String>> = _runningConfigs.asStateFlow()

    private val _schedule = MutableStateFlow(OasScheduleSnapshot(null, emptyList(), emptyList()))
    val schedule: StateFlow<OasScheduleSnapshot> = _schedule.asStateFlow()

    private val _taskNames = MutableStateFlow<Map<String, String>>(emptyMap())
    val taskNames: StateFlow<Map<String, String>> = _taskNames.asStateFlow()

    private val _stats = MutableStateFlow<OasStatsSnapshot?>(null)
    val stats: StateFlow<OasStatsSnapshot?> = _stats.asStateFlow()

    private val _connected = MutableStateFlow(false)
    val connected: StateFlow<Boolean> = _connected.asStateFlow()

    private val _error = MutableStateFlow<String?>(null)
    val error: StateFlow<String?> = _error.asStateFlow()

    private var pollJob: Job? = null

    fun start() {
        if (pollJob?.isActive == true) return
        pollJob = scope.launch(AppDispatchers.IO) {
            while (isActive) {
                refresh()
                delay(3_500L)
            }
        }
    }

    fun clearError() {
        _error.value = null
    }

    suspend fun selectConfig(name: String) {
        _selectedConfig.value = name
        _error.value = null
        refresh()
    }

    suspend fun refresh() {
        try {
            val snap = api.getConfigs()
            _configs.value = snap.configs
            _runningConfigs.value = snap.running
            val active = resolveConfig(snap.configs, snap.running)
            _selectedConfig.value = active
            if (active != null) {
                val lang = if (Locale.getDefault().language.startsWith("zh")) "zh-CN" else "en-US"
                if (_taskNames.value.isEmpty()) {
                    runCatching { api.getTaskNames(active, lang) }.onSuccess {
                        if (it.isNotEmpty()) _taskNames.value = it
                    }
                }
                _schedule.value = api.getSchedule(active)
                runCatching { api.getStats(active) }.onSuccess { _stats.value = it }
            }
            _connected.value = true
            _error.value = null
        } catch (e: Exception) {
            _connected.value = false
            Timber.d(e, "OAS panel refresh failed")
        }
    }

    /** 仅拉取调度队列快照，供前台轮询当前任务使用，避免重复请求配置与统计。 */
    suspend fun refreshSchedule() {
        val active = _selectedConfig.value ?: return
        try {
            _schedule.value = api.getSchedule(active)
        } catch (e: Exception) {
            Timber.d(e, "OAS schedule poll failed")
        }
    }

    suspend fun createNewConfig(template: String = "template"): Boolean = try {
        val name = api.newConfigName()
        api.createConfig(name, template)
        _selectedConfig.value = name
        refresh()
        true
    } catch (e: Exception) {
        Timber.w(e, "create config failed")
        _error.value = e.message ?: "新建配置失败"
        false
    }

    suspend fun renameCurrentConfig(oldName: String, newName: String): Boolean = try {
        api.renameConfig(oldName, newName)
        if (_selectedConfig.value == oldName) _selectedConfig.value = newName
        refresh()
        true
    } catch (e: Exception) {
        Timber.w(e, "rename config failed")
        _error.value = e.message ?: "重命名配置失败"
        false
    }

    suspend fun deleteConfig(name: String): Boolean = try {
        api.deleteConfig(name)
        if (_selectedConfig.value == name) _selectedConfig.value = null
        refresh()
        true
    } catch (e: Exception) {
        Timber.w(e, "delete config failed")
        _error.value = e.message ?: "删除配置失败"
        false
    }

    suspend fun loadTaskArgs(task: String): JSONObject? {
        val cfg = _selectedConfig.value ?: return null
        return try {
            api.getTaskArgs(cfg, task)
        } catch (e: Exception) {
            _error.value = e.message ?: "读取任务参数失败"
            null
        }
    }

    suspend fun updateArg(task: String, group: String, arg: String, types: String, value: String): Boolean {
        val cfg = _selectedConfig.value ?: return false
        return try {
            val ok = api.setArgValue(cfg, task, group, arg, types, value)
            if (ok) refresh() else _error.value = "服务端拒绝了这个改动"
            ok
        } catch (e: Exception) {
            _error.value = e.message ?: "保存失败"
            false
        }
    }

    suspend fun runTaskNow(task: String): Boolean {
        val cfg = _selectedConfig.value ?: return false
        val nowStr = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(Date())
        return try {
            runCatching { api.setArgValue(cfg, task, "scheduler", "enable", "boolean", "true") }
            val synced = runCatching { api.syncNextRun(cfg, task, nowStr) }.getOrDefault(false)
            val ok = if (synced) true else api.setArgValue(cfg, task, "scheduler", "next_run", "date_time", nowStr)
            if (ok) refresh()
            ok
        } catch (e: Exception) {
            _error.value = e.message ?: "触发任务失败"
            false
        }
    }

    suspend fun syncTaskNextRun(task: String, targetDt: String = ""): Boolean {
        val cfg = _selectedConfig.value ?: return false
        return try {
            val synced = runCatching { api.syncNextRun(cfg, task, targetDt) }.getOrDefault(false)
            val ok = if (synced) {
                true
            } else {
                val fallbackDt = targetDt.ifBlank {
                    SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(Date(System.currentTimeMillis() + 30 * 60_000L))
                }
                api.setArgValue(cfg, task, "scheduler", "next_run", "date_time", fallbackDt)
            }
            if (ok) refresh()
            ok
        } catch (e: Exception) {
            _error.value = e.message ?: "更新时间失败"
            false
        }
    }

    fun taskDisplayName(command: String): String = _taskNames.value[command] ?: command

    private fun resolveConfig(available: List<String>, running: Set<String>): String? {
        val current = _selectedConfig.value
        if (current != null && current in available) return current
        val runningFirst = running.firstOrNull { it in available }
        if (runningFirst != null) return runningFirst
        return available.firstOrNull()
    }
}
