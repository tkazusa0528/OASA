package com.oas.ghio.ui.azurpilot.sections.settings

import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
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
import com.oas.ghio.proot.AzurPilotCommit
import com.oas.ghio.proot.AzurPilotRepository
import com.oas.ghio.proot.AzurPilotRunController
import com.oas.ghio.proot.ProotHost
import com.oas.ghio.proot.ProotPhase
import com.oas.ghio.settings.AppSettingsManager
import com.oas.ghio.theme.AppTokens
import com.oas.ghio.ui.azurpilot.ApKeyValueRow
import com.oas.ghio.ui.azurpilot.ApSectionColumn
import com.oas.ghio.ui.azurpilot.ApStatusPill
import com.oas.ghio.ui.components.AnimatedTransferIcon
import com.oas.ghio.ui.components.AppActionLabel
import com.oas.ghio.ui.components.AppCard
import com.oas.ghio.ui.components.AppSymbol
import com.oas.ghio.ui.components.ExpressiveLoadingIndicator
import com.oas.ghio.ui.components.TransferStage
import com.oas.ghio.ui.ksu.AppButton as Button
import com.oas.ghio.ui.ksu.AppHorizontalDivider as HorizontalDivider
import com.oas.ghio.ui.ksu.AppIcon as Icon
import com.oas.ghio.ui.ksu.AppOutlinedButton as OutlinedButton
import com.oas.ghio.ui.ksu.AppText as Text
import com.oas.ghio.ui.ksu.AppTextButton as TextButton
import com.oas.ghio.ui.settings.AutoUpdateHourDialog
import com.oas.ghio.ui.settings.OasCommitHistoryCard
import com.oas.ghio.ui.settings.OasHotUpdateCard
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.koin.compose.koinInject

/** 提交列表的分页大小 / The commit-list page size. */
private const val COMMIT_PAGE = 50

/**
 * 运行时更新
 *
 * Android 版的运行时**由宿主整包更新**（`managedByAndroid`），网关侧的 git 热更是有意关闭的，
 * 所以这里在那种情况下要把动作藏起来并说清原因——留一个按不动的按钮比没有按钮更糟。
 *
 * The runtime-updater page.
 *
 * On the Android build the runtime is **updated wholesale by the host** (`managedByAndroid`) and
 * the gateway-side git hot-update is deliberately disabled, so in that case the actions are hidden
 * with the reason spelled out — a button that does nothing is worse than no button.
 *
 * @param repository 网关仓库 / the gateway repository
 */
