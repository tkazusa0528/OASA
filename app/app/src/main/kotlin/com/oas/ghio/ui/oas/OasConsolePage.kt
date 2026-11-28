package com.oas.ghio.ui.oas

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Article
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.FilterChip
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.oas.ghio.R
import com.oas.ghio.oas.OasConsoleRepository
import com.oas.ghio.oas.OasScheduledTask
import com.oas.ghio.proot.AzurPilotRunController
import com.oas.ghio.proot.RuntimeConnection
import com.oas.ghio.ui.components.AppActionLabel
import com.oas.ghio.ui.components.AppCard
import com.oas.ghio.ui.components.AppInfoRow
import com.oas.ghio.ui.components.AppLabeledControlRow
import com.oas.ghio.ui.components.AppNavigationRow
import com.oas.ghio.ui.components.AppSymbol
import com.oas.ghio.ui.ksu.AppButton
import com.oas.ghio.ui.ksu.AppDialog
import com.oas.ghio.ui.ksu.AppIcon
import com.oas.ghio.ui.ksu.AppPageScaffold
import com.oas.ghio.ui.ksu.AppText
import com.oas.ghio.ui.ksu.AppTextButton
import com.oas.ghio.ui.ksu.AppTextField
import com.oas.ghio.ui.ksu.AppTonalButton
import com.oas.ghio.ui.navigation.AppRoute
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.koin.compose.koinInject

private enum class ConsoleTab(val title: String) {
    Queue("队列"),
    Tasks("全部任务"),
    Logs("实时日志"),
}

