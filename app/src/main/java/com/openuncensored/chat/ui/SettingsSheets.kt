package com.openuncensored.chat.ui

import android.widget.Toast
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import com.openuncensored.chat.data.AppSettings
import kotlinx.coroutines.launch
import com.openuncensored.chat.data.ModelInfo
import com.openuncensored.chat.data.ReasoningEffort
import com.openuncensored.chat.network.McpClient

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ModelPickerSheet(
    models: List<ModelInfo>,
    selectedModelId: String,
    onSelect: (String) -> Unit,
    onRefresh: () -> Unit,
    onDismiss: () -> Unit,
) {
    var filter by remember { mutableStateOf("") }
    val filtered = remember(models, filter) {
        if (filter.isBlank()) models
        else models.filter {
            it.id.contains(filter, ignoreCase = true) || it.name.contains(filter, ignoreCase = true)
        }
    }

    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("Choose model", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
                IconButton(onClick = onRefresh) {
                    Icon(Icons.Rounded.Refresh, contentDescription = "Refresh models")
                }
            }
            Spacer(Modifier.height(8.dp))
            OutlinedTextField(
                value = filter,
                onValueChange = { filter = it },
                placeholder = { Text("Filter models…") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(8.dp))
            LazyColumn(modifier = Modifier.fillMaxWidth().height(360.dp)) {
                items(filtered, key = { it.id }) { model ->
                    val selected = model.id == selectedModelId
                    val priceLine = if (model.inputPricePerMillion != null && model.outputPricePerMillion != null) {
                        "$${String.format("%.2f", model.inputPricePerMillion)} in / $${String.format("%.2f", model.outputPricePerMillion)} out per 1M"
                    } else {
                        model.id
                    }
                    ListItem(
                        headlineContent = {
                            Text(
                                model.name,
                                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                            )
                        },
                        supportingContent = { Text(priceLine, style = MaterialTheme.typography.bodySmall) },
                        trailingContent = if (selected) {
                            { Icon(Icons.Rounded.Check, contentDescription = "Selected", tint = MaterialTheme.colorScheme.primary) }
                        } else null,
                        modifier = Modifier.clickable {
                            onSelect(model.id)
                            onDismiss()
                        },
                    )
                }
            }
            Spacer(Modifier.height(24.dp))
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EffortPickerSheet(
    selected: ReasoningEffort,
    onSelect: (ReasoningEffort) -> Unit,
    onDismiss: () -> Unit,
) {
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp)) {
            Text("Thinking effort", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(4.dp))
            Text(
                "Controls thinking budget sent to OpenUncensored. Off disables thinking for faster, cheaper answers.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(12.dp))
            ReasoningEffort.entries.forEach { effort ->
                val isSelected = effort == selected
                val subtitle = when (effort) {
                    ReasoningEffort.OFF -> "Direct response (thinking disabled)"
                    ReasoningEffort.LOW -> "Brief reasoning before answering"
                    ReasoningEffort.MEDIUM -> "Balanced reasoning depth"
                    ReasoningEffort.HIGH -> "Deep step-by-step reasoning"
                }
                ListItem(
                    headlineContent = {
                        Text(effort.label, fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal)
                    },
                    supportingContent = { Text(subtitle) },
                    trailingContent = if (isSelected) {
                        { Icon(Icons.Rounded.Check, contentDescription = "Selected", tint = MaterialTheme.colorScheme.primary) }
                    } else null,
                    modifier = Modifier.clickable {
                        onSelect(effort)
                        onDismiss()
                    },
                )
            }
            Spacer(Modifier.height(24.dp))
        }
    }
}