@Composable
fun UpdaterPage(
    repository: AzurPilotRepository,
    onOpenVersionControl: () -> Unit = {},
    runController: AzurPilotRunController = koinInject(),
    settings: AppSettingsManager = koinInject(),
    prootHost: ProotHost = koinInject(),
) {
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val updater by repository.updater.collectAsStateWithLifecycle()
    val hotUpdate by runController.hotUpdate.collectAsStateWithLifecycle()
    val hotUpdateChecking by runController.hotUpdateChecking.collectAsStateWithLifecycle()
    val hotHistory by runController.hotUpdateHistory.collectAsStateWithLifecycle()
    val prootState by prootHost.state.collectAsStateWithLifecycle()
    val hotUpdateEnabled by settings.hotUpdateEnabled.collectAsStateWithLifecycle()
    val autoUpdateHour by settings.autoUpdateHour.collectAsStateWithLifecycle()
    var showHourDialog by remember { mutableStateOf(false) }
    var commits by remember { mutableStateOf<List<AzurPilotCommit>>(emptyList()) }
    var total by remember { mutableStateOf(0) }
    var offset by remember { mutableStateOf(0) }

    LaunchedEffect(Unit) {
        repository.startUpdaterPolling()
        runController.refreshHotUpdate(forceRefresh = false)
        runController.refreshHotUpdateHistory()
    }
    DisposableEffect(Unit) {
        onDispose { repository.stopUpdaterPolling() }
    }

    LaunchedEffect(offset, updater?.localHead) {
        repository.updaterCommits(offset, COMMIT_PAGE)?.let {
            commits = it.entries
            total = it.total
        }
    }

    ApSectionColumn {
        AppCard(
            title = stringResource(R.string.ap_updater_status),
            modifier = Modifier,
        ) {
            val data = updater
            if (data == null) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.Center,
                ) {
                    ExpressiveLoadingIndicator()
                }
                return@AppCard
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(AppTokens.Spacing.sm),
            ) {
                ApStatusPill(
                    text = data.state,
                    container = MaterialTheme.colorScheme.secondaryContainer,
                    content = MaterialTheme.colorScheme.onSecondaryContainer,
                )
                if (data.busy) {
                    AnimatedTransferIcon(
                        stage = TransferStage.APPLY,
                        modifier = Modifier.size(AppTokens.IconSize.md),
                    )
                }
            }
            ApKeyValueRow(
                stringResource(R.string.ap_updater_local),
                data.localHead?.take(12) ?: "—",
            )
            ApKeyValueRow(
                stringResource(R.string.ap_updater_upstream),
                data.upstreamHead?.take(12) ?: "—",
            )
            ApKeyValueRow(stringResource(R.string.ap_updater_branch), data.branch)
            ApKeyValueRow(
                label = stringResource(R.string.ap_updater_divergence),
                value = stringResource(R.string.ap_updater_ahead_behind, data.ahead, data.behind),
            )
            if (data.error.isNotEmpty()) {
                Text(
                    text = data.error,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                )
            }
            if (data.managedByAndroid) {
                ApKeyValueRow(
                    stringResource(R.string.version_app_current),
                    "${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})",
                )
                Button(
                    onClick = onOpenVersionControl,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    AppActionLabel(AppSymbol.Update, stringResource(R.string.version_open_center))
                }
            } else {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(AppTokens.Spacing.sm),
                ) {
                    OutlinedButton(
                        enabled = !data.busy,
                        onClick = { repository.updaterAction("fetch") },
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Sync,
                            contentDescription = null,
                            modifier = Modifier.size(AppTokens.IconSize.sm),
                        )
                        Text(
                            text = stringResource(R.string.ap_updater_fetch),
                            modifier = Modifier.padding(start = AppTokens.Spacing.xs),
                        )
                    }
                    Button(
                        enabled = data.canApply,
                        onClick = { repository.updaterAction("apply") },
                    ) {
                        AppActionLabel(AppSymbol.Download, stringResource(R.string.ap_updater_apply))
                    }
                    if (data.canCancel) {
                        TextButton(onClick = { repository.updaterAction("cancel") }) {
                            Text(stringResource(R.string.ap_updater_cancel))
                        }
                    }
                }
            }
        }

        val sessionBusy =
            prootState.phase == ProotPhase.PREPARING ||
                prootState.phase == ProotPhase.UPDATING ||
                prootState.phase == ProotPhase.STARTING

        if (updater?.managedByAndroid == true) {
            OasHotUpdateCard(
                hot = hotUpdate,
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
        } else if (commits.isNotEmpty()) {
            AppCard(
                title = stringResource(R.string.ap_updater_commits, total),
                modifier = Modifier,
            ) {
                commits.forEachIndexed { index, commit ->
                    if (index > 0)
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    CommitRow(commit)
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(AppTokens.Spacing.sm),
                ) {
                    TextButton(
                        enabled = offset > 0,
                        onClick = { offset = (offset - COMMIT_PAGE).coerceAtLeast(0) },
                    ) {
                        Text(stringResource(R.string.ap_page_prev))
                    }
                    TextButton(
                        enabled = offset + COMMIT_PAGE < total,
                        onClick = { offset += COMMIT_PAGE },
                    ) {
                        Text(stringResource(R.string.ap_page_next))
                    }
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

/** 单条提交：短 SHA + 首行信息 + 作者与日期 / One commit: short SHA + first message line + author and date. */
@Composable
private fun CommitRow(commit: AzurPilotCommit) {
    Column(
        modifier = Modifier.fillMaxWidth().padding(vertical = AppTokens.Spacing.sm),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Row(
            horizontalArrangement = Arrangement.spacedBy(AppTokens.Spacing.sm),
            verticalAlignment = Alignment.Top,
        ) {
            Text(
                text = commit.sha.take(7),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.primary,
            )
            Text(
                text = commit.message.lineSequence().firstOrNull().orEmpty(),
                style = MaterialTheme.typography.bodyMedium,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
        }
        Text(
            text = "${commit.author} · ${commit.date}",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}
