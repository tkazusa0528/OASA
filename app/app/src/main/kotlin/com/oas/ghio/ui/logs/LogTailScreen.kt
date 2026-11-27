package com.oas.ghio.ui.logs

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.oas.ghio.R
import com.oas.ghio.log.LogExportService
import com.oas.ghio.log.LogTailViewModel
import com.oas.ghio.theme.AppTokens
import com.oas.ghio.theme.AzurPilotTheme
import com.oas.ghio.ui.ksu.AppIcon as Icon
import com.oas.ghio.ui.ksu.AppText as Text
import com.oas.ghio.ui.ksu.AppTextButton as TextButton
import java.io.File
import kotlinx.coroutines.launch
import org.koin.androidx.compose.koinViewModel
import org.koin.compose.koinInject

/**
 * 渲染尾部加载日志查看器（带顶栏的整页）：启动器日志与 AzurPilot 日志 txt 共用
 *
 * [file] 为 null（路径解析失败/已不存在）直接显示缺失态
 *
 * Renders the tail-loading log viewer (full page with a top bar); shared by the launcher logs and
 * AzurPilot txt logs.
 *
 * A null [file] (path resolution failed / file gone) shows the missing state directly.
 *
 * @param file 要查看的日志文件；null 走缺失态 / log file to view; null shows the missing state
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LogTailScreen(
    title: String,
    file: File?,
    onBack: () -> Unit,
    viewModel: LogTailViewModel = koinViewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    com.oas.ghio.ui.ksu.AppPageScaffold(
        title = title,
        onBack = onBack,
        actions = {
            if (file != null) {
                LogFileActionButtons(file = file, lines = state.lines)
            }
        },
    ) { padding ->
        if (file == null) {
            LogTailMessage(
                textRes = R.string.log_tail_missing,
                modifier = Modifier.fillMaxSize().padding(padding),
            )
        } else {
            LogTailContent(
                file = file,
                modifier = Modifier.fillMaxSize().padding(padding),
                viewModel = viewModel,
            )
        }
    }
}

/**
 * 顶栏共用的单份日志复制/分享操作（按天日志、启动器日志与错误现场共用）
 *
 * Shared top-bar copy/share actions for a single log file.
 */
@Composable
internal fun LogFileActionButtons(
    file: File,
    lines: List<String>,
    exportService: LogExportService = koinInject(),
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val shareTitle = stringResource(R.string.oas_log_share)
    val shareFailed = stringResource(R.string.oas_log_share_failed)
    val copiedText = stringResource(R.string.log_viewer_copied)
    if (lines.isNotEmpty()) {
        IconButton(onClick = {
            val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            cm.setPrimaryClip(ClipData.newPlainText(file.name, lines.joinToString("\n")))
            Toast.makeText(context, copiedText, Toast.LENGTH_SHORT).show()
        }) {
            Icon(
                imageVector = Icons.Outlined.ContentCopy,
                contentDescription = stringResource(R.string.log_viewer_copy),
            )
        }
    }
    IconButton(onClick = {
        scope.launch {
            val intent = exportService.shareFileIntent(file)
            if (intent == null) {
                Toast.makeText(context, shareFailed, Toast.LENGTH_SHORT).show()
            } else {
                context.startActivity(Intent.createChooser(intent, shareTitle))
            }
        }
    }) {
        Icon(
            imageVector = Icons.Outlined.Share,
            contentDescription = shareTitle,
        )
    }
}

/**
 * 查看器正文（无顶栏）：打开读最后 ~500KB，顶部「加载更早」每次再往前 500KB
 *
 * 长行换行，不挂横向滚动：`LazyColumn` 外面套 `horizontalScroll` 时列表宽度取的是当前可见的 最长一行，竖向一滑宽度就变、横向偏移跟着被夹一次，真机上卡到滑不动
 *
 * Renders the viewer body (no top bar): opens reading the last ~500KB, and the "load earlier"
 * button at the top walks 500KB further back each time.
 *
 * Long lines wrap; no horizontal scrolling: wrapping `LazyColumn` in `horizontalScroll` sizes the
 * list to the longest currently visible line, so a vertical flick changes the width and clamps the
 * horizontal offset once per scroll — on real devices it jams until it cannot move.
 */
@Composable
fun LogTailContent(
    file: File,
    modifier: Modifier = Modifier,
    viewModel: LogTailViewModel = koinViewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    LaunchedEffect(file) { viewModel.load(file.absolutePath) }

    when {
        state.loading -> LogTailMessage(textRes = R.string.common_loading, modifier = modifier)
        state.missing -> LogTailMessage(textRes = R.string.log_tail_missing, modifier = modifier)
        state.lines.isEmpty() ->
            LogTailMessage(textRes = R.string.log_tail_empty, modifier = modifier)
        else -> {
            // 在列表外算一次：给 Text 传 fontFamily 会每行每次重组合成一份新 TextStyle
            // 字号走 bodySmall：日志是要逐行读的正文，labelSmall 那档小得只剩模糊的灰点
            val lineStyle =
                MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace)
            val errorColor = MaterialTheme.colorScheme.error
            val warningColor = AzurPilotTheme.palette.warning

            SelectionContainer(modifier = modifier) {
                LazyColumn(
                    modifier = Modifier.fillMaxSize().padding(horizontal = AppTokens.Spacing.lg),
                    verticalArrangement = Arrangement.spacedBy(AppTokens.Spacing.xxs),
                    contentPadding = PaddingValues(vertical = AppTokens.Spacing.lg),
                ) {
                    if (state.hasMore) {
                        item(key = "load_earlier") {
                            TextButton(
                                onClick = { viewModel.loadEarlier() },
                                enabled = !state.loadingEarlier,
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Text(
                                    text =
                                        stringResource(
                                            if (state.loadingEarlier) R.string.common_loading
                                            else R.string.log_tail_load_earlier
                                        )
                                )
                            }
                        }
                    }
                    // 行序固定（只读快照），索引就是稳定 key
                    itemsIndexed(state.lines) { _, line ->
                        Text(
                            text = line,
                            style = lineStyle,
                            color = logLineColor(line, errorColor, warningColor),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun LogTailMessage(textRes: Int, modifier: Modifier = Modifier) {
    Box(
        modifier = modifier.padding(AppTokens.Spacing.lg),
        contentAlignment = Alignment.TopStart,
    ) {
        Text(
            text = stringResource(textRes),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}
