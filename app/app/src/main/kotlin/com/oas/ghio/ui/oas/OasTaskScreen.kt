package com.oas.ghio.ui.oas

import android.widget.Toast
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material3.MaterialTheme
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
import org.json.JSONObject
import org.koin.compose.koinInject

private data class ArgItem(
    val groupKey: String,
    val argKey: String,
    val name: String,
    val help: String,
    val type: String,
    val value: String,
    val options: List<String>,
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
    modifier: Modifier = Modifier,
    repository: OasConsoleRepository = koinInject(),
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var loading by remember(taskName) { mutableStateOf(true) }
    var groups by remember(taskName) { mutableStateOf<List<ArgGroup>>(emptyList()) }
    var reloadNonce by remember { mutableIntStateOf(0) }

    LaunchedEffect(taskName, reloadNonce) {
        loading = true
        val raw = repository.loadTaskArgs(taskName)
        groups = if (raw != null) parseTaskGroups(raw) else emptyList()
        loading = false
    }

    AppPageScaffold(
        title = repository.taskDisplayName(taskName),
        onBack = onBack,
        modifier = modifier,
    ) { insets ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(insets)
                .padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            contentPadding = PaddingValues(vertical = 12.dp),
        ) {
            if (taskName != "Script") {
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
    onSave: (types: String, value: String) -> Unit,
) {
    var showEditDialog by remember { mutableStateOf(false) }
    var showSelectDialog by remember { mutableStateOf(false) }

    when {
        item.type == "checkbox" || item.type == "boolean" || item.value.equals("true", true) || item.value.equals("false", true) && item.options.isEmpty() -> {
            val checked = item.value.equals("true", ignoreCase = true)
            AppSwitchPreference(
                title = item.name,
                summary = item.help.takeIf { it.isNotBlank() },
                checked = checked,
                onCheckedChange = { next -> onSave("bool", next.toString()) },
            )
        }

        item.options.isNotEmpty() -> {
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
                            item.value,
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
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    item.options.forEach { opt ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    showSelectDialog = false
                                    onSave("str", opt)
                                }
                                .padding(vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            AppText(
                                text = opt,
                                color = if (opt == item.value) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                            )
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

    if (showEditDialog) {
        var draft by remember(item.value) { mutableStateOf(item.value) }
        val inferredType = when {
            item.type in setOf("int", "integer") || (item.type == "number" && !item.value.contains('.')) -> "int"
            item.type in setOf("float", "double", "number") -> "float"
            else -> "str"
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
                        singleLine = !item.value.contains('\n'),
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            },
            confirmButton = {
                AppTextButton(onClick = {
                    showEditDialog = false
                    onSave(inferredType, draft)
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
    val result = mutableListOf<ArgGroup>()
    val groupKeys = root.keys()
    while (groupKeys.hasNext()) {
        val gKey = groupKeys.next()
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
