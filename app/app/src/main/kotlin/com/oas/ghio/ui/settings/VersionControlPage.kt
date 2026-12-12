package com.oas.ghio.ui.settings

import android.text.format.Formatter
import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Android
import androidx.compose.material.icons.outlined.Code
import androidx.compose.material.icons.outlined.Commit
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material.icons.outlined.Source
import androidx.compose.material.icons.outlined.SystemUpdate
import androidx.compose.material.icons.outlined.Terminal
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.oas.ghio.AppDispatchers
import com.oas.ghio.BuildConfig
import com.oas.ghio.R
import com.oas.ghio.oas.WebConsoleUpdater
import com.oas.ghio.oas.WebConsoleUpdateState
import com.oas.ghio.oas.WebConsoleVersion
import com.oas.ghio.proot.AzurPilotRunController
import com.oas.ghio.proot.HotUpdateCommit
import com.oas.ghio.proot.HotUpdateHistoryState
import com.oas.ghio.proot.HotUpdateState
import com.oas.ghio.proot.ProotHost
import com.oas.ghio.proot.ProotPhase
import com.oas.ghio.provision.AutoUpdateState
import com.oas.ghio.provision.ProvisionState
import com.oas.ghio.provision.RootfsProvisioner
import com.oas.ghio.provision.RuntimeAutoUpdater
import com.oas.ghio.theme.AppTokens
import com.oas.ghio.ui.components.AppActionLabel
import com.oas.ghio.ui.components.AppCard
import com.oas.ghio.ui.components.AppInfoRow
import com.oas.ghio.ui.components.AppLabeledControlRow
import com.oas.ghio.ui.components.AppSingleChoiceFlow
import com.oas.ghio.ui.components.AppSymbol
import com.oas.ghio.ui.components.AppSymbolIcon
import com.oas.ghio.ui.components.MirrorSourcePicker
import com.oas.ghio.ui.ksu.AppButton as Button
import com.oas.ghio.ui.ksu.AppDialog as AlertDialog
import com.oas.ghio.ui.ksu.AppHorizontalDivider as HorizontalDivider
import com.oas.ghio.ui.ksu.AppLinearProgressIndicator as LinearProgressIndicator
import com.oas.ghio.ui.ksu.AppOutlinedButton as OutlinedButton
import com.oas.ghio.ui.ksu.AppSwitch as Switch
import com.oas.ghio.ui.ksu.AppText as Text
import com.oas.ghio.ui.ksu.AppTextButton as TextButton
import com.oas.ghio.ui.ksu.AppTextField as OutlinedTextField
import com.oas.ghio.update.AppUpdateManager
import com.oas.ghio.update.ReleaseUrls
import com.oas.ghio.settings.AppSettingsManager
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.koin.compose.koinInject

/**
 * 映射后端 `/android/update/status` 的阶段枚举到用户可读文案（兼容旧版阶段字）。
 *
 * Maps backend hot-update phase identifiers to localized labels (keeping legacy phase names).
 */
@Composable
internal fun hotUpdatePhaseLabel(phase: String?): String? =
    when (phase) {
        "prepare" -> stringResource(R.string.settings_hot_update_phase_prepare)
        "clone", "git" -> stringResource(R.string.settings_hot_update_phase_clone)
        "swap" -> stringResource(R.string.settings_hot_update_phase_swap)
        "deps" -> stringResource(R.string.settings_hot_update_phase_deps)
        "done", "reload" -> stringResource(R.string.settings_hot_update_phase_done)
        "dist" -> stringResource(R.string.settings_hot_update_phase_dist)
        "manifest" -> stringResource(R.string.settings_hot_update_phase_manifest)
        else -> null
    }

/**
 * 每日自动更新整点选择对话框。
 *
 * Dialog picking the daily hour for automatic updates.
 */
@Composable
internal fun AutoUpdateHourDialog(
    selectedHour: Int,
    onSelect: (Int) -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.settings_auto_update_hour_dialog_title)) },
        text = {
            AppSingleChoiceFlow(
                options = (0..23).map { hour -> hour to String.format(Locale.US, "%02d:00", hour) },
                selected = selectedHour,
                onSelect = onSelect,
            )
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(android.R.string.cancel))
            }
        },
    )
}

