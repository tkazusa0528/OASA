package com.oas.ghio.ui.oas

import android.widget.Toast
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.OpenInBrowser
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material3.Checkbox
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.oas.ghio.R
import com.oas.ghio.oas.OasConsoleRepository
import com.oas.ghio.ui.components.AppCard
import com.oas.ghio.ui.components.AppLabeledControlRow
import com.oas.ghio.ui.components.AppSwitchPreference
import com.oas.ghio.ui.ksu.AppDialog
import com.oas.ghio.ui.ksu.AppIcon
import com.oas.ghio.ui.ksu.AppPageScaffold
import com.oas.ghio.ui.ksu.AppText
import com.oas.ghio.ui.ksu.AppTextButton
import com.oas.ghio.ui.ksu.AppTextField
import com.oas.ghio.ui.ksu.AppTonalButton
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import org.koin.compose.koinInject
import java.util.Locale

private data class ArgItem(
    val groupKey: String,
    val argKey: String,
    val name: String,
    val help: String,
    val type: String,
    val value: String,
    val options: List<String>,
    val optionLabels: Map<String, String> = emptyMap(),
    val multiValues: List<String> = emptyList(),
)

private data class ArgGroup(
    val key: String,
    val title: String,
    val description: String,
    val items: List<ArgItem>,
)