@Composable
fun OasConsolePage(
    active: Boolean,
    onNavigate: (AppRoute) -> Unit,
    modifier: Modifier = Modifier,
    onExportLogs: () -> Unit = {},
    repository: OasConsoleRepository = koinInject(),
    runController: AzurPilotRunController = koinInject(),
) {
    val configs by repository.configs.collectAsStateWithLifecycle()
    val runningConfigs by repository.runningConfigs.collectAsStateWithLifecycle()
    val selectedConfig by repository.selectedConfig.collectAsStateWithLifecycle()
    val schedule by repository.schedule.collectAsStateWithLifecycle()
    val taskNames by repository.taskNames.collectAsStateWithLifecycle()
    val connected by repository.connected.collectAsStateWithLifecycle()
    val error by repository.error.collectAsStateWithLifecycle()
    val runState by runController.state.collectAsStateWithLifecycle()

    val scope = rememberCoroutineScope()
    val uriHandler = LocalUriHandler.current
    val context = LocalContext.current

    var currentTab by rememberSaveable { mutableStateOf(ConsoleTab.Queue) }
    var showConfigMenu by remember { mutableStateOf(false) }
    var showRenameDialog by remember { mutableStateOf(false) }
    var showDeleteDialog by remember { mutableStateOf(false) }
    var searchQuery by rememberSaveable { mutableStateOf("") }
    val queueListState = rememberSaveable(saver = LazyListState.Saver) { LazyListState() }
    val tasksListState = rememberSaveable(saver = LazyListState.Saver) { LazyListState() }

    LaunchedEffect(active) {
        if (active) repository.refresh()
    }

    val activeCfg = selectedConfig ?: runState.selectedConfig
    val isCurrentRunning = activeCfg in runningConfigs || (runState.runnerAlive && runState.runningConfig == activeCfg)

    LaunchedEffect(active, isCurrentRunning, activeCfg) {
        if (!active || !isCurrentRunning) return@LaunchedEffect
        while (true) {
            delay(5_000L)
            repository.refreshSchedule()
        }
    }

    AppPageScaffold(
        title = stringResource(R.string.oas_console_title),
        modifier = modifier,
        actions = {
            IconButton(onClick = { onNavigate(AppRoute.OasWebGui) }) {
                AppIcon(Icons.Outlined.OpenInBrowser, contentDescription = "OASX WebUI")
            }
            IconButton(onClick = { onNavigate(AppRoute.OasEvents) }) {
                AppIcon(Icons.Outlined.BarChart, contentDescription = stringResource(R.string.oas_events_title))
            }
            IconButton(onClick = { onNavigate(AppRoute.AzurPilotLog) }) {
                AppIcon(Icons.AutoMirrored.Outlined.Article, contentDescription = stringResource(R.string.oas_runner_log_title))
            }
            IconButton(onClick = { scope.launch { repository.refresh() } }) {
                AppIcon(Icons.Outlined.Refresh, contentDescription = stringResource(R.string.oas_config_refresh))
            }
        },
    ) { insets ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(insets)
                .padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            // 配置与调度器主控卡片
            AppCard {
                AppLabeledControlRow(
                    label = "${stringResource(R.string.oas_config_label)}：$activeCfg" +
                        if (isCurrentRunning) " · ${stringResource(R.string.oas_config_running)}" else "",
                    icon = Icons.Outlined.FolderOpen,
                    iconActive = isCurrentRunning,
                    trailing = {
                        AppTextButton(onClick = { showConfigMenu = true }) {
                            AppText(stringResource(R.string.oas_config_switch))
                        }
                    },
                )
                if (!connected) {
                    AppText(
                        text = stringResource(R.string.oas_connecting),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                } else {
                    // /{script}/schedule 的 config_cache 未必填充 schedule.running，运行时兜底取 pending 首项
                    val curTaskItem = schedule.running ?: schedule.pending.firstOrNull()
                    val nextTaskItem = if (schedule.running != null) {
                        schedule.pending.firstOrNull() ?: schedule.waiting.firstOrNull()
                    } else {
                        schedule.pending.drop(1).firstOrNull() ?: schedule.waiting.firstOrNull()
                    }
                    val statusText = stringResource(
                        if (isCurrentRunning) R.string.oas_config_running else R.string.overlay_ball_idle,
                    )
                    val curLabel = if (curTaskItem != null) {
                        "${repository.taskDisplayName(curTaskItem.name)} ($statusText)"
                    } else {
                        statusText
                    }
                    val nextTask = nextTaskItem?.let {
                        val name = repository.taskDisplayName(it.name)
                        if (it.nextRun.isNotBlank()) "$name (${it.nextRun})" else name
                    }
                    AppText(
                        text = stringResource(R.string.oas_current_task, curLabel),
                        style = MaterialTheme.typography.bodyMedium,
                        color = if (isCurrentRunning) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                    )
                    AppText(
                        text = if (nextTask != null) stringResource(R.string.oas_next_task, nextTask)
                        else stringResource(R.string.oas_no_pending),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (error != null) {
                    AppText(
                        text = error.orEmpty(),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    if (isCurrentRunning) {
                        AppTonalButton(
                            onClick = {
                                runController.selectConfig(activeCfg)
                                runController.stopRunner()
                            },
                            enabled = !runState.busy,
                            modifier = Modifier.weight(1f),
                        ) {
                            AppIcon(Icons.Filled.Stop, contentDescription = null)
                            Spacer(Modifier.width(6.dp))
                            AppText(stringResource(R.string.oas_scheduler_stop))
                        }
                    } else {
                        AppButton(
                            onClick = {
                                runController.selectConfig(activeCfg)
                                runController.startRunner()
                            },
                            enabled = connected && !runState.busy,
                            modifier = Modifier.weight(1f),
                        ) {
                            AppIcon(Icons.Filled.PlayArrow, contentDescription = null)
                            Spacer(Modifier.width(6.dp))
                            AppText(stringResource(R.string.oas_scheduler_start))
                        }
                    }
                    AppTonalButton(
                        onClick = { onNavigate(AppRoute.OasTask("Script")) },
                        enabled = connected,
                    ) {
                        AppText(stringResource(R.string.oas_script_settings))
                    }
                }
            }

            // 子页切换行
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ConsoleTab.entries.forEach { tab ->
                    FilterChip(
                        selected = currentTab == tab,
                        onClick = { currentTab = tab },
                        label = { AppText(tab.title) },
                    )
                }
            }

            when (currentTab) {
                ConsoleTab.Queue -> QueueContent(
                    running = schedule.running,
                    pending = schedule.pending,
                    waiting = schedule.waiting,
                    displayName = repository::taskDisplayName,
                    onOpenTask = { onNavigate(AppRoute.OasTask(it)) },
                    onRunNow = { task ->
                        scope.launch {
                            if (repository.runTaskNow(task)) {
                                Toast.makeText(context, "已加入待执行队列：$task", Toast.LENGTH_SHORT).show()
                            }
                        }
                    },
                    listState = queueListState,
                    modifier = Modifier.weight(1f),
                )

                ConsoleTab.Tasks -> AllTasksContent(
                    taskNames = taskNames,
                    query = searchQuery,
                    onQueryChange = { searchQuery = it },
                    onOpenTask = { onNavigate(AppRoute.OasTask(it)) },
                    onRunNow = { task ->
                        scope.launch {
                            if (repository.runTaskNow(task)) {
                                Toast.makeText(context, "已设为立即执行：$task", Toast.LENGTH_SHORT).show()
                            }
                        }
                    },
                    listState = tasksListState,
                    modifier = Modifier.weight(1f),
                )

                ConsoleTab.Logs -> LiveLogContent(
                    script = activeCfg,
                    connected = connected,
                    repository = repository,
                    onExportLogs = onExportLogs,
                    onOpenFullLogs = { onNavigate(AppRoute.AzurPilotLog) },
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }

    if (showConfigMenu) {
        AppDialog(
            onDismissRequest = { showConfigMenu = false },
            title = { AppText(stringResource(R.string.oas_config_pick)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    configs.forEach { cfg ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    showConfigMenu = false
                                    runController.selectConfig(cfg)
                                    scope.launch { repository.selectConfig(cfg) }
                                }
                                .padding(vertical = 8.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            AppText(
                                text = cfg + if (cfg in runningConfigs) " (${stringResource(R.string.oas_config_running)})" else "",
                                color = if (cfg == activeCfg) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                            )
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        AppTextButton(onClick = {
                            showConfigMenu = false
                            scope.launch {
                                repository.createNewConfig()
                                repository.selectedConfig.value?.let(runController::selectConfig)
                            }
                        }) { AppText(stringResource(R.string.oas_config_new)) }
                        AppTextButton(onClick = {
                            showConfigMenu = false
                            showRenameDialog = true
                        }) { AppText(stringResource(R.string.oas_config_rename)) }
                        if (configs.size > 1) {
                            AppTextButton(onClick = {
                                showConfigMenu = false
                                showDeleteDialog = true
                            }) { AppText(stringResource(R.string.oas_config_delete)) }
                        }
                    }
                }
            },
            confirmButton = {
                AppTextButton(onClick = { showConfigMenu = false }) {
                    AppText(stringResource(R.string.common_close))
                }
            },
        )
    }

    if (showRenameDialog) {
        var newName by remember(activeCfg) { mutableStateOf(activeCfg) }
        AppDialog(
            onDismissRequest = { showRenameDialog = false },
            title = { AppText(stringResource(R.string.oas_config_rename_title)) },
            text = {
                AppTextField(
                    value = newName,
                    onValueChange = { newName = it },
                    labelText = stringResource(R.string.oas_config_rename_hint),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
            },
            confirmButton = {
                AppTextButton(
                    enabled = newName.isNotBlank() && newName != activeCfg,
                    onClick = {
                        val target = newName.trim()
                        showRenameDialog = false
                        scope.launch {
                            if (repository.renameCurrentConfig(activeCfg, target)) {
                                runController.selectConfig(target)
                            }
                        }
                    },
                ) { AppText(stringResource(R.string.dialog_confirm)) }
            },
            dismissButton = {
                AppTextButton(onClick = { showRenameDialog = false }) {
                    AppText(stringResource(R.string.dialog_cancel))
                }
            },
        )
    }

    if (showDeleteDialog) {
        AppDialog(
            onDismissRequest = { showDeleteDialog = false },
            title = { AppText(stringResource(R.string.oas_config_delete_title)) },
            text = { AppText(stringResource(R.string.oas_config_delete_message, activeCfg)) },
            confirmButton = {
                AppTextButton(onClick = {
                    showDeleteDialog = false
                    scope.launch {
                        if (isCurrentRunning) runController.stopRunner()
                        repository.deleteConfig(activeCfg)
                        repository.selectedConfig.value?.let(runController::selectConfig)
                    }
                }) { AppText(stringResource(R.string.oas_config_delete)) }
            },
            dismissButton = {
                AppTextButton(onClick = { showDeleteDialog = false }) {
                    AppText(stringResource(R.string.dialog_cancel))
                }
            },
        )
    }
}

@Composable
private fun QueueContent(
    running: OasScheduledTask?,
    pending: List<OasScheduledTask>,
    waiting: List<OasScheduledTask>,
    displayName: (String) -> String,
    onOpenTask: (String) -> Unit,
    onRunNow: (String) -> Unit,
    listState: LazyListState,
    modifier: Modifier = Modifier,
) {
    LazyColumn(
        state = listState,
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(10.dp),
        contentPadding = PaddingValues(bottom = 16.dp),
    ) {
        if (running != null) {
            item(key = "running") {
                AppCard(title = stringResource(R.string.oas_config_running)) {
                    AppNavigationRow(
                        label = displayName(running.name),
                        description = running.name,
                        icon = Icons.Filled.PlayArrow,
                        onClick = { onOpenTask(running.name) },
                    )
                }
            }
        }
        if (pending.isNotEmpty()) {
            item(key = "pending") {
                AppCard(title = "待执行 (${pending.size})") {
                    pending.forEach { item ->
                        AppNavigationRow(
                            label = displayName(item.name),
                            description = stringResource(R.string.oas_next_run, item.nextRun),
                            icon = Icons.Outlined.Schedule,
                            onClick = { onOpenTask(item.name) },
                        )
                    }
                }
            }
        }
        if (waiting.isNotEmpty()) {
            item(key = "waiting") {
                AppCard(title = "等待队列 (${waiting.size})") {
                    waiting.forEach { item ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { onOpenTask(item.name) }
                                .padding(vertical = 6.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(Modifier.weight(1f)) {
                                AppText(displayName(item.name), style = MaterialTheme.typography.bodyLarge)
                                AppText(
                                    stringResource(R.string.oas_next_run, item.nextRun),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            AppTextButton(onClick = { onRunNow(item.name) }) {
                                AppText(stringResource(R.string.oas_run_now))
                            }
                        }
                    }
                }
            }
        }
        if (running == null && pending.isEmpty() && waiting.isEmpty()) {
            item(key = "empty") {
                AppCard {
                    AppText(
                        stringResource(R.string.oas_no_pending),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

@Composable
private fun AllTasksContent(
    taskNames: Map<String, String>,
    query: String,
    onQueryChange: (String) -> Unit,
    onOpenTask: (String) -> Unit,
    onRunNow: (String) -> Unit,
    listState: LazyListState,
    modifier: Modifier = Modifier,
) {
    val entries = remember(taskNames, query) {
        val q = query.trim().lowercase()
        taskNames.entries.filter { (cmd, name) ->
            q.isEmpty() || cmd.lowercase().contains(q) || name.lowercase().contains(q)
        }
    }
    Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        AppTextField(
            value = query,
            onValueChange = onQueryChange,
            labelText = "搜索任务名称或标识…",
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        LazyColumn(
            state = listState,
            modifier = Modifier.weight(1f).fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(8.dp),
            contentPadding = PaddingValues(bottom = 16.dp),
        ) {
            items(entries, key = { it.key }) { (cmd, label) ->
                AppCard(contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp)) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onOpenTask(cmd) },
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f)) {
                            AppText(label, style = MaterialTheme.typography.bodyLarge)
                            AppText(
                                cmd,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        if (cmd != "Script" && cmd != "Restart") {
                            AppTextButton(onClick = { onRunNow(cmd) }) {
                                AppText(stringResource(R.string.oas_run_now))
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun LiveLogContent(
    script: String,
    connected: Boolean,
    repository: OasConsoleRepository,
    onExportLogs: () -> Unit,
    onOpenFullLogs: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val listState = rememberLazyListState()
    val lines = remember(script) { mutableStateListOf<String>() }
    var autoScroll by rememberSaveable { mutableStateOf(true) }

    LaunchedEffect(script, connected) {
        if (!connected || script.isBlank()) return@LaunchedEffect
        lines.clear()
        val window = runCatching { repository.api.getLogWindow(script, 500) }.getOrNull()
        if (window != null) {
            lines.addAll(window.lines)
            if (autoScroll && lines.isNotEmpty()) listState.scrollToItem(lines.lastIndex)
        }
        repository.api.streamLogs(script, window?.liveCursor).collect { nextLine ->
            lines.add(nextLine)
            while (lines.size > 1000) lines.removeAt(0)
            if (autoScroll && lines.isNotEmpty()) {
                listState.scrollToItem(lines.lastIndex)
            }
        }
    }

    Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            FilterChip(
                selected = autoScroll,
                onClick = { autoScroll = !autoScroll },
                label = { AppText(stringResource(R.string.oas_log_autoscroll)) },
            )
            AppTextButton(onClick = onExportLogs) {
                AppText(stringResource(R.string.oas_log_export))
            }
            AppTextButton(onClick = onOpenFullLogs) {
                AppText(stringResource(R.string.oas_log_open))
            }
            AppTextButton(onClick = {
                val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                cm.setPrimaryClip(ClipData.newPlainText("oas_log", lines.joinToString("\n")))
                Toast.makeText(context, context.getString(R.string.log_viewer_copied), Toast.LENGTH_SHORT).show()
            }) {
                AppText(stringResource(R.string.oas_log_copy))
            }
            AppTextButton(onClick = { lines.clear() }) {
                AppText(stringResource(R.string.oas_log_clear))
            }
        }
        AppCard(modifier = Modifier.weight(1f)) {
            if (lines.isEmpty()) {
                AppText(
                    stringResource(R.string.overlay_oas_log_empty),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else {
                SelectionContainer(modifier = Modifier.fillMaxSize()) {
                    LazyColumn(
                        state = listState,
                        modifier = Modifier.fillMaxSize(),
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        items(lines.size) { idx ->
                            AppText(
                                text = lines[idx],
                                style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun OasStatsScreen(
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    repository: OasConsoleRepository = koinInject(),
) {
    val stats by repository.stats.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    LaunchedEffect(Unit) { repository.refresh() }

    AppPageScaffold(
        title = stringResource(R.string.oas_events_title),
        onBack = onBack,
        modifier = modifier,
        actions = {
            IconButton(onClick = { scope.launch { repository.refresh() } }) {
                AppIcon(Icons.Outlined.Refresh, contentDescription = null)
            }
        },
    ) { insets ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(insets)
                .padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            contentPadding = PaddingValues(vertical = 12.dp),
        ) {
            item {
                AppText(
                    stringResource(R.string.oas_events_hint),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            val s = stats
            if (s == null || (s.totalTasks == 0 && s.totalBattles == 0 && s.tasks.isEmpty())) {
                item {
                    AppCard {
                        AppText(stringResource(R.string.oas_events_empty))
                    }
                }
            } else {
                item {
                    AppCard {
                        val hours = s.runtimeSeconds / 3600
                        val mins = (s.runtimeSeconds % 3600) / 60
                        AppInfoRow(stringResource(R.string.oas_stats_runtime), "${hours}h ${mins}m")
                        AppInfoRow(stringResource(R.string.oas_stats_tasks), s.totalTasks.toString())
                        AppInfoRow(stringResource(R.string.oas_stats_battles), s.totalBattles.toString())
                    }
                }
                if (s.tasks.isNotEmpty()) {
                    item {
                        AppCard(title = stringResource(R.string.oas_stats_section_tasks)) {
                            s.tasks.forEach { row ->
                                AppInfoRow(
                                    repository.taskDisplayName(row.task),
                                    "${stringResource(R.string.oas_stats_runs_fmt, row.runs)} · ${stringResource(R.string.oas_stats_battles_fmt, row.battles)}",
                                )
                            }
                        }
                    }
                }
                if (s.events.isNotEmpty()) {
                    item {
                        AppCard(title = stringResource(R.string.oas_stats_section_events)) {
                            s.events.forEach { ev ->
                                AppInfoRow(ev.time.ifEmpty { ev.kind }, ev.detail)
                            }
                        }
                    }
                }
            }
        }
    }
}