/**
 * 版本与更新中心：集中展示 App APK、OAS 源码、网页控制台与 Runtime 运行环境的当前版本，
 * 并提供手动检查与更新入口。
 *
 * Version & Update Center: displays current versions and manual update controls for the Android
 * APK, OAS source hot-update, web console, and the Rootfs Runtime.
 */
@Composable
fun VersionControlPage(
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    settings: AppSettingsManager = koinInject(),
    updateManager: AppUpdateManager = koinInject(),
    provisioner: RootfsProvisioner = koinInject(),
    autoUpdater: RuntimeAutoUpdater = koinInject(),
    runController: AzurPilotRunController = koinInject(),
    prootHost: ProotHost = koinInject(),
) {
    val scope = rememberCoroutineScope()
    val context = LocalContext.current

    val updateState by updateManager.state.collectAsStateWithLifecycle()
    val provisionState by provisioner.state.collectAsStateWithLifecycle()
    val runtimeCheck by provisioner.updateCheck.collectAsStateWithLifecycle()
    val autoUpdateState by autoUpdater.state.collectAsStateWithLifecycle()
    val autoUpdateBusy by autoUpdater.busy.collectAsStateWithLifecycle()

    val hotUpdate by runController.hotUpdate.collectAsStateWithLifecycle()
    val hotUpdateChecking by runController.hotUpdateChecking.collectAsStateWithLifecycle()
    val hotHistory by runController.hotUpdateHistory.collectAsStateWithLifecycle()
    val prootState by prootHost.state.collectAsStateWithLifecycle()

    val hotUpdateEnabled by settings.hotUpdateEnabled.collectAsStateWithLifecycle()
    val autoUpdateHour by settings.autoUpdateHour.collectAsStateWithLifecycle()
    val githubMirror by settings.githubMirror.collectAsStateWithLifecycle()
    val githubMirrorCustom by settings.githubMirrorCustom.collectAsStateWithLifecycle()

    var showHourDialog by remember { mutableStateOf(false) }
    val diskOasCommit by produceState<String?>(null, provisionState, hotUpdate?.localHead) {
        value = withContext(AppDispatchers.IO) { provisioner.installedOasCommit() }
    }

    LaunchedEffect(Unit) {
        runController.refreshHotUpdate(forceRefresh = false)
        runController.refreshHotUpdateHistory()
    }

    val sessionBusy =
        prootState.phase == ProotPhase.PREPARING ||
            prootState.phase == ProotPhase.UPDATING ||
            prootState.phase == ProotPhase.STARTING

    SettingsSubPage(
        titleRes = R.string.settings_cat_version,
        onBack = onBack,
        modifier = modifier,
    ) {
        // 1. App 客户端（APK）当前版本与手动检查/安装
        AppCard(title = stringResource(R.string.version_section_app)) {
            AppInfoRow(
                label = stringResource(R.string.version_app_current),
                value = "${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})",
                icon = Icons.Outlined.Android,
                copyable = true,
            )
            updateState.latestVersionName?.let { latestName ->
                val latestCode = updateState.latestVersionCode
                val latestLabel = if (latestCode != null) "$latestName ($latestCode)" else latestName
                AppInfoRow(
                    label = stringResource(R.string.version_app_latest),
                    value = latestLabel,
                    icon = Icons.Outlined.SystemUpdate,
                )
            }
            val appStatusText = when {
                updateState.verifying -> stringResource(R.string.app_update_verifying)
                updateState.downloading -> stringResource(R.string.app_update_downloading)
                updateState.checking -> stringResource(R.string.version_app_checking)
                updateState.error != null ->
                    stringResource(R.string.app_update_error, updateState.error!!)
                updateState.available != null -> {
                    val avail = updateState.available!!
                    stringResource(R.string.version_app_available, avail.versionName, avail.versionCode)
                }
                updateState.checked -> stringResource(R.string.version_app_up_to_date)
                else -> null
            }
            if (appStatusText != null) {
                Text(
                    text = appStatusText,
                    style = MaterialTheme.typography.bodySmall,
                    color = if (updateState.error != null) MaterialTheme.colorScheme.error
                    else MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (updateState.downloading && updateState.totalBytes > 0L) {
                val fraction = (updateState.downloadedBytes.toFloat() / updateState.totalBytes.toFloat())
                    .coerceIn(0f, 1f)
                val percent = (fraction * 100f).toInt()
                LinearProgressIndicator(
                    progress = { fraction },
                    modifier = Modifier.fillMaxWidth(),
                )
                Text(
                    text = stringResource(
                        R.string.app_update_progress,
                        percent,
                        Formatter.formatFileSize(context, updateState.downloadedBytes),
                        Formatter.formatFileSize(context, updateState.totalBytes),
                    ),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(AppTokens.Spacing.sm),
            ) {
                OutlinedButton(
                    onClick = updateManager::check,
                    enabled = !updateState.checking && !updateState.downloading,
                ) {
                    AppActionLabel(
                        AppSymbol.Refresh,
                        stringResource(R.string.settings_app_check),
                        busy = updateState.checking,
                    )
                }
                if (updateState.available != null) {
                    Button(
                        onClick = updateManager::downloadAndInstall,
                        enabled = !updateState.downloading,
                    ) {
                        AppActionLabel(
                            AppSymbol.Download,
                            stringResource(R.string.app_update_install),
                            busy = updateState.downloading,
                        )
                    }
                }
            }
        }

        // 2. OAS 源码热更新
        OasHotUpdateCard(
            hot = hotUpdate,
            fallbackLocalCommit = diskOasCommit,
            checking = hotUpdateChecking,
            hotUpdateEnabled = hotUpdateEnabled,
            autoUpdateHour = autoUpdateHour,
            sessionBusy = sessionBusy,
            onToggleHotUpdate = { enabled ->
                scope.launch { settings.setHotUpdateEnabled(enabled) }
            },
            onOpenHourDialog = { showHourDialog = true },
            onCheck = {
                runController.refreshHotUpdate(true)
                runController.refreshHotUpdateHistory()
            },
            onApply = { runController.applyHotUpdate() },
            onRestartOas = { runController.restartOas() },
            onSaveSource = { repo, branch, keepLocalChanges ->
                scope.launch(AppDispatchers.IO) {
                    val err = runController.saveUpdateSource(repo, branch, keepLocalChanges)
                    if (err == null) {
                        runController.refreshHotUpdateHistory(repo, branch)
                    }
                    withContext(Dispatchers.Main) {
                        Toast.makeText(
                            context,
                            err ?: context.getString(R.string.oas_saved),
                            Toast.LENGTH_SHORT,
                        ).show()
                    }
                }
            },
        )

        // 3. OAS 本地与远端提交记录
        OasCommitHistoryCard(
            history = hotHistory,
            enabled = hotUpdate != null,
            onRefresh = {
                runController.refreshHotUpdateHistory(
                    repo = hotUpdate?.repo.orEmpty(),
                    branch = hotUpdate?.branch.orEmpty(),
                )
            },
        )

        // 4. 网页控制台沿用 App 版本卡片的展示和操作组件。
        WebConsoleVersionCard(provisionState = provisionState)

        // 5. Runtime 运行环境与下载源
        AppCard(title = stringResource(R.string.version_section_runtime)) {
            val installedVersion = runtimeCheck.installedVersion
            AppInfoRow(
                label = stringResource(R.string.settings_runtime_installed),
                value = installedVersion ?: stringResource(R.string.settings_runtime_unknown),
                icon = Icons.Outlined.Terminal,
                copyable = installedVersion != null,
            )
            runtimeCheck.latestVersion?.let { latest ->
                AppInfoRow(
                    label = stringResource(R.string.settings_runtime_latest),
                    value = latest,
                    icon = Icons.Outlined.SystemUpdate,
                )
            }
            if (runtimeCheck.checked) {
                val status = when {
                    runtimeCheck.error != null ->
                        stringResource(R.string.settings_runtime_check_failed, runtimeCheck.error!!)
                    runtimeCheck.latestVersion != null && !runtimeCheck.available ->
                        stringResource(R.string.settings_runtime_current)
                    runtimeCheck.latestVersion != null && runtimeCheck.commitOnly ->
                        stringResource(R.string.settings_runtime_commit_only)
                    runtimeCheck.latestVersion != null ->
                        stringResource(R.string.settings_runtime_new_version)
                    else -> stringResource(R.string.version_runtime_no_release)
                }
                Text(
                    text = status,
                    style = MaterialTheme.typography.bodySmall,
                    color = if (runtimeCheck.error != null) MaterialTheme.colorScheme.error
                    else MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            when (val autoState = autoUpdateState) {
                is AutoUpdateState.Checking ->
                    Text(
                        text = stringResource(R.string.settings_runtime_checking),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                is AutoUpdateState.Downloading -> {
                    Text(
                        text = stringResource(R.string.version_runtime_updating),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    if (autoState.total > 0L) {
                        LinearProgressIndicator(
                            progress = {
                                (autoState.done.toFloat() / autoState.total.toFloat()).coerceIn(0f, 1f)
                            },
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }
                is AutoUpdateState.Extracting -> {
                    Text(
                        text = stringResource(R.string.version_runtime_updating),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    if (autoState.total > 0L) {
                        LinearProgressIndicator(
                            progress = {
                                (autoState.done.toFloat() / autoState.total.toFloat()).coerceIn(0f, 1f)
                            },
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }
                AutoUpdateState.Suspending,
                AutoUpdateState.Swapping,
                AutoUpdateState.Verifying,
                is AutoUpdateState.RollingBack -> {
                    Text(
                        text = stringResource(R.string.version_runtime_updating),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                }
                is AutoUpdateState.Completed ->
                    Text(
                        text = stringResource(R.string.version_runtime_update_done, autoState.version),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.primary,
                    )
                is AutoUpdateState.Failed ->
                    Text(
                        text = stringResource(
                            if (autoState.rolledBack) R.string.version_runtime_update_rolled_back
                            else R.string.version_runtime_update_failed,
                            autoState.reason,
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                AutoUpdateState.Idle -> Unit
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(AppTokens.Spacing.sm),
            ) {
                OutlinedButton(
                    onClick = provisioner::checkForUpdates,
                    enabled = !runtimeCheck.checking && !autoUpdateBusy && provisionState is ProvisionState.Ready,
                ) {
                    AppActionLabel(
                        AppSymbol.Refresh,
                        stringResource(
                            if (runtimeCheck.checking) R.string.settings_runtime_checking
                            else R.string.settings_runtime_check
                        ),
                        busy = runtimeCheck.checking,
                    )
                }
                if (runtimeCheck.available) {
                    Button(
                        onClick = { scope.launch { autoUpdater.checkAndApplyUpdate(force = true) } },
                        enabled = !autoUpdateBusy && provisionState is ProvisionState.Ready,
                    ) {
                        AppActionLabel(
                            AppSymbol.Update,
                            stringResource(R.string.version_runtime_update_now),
                            busy = autoUpdateBusy,
                        )
                    }
                }
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            Text(
                text = stringResource(R.string.settings_github_mirror),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            MirrorSourcePicker(
                selected = githubMirror,
                onSelect = { mirror -> scope.launch { settings.setGithubMirror(mirror) } },
            )
            if (githubMirror == ReleaseUrls.CUSTOM) {
                var customDraft by remember(githubMirrorCustom) { mutableStateOf(githubMirrorCustom) }
                OutlinedTextField(
                    value = customDraft,
                    onValueChange = { customDraft = it },
                    labelText = stringResource(R.string.settings_mirror_custom_hint),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                TextButton(
                    enabled = customDraft != githubMirrorCustom,
                    onClick = { scope.launch { settings.setGithubMirrorCustom(customDraft) } },
                ) {
                    AppActionLabel(AppSymbol.Save, stringResource(R.string.settings_mirror_custom_save))
                }
            }
        }
    }

    if (showHourDialog) {
        AutoUpdateHourDialog(
            selectedHour = autoUpdateHour,
            onSelect = { hour ->
                scope.launch { settings.setAutoUpdateHour(hour) }
                showHourDialog = false
            },
            onDismiss = { showHourDialog = false },
        )
    }
}

/**
 * OAS 源码热更新卡片：展示当前/远端 commit、更新阶段、开关、仓库分支配置及手动更新按钮。
 *
 * OAS source hot-update card shared between VersionControlPage and UpdaterPage.
 */
@Composable
internal fun OasHotUpdateCard(
    hot: HotUpdateState?,
    checking: Boolean,
    hotUpdateEnabled: Boolean?,
    autoUpdateHour: Int?,
    sessionBusy: Boolean,
    onToggleHotUpdate: ((Boolean) -> Unit)?,
    onOpenHourDialog: (() -> Unit)?,
    onCheck: () -> Unit,
    onApply: () -> Unit,
    onRestartOas: () -> Unit,
    onSaveSource: (repo: String, branch: String, keepLocalChanges: Boolean?) -> Unit,
    fallbackLocalCommit: String? = null,
) {
    val displayedLocalCommit = hot?.localHead?.takeIf { it.isNotBlank() } ?: fallbackLocalCommit
    AppCard(title = stringResource(R.string.version_section_oas)) {
        AppInfoRow(
            label = stringResource(R.string.version_oas_local_commit),
            value = displayedLocalCommit?.take(12) ?: stringResource(R.string.settings_runtime_unknown),
            icon = Icons.Outlined.Commit,
            copyable = !displayedLocalCommit.isNullOrBlank(),
        )
        AppInfoRow(
            label = stringResource(R.string.version_oas_remote_commit),
            value = hot?.upstreamHead?.take(12) ?: stringResource(R.string.settings_runtime_unknown),
            icon = Icons.Outlined.SystemUpdate,
            copyable = !hot?.upstreamHead.isNullOrBlank(),
        )
        hot?.branch?.takeIf { it.isNotBlank() }?.let { branch ->
            AppInfoRow(
                label = stringResource(R.string.version_oas_branch),
                value = branch,
                icon = Icons.Outlined.Source,
            )
        }

        val phaseText = hotUpdatePhaseLabel(hot?.phase)
        when {
            hot == null ->
                Text(
                    text = stringResource(R.string.settings_hot_update_unreachable),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            hot.busy ->
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(AppTokens.Spacing.sm),
                ) {
                    AppSymbolIcon(
                        symbol = if (hot.phase == "clone" || hot.phase == "git") AppSymbol.Download else AppSymbol.Update,
                        modifier = Modifier.size(AppTokens.IconSize.md),
                        tint = MaterialTheme.colorScheme.primary,
                        loop = true,
                    )
                    Text(
                        text = if (phaseText != null) {
                            stringResource(R.string.settings_hot_update_updating, phaseText)
                        } else {
                            stringResource(R.string.home_updating_title)
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            hot.requiresRuntimeUpdate ->
                Text(
                    text = stringResource(R.string.version_oas_requires_runtime),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                )
            hot.error.isNotEmpty() ->
                Text(
                    text = stringResource(R.string.settings_hot_update_failed, hot.error),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                )
            hot.available ->
                Text(
                    text = stringResource(
                        R.string.settings_hot_update_available,
                        hot.upstreamHead?.take(12) ?: "",
                    ),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.primary,
                )
            !hot.enabled ->
                Text(
                    text = stringResource(R.string.settings_hot_update_disabled),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            !hot.distReady ->
                Text(
                    text = stringResource(R.string.settings_hot_update_wait_build),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            else ->
                Text(
                    text = stringResource(R.string.settings_hot_update_latest),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(AppTokens.Spacing.sm),
        ) {
            OutlinedButton(
                onClick = onCheck,
                enabled = !checking && hot?.busy != true,
            ) {
                AppActionLabel(
                    AppSymbol.Refresh,
                    stringResource(R.string.settings_hot_update_check),
                    busy = checking,
                )
            }
            Button(
                onClick = onApply,
                enabled = hot != null && hot.available && !hot.busy,
            ) {
                AppActionLabel(
                    AppSymbol.Update,
                    stringResource(R.string.settings_hot_update_apply),
                    busy = hot?.busy == true,
                )
            }
            TextButton(
                onClick = onRestartOas,
                enabled = hot != null && !sessionBusy && hot.busy != true,
            ) {
                Text(stringResource(R.string.settings_oas_restart))
            }
        }

        if (hotUpdateEnabled != null && onToggleHotUpdate != null) {
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            AppLabeledControlRow(
                label = stringResource(R.string.settings_hot_update),
                trailing = {
                    Switch(
                        checked = hotUpdateEnabled,
                        onCheckedChange = onToggleHotUpdate,
                    )
                },
                icon = Icons.Outlined.SystemUpdate,
                iconActive = hotUpdateEnabled,
            )
            Text(
                text = stringResource(R.string.settings_hot_update_desc),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (hotUpdateEnabled && autoUpdateHour != null && onOpenHourDialog != null) {
                AppLabeledControlRow(
                    label = stringResource(R.string.settings_auto_update_hour),
                    trailing = {
                        TextButton(onClick = onOpenHourDialog) {
                            Text(
                                stringResource(
                                    R.string.settings_auto_update_hour_format,
                                    autoUpdateHour,
                                )
                            )
                        }
                    },
                    icon = Icons.Outlined.Schedule,
                )
            }
        }

        var repoDraft by remember(hot?.repo) {
            mutableStateOf(
                hot?.repo?.ifBlank { "https://github.com/tkazusa0528/OnmyojiAutoScript-Android" }
                    ?: "https://github.com/tkazusa0528/OnmyojiAutoScript-Android"
            )
        }
        var branchDraft by remember(hot?.branch) {
            mutableStateOf(hot?.branch?.ifBlank { "self" } ?: "self")
        }
        var keepLocalDraft by remember(hot?.keepLocalChanges) {
            mutableStateOf(hot?.keepLocalChanges ?: false)
        }

        if (hot != null) {
            AppLabeledControlRow(
                label = stringResource(R.string.version_oas_keep_local),
                trailing = {
                    Switch(
                        checked = keepLocalDraft,
                        onCheckedChange = { checked ->
                            keepLocalDraft = checked
                            onSaveSource(repoDraft.trim(), branchDraft.trim(), checked)
                        },
                    )
                },
                icon = Icons.Outlined.Source,
                iconActive = keepLocalDraft,
            )
            Text(
                text = stringResource(R.string.version_oas_keep_local_desc),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        OutlinedTextField(
            value = repoDraft,
            onValueChange = { repoDraft = it },
            labelText = stringResource(R.string.version_oas_repo_label),
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        OutlinedTextField(
            value = branchDraft,
            onValueChange = { branchDraft = it },
            labelText = stringResource(R.string.version_oas_branch_label),
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        TextButton(
            onClick = { onSaveSource(repoDraft.trim(), branchDraft.trim(), keepLocalDraft) },
        ) {
            AppActionLabel(AppSymbol.Save, stringResource(R.string.version_oas_save_source))
        }
    }
}

/**
 * OAS 提交历史卡片：展示当前本地提交与 GitHub 远端最新提交列表。
 *
 * Commit history card showing local and upstream commits from `/android/update/history`.
 */
@Composable
internal fun OasCommitHistoryCard(
    history: HotUpdateHistoryState,
    enabled: Boolean,
    onRefresh: () -> Unit,
) {
    AppCard(title = stringResource(R.string.version_oas_history_title)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(AppTokens.Spacing.xs),
            ) {
                AppSymbolIcon(
                    symbol = AppSymbol.Refresh,
                    modifier = Modifier.size(AppTokens.IconSize.sm),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    loop = history.loading,
                )
                Text(
                    text = stringResource(R.string.version_oas_history_local) + " / " +
                        stringResource(R.string.version_oas_history_remote),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            TextButton(
                onClick = onRefresh,
                enabled = enabled && !history.loading,
            ) {
                AppActionLabel(
                    AppSymbol.Refresh,
                    stringResource(R.string.version_oas_history_refresh),
                    busy = history.loading,
                )
            }
        }

        if (history.error.isNotBlank()) {
            Text(
                text = history.error,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        if (history.remote.isNotEmpty()) {
            Text(
                text = stringResource(R.string.version_oas_history_remote),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.padding(top = AppTokens.Spacing.xs),
            )
            history.remote.take(10).forEachIndexed { index, commit ->
                if (index > 0) HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                HotCommitRow(commit)
            }
        }

        if (history.local.isNotEmpty()) {
            Text(
                text = stringResource(R.string.version_oas_history_local),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.secondary,
                modifier = Modifier.padding(top = AppTokens.Spacing.xs),
            )
            history.local.take(10).forEachIndexed { index, commit ->
                if (index > 0) HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                HotCommitRow(commit)
            }
        }

        if (history.loaded && history.local.isEmpty() && history.remote.isEmpty() && history.error.isBlank()) {
            Text(
                text = stringResource(R.string.version_oas_history_empty),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun HotCommitRow(commit: HotUpdateCommit) {
    Column(
        modifier = Modifier.fillMaxWidth().padding(vertical = AppTokens.Spacing.xs),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Row(
            horizontalArrangement = Arrangement.spacedBy(AppTokens.Spacing.sm),
            verticalAlignment = Alignment.Top,
        ) {
            Text(
                text = commit.shortHash.ifBlank { commit.hash.take(7) },
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.primary,
            )
            Text(
                text = commit.subject,
                style = MaterialTheme.typography.bodyMedium,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
        }
        val meta = listOf(commit.author, commit.date).filter { it.isNotBlank() }.joinToString(" · ")
        if (meta.isNotBlank()) {
            Text(
                text = meta,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/**
 * 网页控制台版本卡片，保留 Runtime 设置页原入口并共用更新状态。
 *
 * Web console version card sharing update state with the existing Runtime settings entry.
 */
@Composable
private fun WebConsoleVersionCard(
    provisionState: ProvisionState,
    updater: WebConsoleUpdater = koinInject(),
) {
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val state by updater.state.collectAsStateWithLifecycle()
    val check by updater.checkState.collectAsStateWithLifecycle()
    val installed by produceState<WebConsoleVersion?>(null, provisionState, state) {
        value = withContext(AppDispatchers.IO) { updater.installedVersion() }
    }
    val downloading = state as? WebConsoleUpdateState.Downloading
    val updating = downloading != null || state is WebConsoleUpdateState.Extracting
    val busy = updating || check.checking
    val unknown = stringResource(R.string.settings_runtime_unknown)
    fun versionLabel(version: WebConsoleVersion?): String =
        version?.commit?.take(12) ?: version?.version ?: version?.builtAt ?: unknown

    AppCard(title = stringResource(R.string.version_section_web)) {
        AppInfoRow(
            label = stringResource(R.string.version_web_current),
            value = versionLabel(installed),
            icon = Icons.Outlined.Code,
            copyable = installed?.commit != null,
        )
        AppInfoRow(
            label = stringResource(R.string.version_web_latest),
            value = versionLabel(check.latest),
            icon = Icons.Outlined.SystemUpdate,
            copyable = check.latest?.commit != null,
        )
        installed?.branch?.let { branch ->
            AppInfoRow(
                label = stringResource(R.string.version_web_branch),
                value = branch,
                icon = Icons.Outlined.Source,
            )
        }
        installed?.builtAt?.let { builtAt ->
            AppInfoRow(
                label = stringResource(R.string.version_web_built_at),
                value = builtAt,
                icon = Icons.Outlined.Schedule,
            )
        }
        val status = when {
            check.checking -> stringResource(R.string.version_web_checking)
            downloading != null -> stringResource(
                R.string.settings_web_console_update_downloading,
                Formatter.formatFileSize(context, downloading.doneBytes),
            )
            state is WebConsoleUpdateState.Extracting ->
                stringResource(R.string.settings_web_console_update_extracting)
            check.error != null -> stringResource(R.string.version_web_check_failed, check.error!!)
            state is WebConsoleUpdateState.Failed -> stringResource(
                R.string.settings_web_console_update_failed,
                (state as WebConsoleUpdateState.Failed).reason,
            )
            check.checked && check.latest?.commit == installed?.commit ->
                stringResource(R.string.version_web_up_to_date)
            check.checked -> stringResource(R.string.version_web_available)
            state is WebConsoleUpdateState.Done -> stringResource(R.string.settings_web_console_update_done)
            else -> stringResource(R.string.version_web_unchecked)
        }
        Text(
            text = status,
            style = MaterialTheme.typography.bodySmall,
            color = if (check.error != null || state is WebConsoleUpdateState.Failed)
                MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (updating || check.checking) {
            if (downloading != null && downloading.totalBytes > 0L) {
                LinearProgressIndicator(
                    progress = { (downloading.doneBytes.toFloat() / downloading.totalBytes).coerceIn(0f, 1f) },
                    modifier = Modifier.fillMaxWidth(),
                )
            } else {
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            }
        }
        // 纵向排列避免长译文和大字体挤出手机屏幕。
        Column(verticalArrangement = Arrangement.spacedBy(AppTokens.Spacing.sm)) {
            OutlinedButton(
                onClick = { scope.launch { updater.check() } },
                enabled = !busy,
            ) {
                AppActionLabel(
                    AppSymbol.Refresh,
                    stringResource(R.string.version_web_check),
                    busy = check.checking,
                )
            }
            if (updating || (check.checked && check.latest?.commit != installed?.commit)) {
                Button(
                    onClick = { scope.launch { updater.update() } },
                    enabled = !busy,
                ) {
                    AppActionLabel(
                        AppSymbol.Download,
                        stringResource(R.string.settings_web_console_update),
                        busy = updating,
                    )
                }
            }
        }
    }
}