@Composable
fun OasTaskScreen(
    taskName: String,
    onBack: () -> Unit,
    onOpenWebGui: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
    repository: OasConsoleRepository = koinInject(),
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var loading by remember(taskName) { mutableStateOf(true) }
    var groups by remember(taskName) { mutableStateOf<List<ArgGroup>>(emptyList()) }
    var reloadNonce by remember { mutableIntStateOf(0) }
    val listState = rememberLazyListState()

    LaunchedEffect(taskName, reloadNonce) {
        // 仅在首次加载（尚无分组数据）时显示占位，保存后静默刷新以保留当前滚动位置。
        if (groups.isEmpty()) {
            loading = true
        }
        val raw = repository.loadTaskArgs(taskName)
        if (raw != null) {
            groups = parseTaskGroups(raw)
        }
        loading = false
    }

    val isNonSchedulable = taskName == "Script" || taskName == "GlobalGame"

    AppPageScaffold(
        title = repository.taskDisplayName(taskName),
        onBack = onBack,
        modifier = modifier,
        actions = {
            if (onOpenWebGui != null) {
                IconButton(onClick = onOpenWebGui) {
                    AppIcon(Icons.Outlined.OpenInBrowser, contentDescription = "OASX WebUI")
                }
            }
        },
    ) { insets ->
        LazyColumn(
            state = listState,
            modifier = Modifier
                .fillMaxSize()
                .padding(insets)
                .padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            contentPadding = PaddingValues(vertical = 12.dp),
        ) {
            if (!isNonSchedulable) {
                item(key = "quick_actions") {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        AppTonalButton(
                            onClick = {
                                scope.launch {
                                    if (repository.runTaskNow(taskName)) {
                                        Toast.makeText(context, R.string.oas_saved, Toast.LENGTH_SHORT).show()
                                        reloadNonce++
                                    }
                                }
                            },
                            modifier = Modifier.weight(1f),
                        ) {
                            AppIcon(Icons.Outlined.PlayArrow, contentDescription = null)
                            Spacer(Modifier.width(4.dp))
                            AppText(stringResource(R.string.oas_run_now))
                        }
                        AppTonalButton(
                            onClick = {
                                scope.launch {
                                    if (repository.syncTaskNextRun(taskName, "")) {
                                        Toast.makeText(context, R.string.oas_saved, Toast.LENGTH_SHORT).show()
                                        reloadNonce++
                                    }
                                }
                            },
                            modifier = Modifier.weight(1f),
                        ) {
                            AppIcon(Icons.Outlined.Schedule, contentDescription = null)
                            Spacer(Modifier.width(4.dp))
                            AppText(stringResource(R.string.oas_wait_now))
                        }
                    }
                }
            }

            if (loading) {
                item(key = "loading") {
                    AppCard { AppText(stringResource(R.string.common_loading)) }
                }
            } else if (groups.isEmpty()) {
                item(key = "empty") {
                    AppCard { AppText(stringResource(R.string.oas_task_config_empty)) }
                }
            } else {
                items(groups, key = { it.key }) { group ->
                    AppCard(title = group.title) {
                        if (group.description.isNotBlank()) {
                            AppText(
                                group.description,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        group.items.forEach { item ->
                            ArgRowEditor(
                                item = item,
                                onOpenWebGui = onOpenWebGui,
                                onSave = { newType, newVal ->
                                    scope.launch {
                                        val ok = repository.updateArg(
                                            task = taskName,
                                            group = item.groupKey,
                                            arg = item.argKey,
                                            types = newType,
                                            value = newVal,
                                        )
                                        if (ok) {
                                            Toast.makeText(context, R.string.oas_saved, Toast.LENGTH_SHORT).show()
                                            reloadNonce++
                                        }
                                    }
                                },
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ArgRowEditor(
    item: ArgItem,
    onOpenWebGui: (() -> Unit)?,
    onSave: (types: String, value: String) -> Unit,
) {
    var showEditDialog by remember { mutableStateOf(false) }
    var showSelectDialog by remember { mutableStateOf(false) }
    var showMultiDialog by remember { mutableStateOf(false) }

    val isBoolean = item.type == "checkbox" || item.type == "boolean" ||
        ((item.value.equals("true", true) || item.value.equals("false", true)) && item.options.isEmpty() && item.type.isEmpty())

    when {
        item.type == "task_list" -> {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(enabled = onOpenWebGui != null) { onOpenWebGui?.invoke() }
                    .padding(vertical = 6.dp),
            ) {
                AppLabeledControlRow(
                    label = item.name,
                    trailing = {
                        AppText(
                            text = if (onOpenWebGui != null) "打开网页版编排" else item.value,
                            color = MaterialTheme.colorScheme.primary,
                            style = MaterialTheme.typography.bodyMedium,
                        )
                    },
                )
                if (item.help.isNotBlank()) {
                    AppText(
                        item.help,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }

        isBoolean -> {
            val checked = item.value.equals("true", ignoreCase = true)
            AppSwitchPreference(
                title = item.name,
                summary = item.help.takeIf { it.isNotBlank() },
                checked = checked,
                onCheckedChange = { next -> onSave("boolean", next.toString()) },
            )
        }

        item.type == "multi_enum" && item.options.isNotEmpty() -> {
            val displayVal = remember(item.multiValues, item.optionLabels) {
                if (item.multiValues.isEmpty()) "—"
                else item.multiValues.joinToString("、") { item.optionLabels[it] ?: it }
            }
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { showMultiDialog = true }
                    .padding(vertical = 6.dp),
            ) {
                AppLabeledControlRow(
                    label = item.name,
                    trailing = {
                        AppText(
                            displayVal,
                            color = MaterialTheme.colorScheme.primary,
                            style = MaterialTheme.typography.bodyMedium,
                        )
                    },
                )
                if (item.help.isNotBlank()) {
                    AppText(
                        item.help,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }

        item.options.isNotEmpty() -> {
            val displayVal = item.optionLabels[item.value] ?: item.value
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { showSelectDialog = true }
                    .padding(vertical = 6.dp),
            ) {
                AppLabeledControlRow(
                    label = item.name,
                    trailing = {
                        AppText(
                            displayVal.ifEmpty { "—" },
                            color = MaterialTheme.colorScheme.primary,
                            style = MaterialTheme.typography.bodyMedium,
                        )
                    },
                )
                if (item.help.isNotBlank()) {
                    AppText(
                        item.help,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }

        else -> {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { showEditDialog = true }
                    .padding(vertical = 6.dp),
            ) {
                AppLabeledControlRow(
                    label = item.name,
                    trailing = {
                        AppText(
                            item.value.ifEmpty { "—" },
                            color = MaterialTheme.colorScheme.primary,
                            style = MaterialTheme.typography.bodyMedium,
                        )
                    },
                )
                if (item.help.isNotBlank()) {
                    AppText(
                        item.help,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }

    if (showSelectDialog) {
        AppDialog(
            onDismissRequest = { showSelectDialog = false },
            title = { AppText(item.name) },
            text = {
                Column(
                    modifier = Modifier
                        .heightIn(max = 380.dp)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    item.options.forEach { opt ->
                        val label = item.optionLabels[opt] ?: opt
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    showSelectDialog = false
                                    onSave("string", opt)
                                }
                                .padding(vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            RadioButton(
                                selected = opt == item.value,
                                onClick = {
                                    showSelectDialog = false
                                    onSave("string", opt)
                                },
                            )
                            Spacer(Modifier.width(6.dp))
                            Column {
                                AppText(
                                    text = label,
                                    color = if (opt == item.value) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                                )
                                if (label != opt) {
                                    AppText(
                                        text = opt,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = {
                AppTextButton(onClick = { showSelectDialog = false }) {
                    AppText(stringResource(R.string.oas_cancel))
                }
            },
        )
    }

    if (showMultiDialog) {
        val selected = remember(item.multiValues) {
            mutableStateListOf<String>().apply { addAll(item.multiValues) }
        }
        AppDialog(
            onDismissRequest = { showMultiDialog = false },
            title = { AppText(item.name) },
            text = {
                Column(
                    modifier = Modifier
                        .heightIn(max = 380.dp)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    item.options.forEach { opt ->
                        val label = item.optionLabels[opt] ?: opt
                        val isChecked = opt in selected
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    if (isChecked) selected.remove(opt) else selected.add(opt)
                                }
                                .padding(vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Checkbox(
                                checked = isChecked,
                                onCheckedChange = { next ->
                                    if (next) {
                                        if (opt !in selected) selected.add(opt)
                                    } else {
                                        selected.remove(opt)
                                    }
                                },
                            )
                            Spacer(Modifier.width(6.dp))
                            AppText(text = label)
                        }
                    }
                }
            },
            confirmButton = {
                AppTextButton(onClick = {
                    showMultiDialog = false
                    val jsonArr = JSONArray().apply { selected.forEach { put(it) } }
                    onSave("multi_enum", jsonArr.toString())
                }) {
                    AppText(stringResource(R.string.oas_save))
                }
            },
            dismissButton = {
                AppTextButton(onClick = { showMultiDialog = false }) {
                    AppText(stringResource(R.string.oas_cancel))
                }
            },
        )
    }

    if (showEditDialog) {
        var draft by remember(item.value) { mutableStateOf(item.value) }
        val backendType = when (item.type) {
            "integer", "int" -> "integer"
            "number", "float", "double" -> "number"
            "time" -> "time"
            "date_time" -> "date_time"
            "time_delta" -> "time_delta"
            else -> "string"
        }
        AppDialog(
            onDismissRequest = { showEditDialog = false },
            title = { AppText(item.name) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (item.help.isNotBlank()) {
                        AppText(
                            item.help,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    AppTextField(
                        value = draft,
                        onValueChange = { draft = it },
                        labelText = item.argKey,
                        singleLine = item.type != "multi_line" && !item.value.contains('\n'),
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            },
            confirmButton = {
                AppTextButton(onClick = {
                    showEditDialog = false
                    onSave(backendType, draft)
                }) { AppText(stringResource(R.string.oas_save)) }
            },
            dismissButton = {
                AppTextButton(onClick = { showEditDialog = false }) {
                    AppText(stringResource(R.string.oas_cancel))
                }
            },
        )
    }
}

private fun parseTaskGroups(root: JSONObject): List<ArgGroup> {
    val isZh = Locale.getDefault().language.lowercase(Locale.ROOT).startsWith("zh")
    val langKey = if (isZh) "zh_CN" else "en_US"
    val result = mutableListOf<ArgGroup>()
    val groupKeys = root.keys()
    while (groupKeys.hasNext()) {
        val gKey = groupKeys.next()
        val gArr = root.optJSONArray(gKey)
        if (gArr != null) {
            var groupTitle = gKey
            val items = mutableListOf<ArgItem>()
            for (i in 0 until gArr.length()) {
                val aObj = gArr.optJSONObject(i) ?: continue
                val aKey = aObj.optString("name").ifBlank { continue }
                aObj.optJSONObject("ui_group_title")?.let { gt ->
                    val localizedGroup = gt.optString(langKey).ifBlank { gt.optString("zh_CN") }
                    if (localizedGroup.isNotBlank()) groupTitle = localizedGroup
                }
                if (aObj.optBoolean("ui_hidden", false) || aObj.optString("display") == "hide") continue
                if (gKey == "settings_layout_config" && aKey == "merged_settings_enable") continue

                val type = aObj.optString("type")
                val uiTextRoot = aObj.optJSONObject("ui_text")
                val uiText = uiTextRoot?.optJSONObject(langKey) ?: uiTextRoot?.optJSONObject("zh_CN")

                val displayName = uiText?.optString("title")?.takeIf { it.isNotBlank() }
                    ?: aObj.optString("title").ifBlank { aKey }
                val rawDesc = uiText?.optString("description")?.takeIf { it.isNotBlank() }
                    ?: aObj.optString("description")
                val help = if (rawDesc.endsWith("_help")) "" else rawDesc

                val optionLabels = LinkedHashMap<String, String>()
                uiText?.optJSONObject("options")?.let { optsObj ->
                    val ok = optsObj.keys()
                    while (ok.hasNext()) {
                        val k = ok.next()
                        val v = optsObj.optString(k)
                        if (v.isNotEmpty()) optionLabels[k] = v
                    }
                }

                val optsArr = aObj.optJSONArray("enumEnum")
                    ?: aObj.optJSONArray("option")
                    ?: aObj.optJSONArray("options")
                val opts = if (optsArr != null) {
                    List(optsArr.length()) { optsArr.optString(it) }.filter { it.isNotEmpty() }
                } else emptyList()

                val valRaw = aObj.opt("value")
                val multiValues = if (valRaw is JSONArray) {
                    List(valRaw.length()) { valRaw.optString(it) }.filter { it.isNotEmpty() }
                } else emptyList()
                val valStr = when {
                    valRaw == null || valRaw == JSONObject.NULL -> ""
                    valRaw is JSONArray -> multiValues.joinToString(",")
                    type == "task_list" && valRaw is JSONObject -> {
                        val count = valRaw.optJSONArray("entries")?.length() ?: 0
                        "共 $count 项"
                    }
                    else -> valRaw.toString()
                }

                items += ArgItem(
                    groupKey = gKey,
                    argKey = aKey,
                    name = displayName,
                    help = help,
                    type = type,
                    value = valStr,
                    options = opts,
                    optionLabels = optionLabels,
                    multiValues = multiValues,
                )
            }
            if (items.isNotEmpty()) {
                result += ArgGroup(gKey, groupTitle, "", items)
            }
            continue
        }

        // 兼容对象结构的旧格式分组
        val gObj = root.optJSONObject(gKey) ?: continue
        var groupTitle = gKey
        var groupDesc = ""
        val items = mutableListOf<ArgItem>()
        val argKeys = gObj.keys()
        while (argKeys.hasNext()) {
            val aKey = argKeys.next()
            val aObj = gObj.optJSONObject(aKey) ?: continue
            if (aKey == "_info" || aObj.optString("type") == "info") {
                groupTitle = aObj.optString("name").ifBlank { gKey }
                groupDesc = aObj.optString("help")
                continue
            }
            if (aObj.optString("display") == "hide") continue
            val optsArr = aObj.optJSONArray("option") ?: aObj.optJSONArray("options")
            val opts = if (optsArr != null) {
                List(optsArr.length()) { optsArr.optString(it) }.filter { it.isNotEmpty() }
            } else emptyList()
            val valRaw = aObj.opt("value")
            val valStr = if (valRaw == null || valRaw == JSONObject.NULL) "" else valRaw.toString()
            items += ArgItem(
                groupKey = gKey,
                argKey = aKey,
                name = aObj.optString("name").ifBlank { aKey },
                help = aObj.optString("help"),
                type = aObj.optString("type"),
                value = valStr,
                options = opts,
            )
        }
        if (items.isNotEmpty()) {
            result += ArgGroup(gKey, groupTitle, groupDesc, items)
        }
    }
    return result
}