@Composable
fun SettingsDialog(
    settings: AppSettings,
    mcpStatus: String,
    mcpToolCount: Int,
    onSave: (AppSettings) -> Unit,
    onTestMcp: () -> Unit,
    onDismiss: () -> Unit,
) {
    var apiKey by remember(settings) { mutableStateOf(settings.apiKey) }
    var baseUrl by remember(settings) { mutableStateOf(settings.baseUrl) }
    var mcpEnabled by remember(settings) { mutableStateOf(settings.mcpEnabled) }
    var mcpUrl by remember(settings) { mutableStateOf(settings.mcpServerUrl) }
    var mcpToken by remember(settings) { mutableStateOf(settings.mcpBearerToken) }
    var systemPrompt by remember(settings) { mutableStateOf(settings.systemPrompt) }
    var preferencesMemory by remember(settings) { mutableStateOf(settings.preferencesMemory) }
    var learnedSkills by remember(settings) { mutableStateOf(settings.learnedSkills) }
    var editingSkillIndex by remember { mutableStateOf<Int?>(null) } // -1 = adding new
    var skillDraftText by remember { mutableStateOf("") }
    var maxToolRounds by remember(settings) { mutableStateOf(settings.maxToolRounds.coerceIn(5, 100)) }
    var showKey by remember { mutableStateOf(false) }
    var copiedScript by remember { mutableStateOf(false) }
    var artifactBusy by remember { mutableStateOf(false) }
    var artifactStatus by remember { mutableStateOf<String?>(null) }
    val clipboard = LocalClipboardManager.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Settings & Python MCP") },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth().verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                OutlinedTextField(
                    value = apiKey,
                    onValueChange = { apiKey = it },
                    label = { Text("OpenUncensored API Key (ou-…)") },
                    singleLine = true,
                    visualTransformation = if (showKey) VisualTransformation.None else PasswordVisualTransformation(),
                    trailingIcon = {
                        TextButton(onClick = { showKey = !showKey }) {
                            Text(if (showKey) "Hide" else "Show")
                        }
                    },
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = baseUrl,
                    onValueChange = { baseUrl = it },
                    label = { Text("API Base URL") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = systemPrompt,
                    onValueChange = { systemPrompt = it },
                    label = { Text("Custom system prompt (optional)") },
                    maxLines = 3,
                    modifier = Modifier.fillMaxWidth(),
                )

                Column(modifier = Modifier.fillMaxWidth()) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            "Max tool calls per turn",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Text(
                            "$maxToolRounds",
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.primary,
                            fontWeight = FontWeight.Bold,
                        )
                    }
                    Slider(
                        value = maxToolRounds.toFloat(),
                        onValueChange = { maxToolRounds = it.toInt().coerceIn(5, 100) },
                        valueRange = 5f..100f,
                        steps = 94,
                    )
                }

                HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))

                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            "Memory & Learned Skills",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                        )
                        if (preferencesMemory.isNotBlank()) {
                            TextButton(onClick = { preferencesMemory = "" }) {
                                Text("Clear memory")
                            }
                        }
                    }
                    OutlinedTextField(
                        value = preferencesMemory,
                        onValueChange = { preferencesMemory = it },
                        label = { Text("Preference memory") },
                        placeholder = { Text("Updated automatically from Like/Dislike or edit here") },
                        minLines = 2,
                        maxLines = 5,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            "Learned skills (${learnedSkills.size})",
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                            if (learnedSkills.isNotEmpty()) {
                                TextButton(onClick = { learnedSkills = emptyList() }) {
                                    Text("Clear all")
                                }
                            }
                            TextButton(onClick = {
                                skillDraftText = ""
                                editingSkillIndex = -1
                            }) {
                                Icon(Icons.Rounded.Add, contentDescription = null)
                                Spacer(Modifier.width(4.dp))
                                Text("Add")
                            }
                        }
                    }
                    if (learnedSkills.isEmpty()) {
                        Text(
                            "No learned skills yet. Use /learn <thing> in chat or tap Add.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    } else {
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            learnedSkills.forEachIndexed { idx, skill ->
                                Surface(
                                    shape = MaterialTheme.shapes.small,
                                    color = MaterialTheme.colorScheme.surfaceVariant,
                                    modifier = Modifier.fillMaxWidth(),
                                ) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(start = 10.dp, end = 2.dp, top = 6.dp, bottom = 6.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Text(
                                            text = skill,
                                            style = MaterialTheme.typography.bodySmall,
                                            maxLines = 3,
                                            modifier = Modifier.weight(1f),
                                        )
                                        IconButton(onClick = {
                                            skillDraftText = skill
                                            editingSkillIndex = idx
                                        }) {
                                            Icon(Icons.Rounded.Edit, contentDescription = "Edit skill")
                                        }
                                        IconButton(onClick = {
                                            learnedSkills = learnedSkills.toMutableList().also { it.removeAt(idx) }
                                        }) {
                                            Icon(Icons.Rounded.DeleteOutline, contentDescription = "Delete skill")
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Python MCP Server", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                        Text(
                            "$mcpStatus (${mcpToolCount} tools)",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Switch(checked = mcpEnabled, onCheckedChange = { mcpEnabled = it })
                }

                OutlinedTextField(
                    value = mcpUrl,
                    onValueChange = { mcpUrl = it },
                    label = { Text("MCP URL (Termux or remote)") },
                    placeholder = { Text("http://127.0.0.1:8765/mcp") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = mcpToken,
                    onValueChange = { mcpToken = it },
                    label = { Text("Bearer Token (optional)") },
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    modifier = Modifier.fillMaxWidth(),
                )

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilledTonalButton(onClick = {
                        onSave(
                            settings.copy(
                                apiKey = apiKey.trim(),
                                baseUrl = baseUrl.trim().ifBlank { settings.baseUrl },
                                mcpEnabled = mcpEnabled,
                                mcpServerUrl = mcpUrl.trim(),
                                mcpBearerToken = mcpToken.trim(),
                                systemPrompt = systemPrompt,
                                preferencesMemory = preferencesMemory.trim(),
                                learnedSkills = learnedSkills,
                            ),
                        )
                        onTestMcp()
                    }) {
                        Text("Test MCP")
                    }
                    OutlinedButton(onClick = {
                        clipboard.setText(AnnotatedString(McpClient.TERMUX_QUICKSTART))
                        copiedScript = true
                    }) {
                        Icon(Icons.Rounded.ContentCopy, contentDescription = null)
                        Spacer(Modifier.width(6.dp))
                        Text(if (copiedScript) "Copied!" else "Copy Termux script")
                    }
                }

                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    OutlinedButton(
                        enabled = !artifactBusy,
                        onClick = {
                            artifactBusy = true
                            artifactStatus = "Cleaning MCP artifacts…"
                            scope.launch {
                                val res = McpClient.cleanArtifacts(mcpUrl, mcpToken)
                                artifactBusy = false
                                val msg = res.getOrElse { "Clean failed: ${it.message}" }
                                artifactStatus = msg
                                Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
                            }
                        },
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Icon(Icons.Rounded.DeleteSweep, contentDescription = null)
                        Spacer(Modifier.width(8.dp))
                        Text("Clean MCP artifacts")
                    }
                    OutlinedButton(
                        enabled = !artifactBusy,
                        onClick = {
                            artifactBusy = true
                            artifactStatus = "Packaging & downloading artifacts…"
                            scope.launch {
                                val res = McpClient.downloadAllArtifacts(context, mcpUrl, mcpToken)
                                artifactBusy = false
                                val msg = res.getOrElse { "Download failed: ${it.message}" }
                                artifactStatus = msg
                                Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
                            }
                        },
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Icon(Icons.Rounded.Download, contentDescription = null)
                        Spacer(Modifier.width(8.dp))
                        Text("Download all artifacts")
                    }
                    artifactStatus?.let { status ->
                        Text(
                            text = status,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }
                }

                Surface(
                    color = MaterialTheme.colorScheme.surfaceVariant,
                    shape = MaterialTheme.shapes.small,
                ) {
                    Text(
                        "Termux setup: paste the copied script into Termux to start http://127.0.0.1:8765/mcp with run_python & run_shell tools (no pip installs needed).",
                        style = MaterialTheme.typography.bodySmall,
                        fontFamily = FontFamily.SansSerif,
                        modifier = Modifier.padding(10.dp),
                    )
                }
            }
        },
        confirmButton = {
            Button(onClick = {
                onSave(
                    settings.copy(
                        apiKey = apiKey.trim(),
                        baseUrl = baseUrl.trim().ifBlank { settings.baseUrl },
                        mcpEnabled = mcpEnabled,
                        mcpServerUrl = mcpUrl.trim(),
                        mcpBearerToken = mcpToken.trim(),
                        systemPrompt = systemPrompt,
                        preferencesMemory = preferencesMemory.trim(),
                        learnedSkills = learnedSkills,
                        maxToolRounds = maxToolRounds.coerceIn(5, 100),
                    ),
                )
                onDismiss()
            }) {
                Text("Save")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        },
    )

    editingSkillIndex?.let { idx ->
        AlertDialog(
            onDismissRequest = { editingSkillIndex = null },
            title = { Text(if (idx < 0) "Add skill" else "Edit skill #${idx + 1}") },
            text = {
                OutlinedTextField(
                    value = skillDraftText,
                    onValueChange = { skillDraftText = it },
                    placeholder = { Text("Concise reusable instruction for the assistant…") },
                    minLines = 3,
                    maxLines = 8,
                    modifier = Modifier.fillMaxWidth(),
                )
            },
            confirmButton = {
                Button(
                    enabled = skillDraftText.isNotBlank(),
                    onClick = {
                        val cleaned = skillDraftText.trim()
                        learnedSkills = if (idx < 0) {
                            learnedSkills + cleaned
                        } else {
                            learnedSkills.toMutableList().also { it[idx] = cleaned }
                        }
                        editingSkillIndex = null
                        skillDraftText = ""
                    },
                ) {
                    Text(if (idx < 0) "Add" else "Update")
                }
            },
            dismissButton = {
                TextButton(onClick = { editingSkillIndex = null }) { Text("Cancel") }
            },
        )
    }
}
