package com.monolith.feature.explorer.ai

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.monolith.core.common.AiSettingsStore
import com.monolith.core.model.AiProviderAccount
import com.monolith.core.model.AiProviderType
import com.monolith.core.model.ThemeMode
import com.monolith.core.ui.components.MonolithDialog
import com.monolith.core.ui.components.MonolithDialogOption
import com.monolith.core.ui.components.MonolithFilterChip
import com.monolith.core.ui.components.MonolithSwitch
import com.monolith.core.ui.theme.LocalMonolithButtonShape
import com.monolith.core.ui.theme.LocalMonolithThemeMode
import java.util.Locale
import kotlin.math.roundToInt

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun AiSettingsScreen(
    currentDirectory: String,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    AiSettingsStore.init(context)
    val aiSettings by AiSettingsStore.settings.collectAsState()

    var showAccountDialog by remember { mutableStateOf(false) }
    var editingAccount by remember { mutableStateOf<AiProviderAccount?>(null) }
    var showEnvPreview by remember { mutableStateOf(false) }
    var showResetConfirm by remember { mutableStateOf(false) }

    var maxTokensDraft by remember(aiSettings.maxOutputTokens) {
        mutableStateOf(aiSettings.maxOutputTokens?.toString().orEmpty())
    }

    BackHandler {
        onBack()
    }

    Scaffold(
        modifier = modifier.fillMaxSize(),
        containerColor = if (LocalMonolithThemeMode.current == ThemeMode.OBSIDIAN) {
            Color.Transparent
        } else {
            MaterialTheme.colorScheme.background
        },
        contentColor = MaterialTheme.colorScheme.onBackground,
        topBar = {
            TopAppBar(
                title = { Text("KI-Einstellungen") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = "Zurück",
                        )
                    }
                },
            )
        },
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            // 1. API-Verwaltung
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "API-Verwaltung",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary,
                )
                TextButton(
                    onClick = {
                        editingAccount = null
                        showAccountDialog = true
                    },
                    shape = LocalMonolithButtonShape.current,
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Add,
                        contentDescription = null,
                        modifier = Modifier.padding(end = 4.dp),
                    )
                    Text("API hinzufügen")
                }
            }

            if (aiSettings.accounts.isEmpty()) {
                Text(
                    text = "Noch keine API-Zugänge gespeichert. Füge Google Gemini, Anthropic Claude oder eine OpenAI-kompatible Schnittstelle (z. B. Venice AI) hinzu.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    aiSettings.accounts.forEach { account ->
                        val isActive = account.id == aiSettings.activeAccount?.id
                        MonolithDialogOption(
                            label = "${account.label} (${account.providerType.label})",
                            subtitle = buildString {
                                append(maskKey(account.apiKey))
                                if (account.baseUrl.isNotBlank()) {
                                    append(" · ")
                                    append(account.resolvedBaseUrl)
                                }
                            },
                            selected = isActive,
                            onClick = { AiSettingsStore.selectAccount(account.id) },
                            trailing = {
                                Row {
                                    IconButton(
                                        onClick = {
                                            editingAccount = account
                                            showAccountDialog = true
                                        },
                                    ) {
                                        Icon(
                                            imageVector = Icons.Outlined.Edit,
                                            contentDescription = "Bearbeiten",
                                        )
                                    }
                                    IconButton(
                                        onClick = { AiSettingsStore.removeAccount(account.id) },
                                    ) {
                                        Icon(
                                            imageVector = Icons.Outlined.DeleteOutline,
                                            contentDescription = "Entfernen",
                                        )
                                    }
                                }
                            },
                        )
                    }
                }
            }

            HorizontalDivider(thickness = 0.5.dp)

            // 2. Anweisungen
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "Anweisungen",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary,
                )
                if (aiSettings.instructions.isNotBlank()) {
                    TextButton(
                        onClick = { AiSettingsStore.update { it.copy(instructions = "") } },
                        shape = LocalMonolithButtonShape.current,
                    ) {
                        Text("Leeren")
                    }
                }
            }

            OutlinedTextField(
                value = aiSettings.instructions,
                onValueChange = { text -> AiSettingsStore.update { it.copy(instructions = text) } },
                label = { Text("Eigene Anweisungen") },
                placeholder = { Text("Leer lassen für puren Chat ohne Vorgaben.") },
                minLines = 3,
                maxLines = 8,
                modifier = Modifier.fillMaxWidth(),
            )

            if (!aiSettings.readToolsEnabled) {
                Text(
                    text = if (aiSettings.instructions.isBlank()) {
                        "Kein Systemprompt aktiv (purer Chat)."
                    } else {
                        "Es werden ausschließlich deine eigenen Anweisungen gesendet."
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else {
                val envPreview = remember(
                    currentDirectory,
                    aiSettings.readToolsEnabled,
                    aiSettings.writeToolsEnabled,
                    aiSettings.terminalEnabled,
                ) {
                    AiPromptBuilder.buildEnvironmentPrompt(
                        currentDirectory = currentDirectory,
                        readToolsEnabled = true,
                        writeToolsEnabled = aiSettings.writeToolsEnabled,
                        terminalEnabled = aiSettings.terminalEnabled,
                    )
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { showEnvPreview = !showEnvPreview }
                        .padding(vertical = 2.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "Automatischer Werkzeug-Kontext",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Icon(
                        imageVector = if (showEnvPreview) {
                            Icons.Outlined.ExpandLess
                        } else {
                            Icons.Outlined.ExpandMore
                        },
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                AnimatedVisibility(visible = showEnvPreview) {
                    Surface(
                        shape = MaterialTheme.shapes.small,
                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        SelectionContainer {
                            Text(
                                text = envPreview,
                                style = MaterialTheme.typography.bodySmall.copy(
                                    fontFamily = FontFamily.Monospace,
                                ),
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                            )
                        }
                    }
                }
            }

            HorizontalDivider(thickness = 0.5.dp)

            // 3. Dateizugriff & Werkzeuge
            Text(
                text = "Dateizugriff & Werkzeuge",
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.primary,
            )

            AiSwitchRow(
                title = "Dateisystem-Lesezugriff",
                subtitle = "Erlaubt der KI das Lesen von Ordnern, Textdateien, Metadaten und Archiven.",
                checked = aiSettings.readToolsEnabled,
                onCheckedChange = { enabled ->
                    AiSettingsStore.update {
                        it.copy(
                            readToolsEnabled = enabled,
                            writeToolsEnabled = if (enabled) it.writeToolsEnabled else false,
                            terminalEnabled = if (enabled) it.terminalEnabled else false,
                        )
                    }
                },
            )

            AnimatedVisibility(visible = aiSettings.readToolsEnabled) {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    AiSwitchRow(
                        title = "Experimenteller Schreibzugriff",
                        subtitle = "Erlaubt der KI das Erstellen, Bearbeiten, Verschieben und Löschen von Dateien und Ordnern.",
                        checked = aiSettings.writeToolsEnabled,
                        onCheckedChange = { enabled ->
                            AiSettingsStore.update {
                                it.copy(
                                    writeToolsEnabled = enabled,
                                    terminalEnabled = if (enabled) it.terminalEnabled else false,
                                )
                            }
                        },
                    )
                    AnimatedVisibility(visible = aiSettings.writeToolsEnabled) {
                        AiSwitchRow(
                            title = "Android-Terminal",
                            subtitle = "Erlaubt der KI das Ausführen von Shell-Befehlen (/system/bin/sh).",
                            checked = aiSettings.terminalEnabled,
                            onCheckedChange = { enabled ->
                                AiSettingsStore.update { it.copy(terminalEnabled = enabled) }
                            },
                        )
                    }
                }
            }

            HorizontalDivider(thickness = 0.5.dp)

            // 4. Online-Werkzeuge
            Text(
                text = "Online-Werkzeuge",
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.primary,
            )

            Text(
                text = "Diese Funktionen werden im Chat genutzt, sofern sie vom gewählten Modell unterstützt werden.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            AiSwitchRow(
                title = "Web-Suche",
                subtitle = "Ermöglicht der KI den Abruf aktueller Informationen aus dem Web.",
                checked = aiSettings.webSearchEnabled,
                onCheckedChange = { enabled ->
                    AiSettingsStore.update { it.copy(webSearchEnabled = enabled) }
                },
            )

            AiSwitchRow(
                title = "URL-Kontext",
                subtitle = "Erlaubt das direkte Auslesen von verlinkten Webseiten.",
                checked = aiSettings.urlContextEnabled,
                onCheckedChange = { enabled ->
                    AiSettingsStore.update { it.copy(urlContextEnabled = enabled) }
                },
            )

            AiSwitchRow(
                title = "Code-Ausführung",
                subtitle = "Erlaubt dem Modell das Ausführen von Code auf Serverseite.",
                checked = aiSettings.codeExecutionEnabled,
                onCheckedChange = { enabled ->
                    AiSettingsStore.update { it.copy(codeExecutionEnabled = enabled) }
                },
            )

            HorizontalDivider(thickness = 0.5.dp)

            // 5. Bildgenerierung
            Text(
                text = "Bildgenerierung",
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.primary,
            )

            Text(
                text = "Seitenverhältnis",
                style = MaterialTheme.typography.bodyLarge,
            )
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                val ratios = listOf("" to "API-Standard") + GeminiAiProvider.NANO_BANANA_ASPECT_RATIOS.map { it to it }
                ratios.forEach { (value, label) ->
                    MonolithFilterChip(
                        selected = aiSettings.imageAspectRatio == value,
                        shape = LocalMonolithButtonShape.current,
                        onClick = { AiSettingsStore.update { it.copy(imageAspectRatio = value) } },
                        label = { Text(label) },
                    )
                }
            }

            Text(
                text = "Auflösung",
                style = MaterialTheme.typography.bodyLarge,
            )
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                val sizes = listOf("" to "API-Standard", "1K" to "1K", "2K" to "2K", "4K" to "4K")
                sizes.forEach { (value, label) ->
                    MonolithFilterChip(
                        selected = aiSettings.imageSize == value,
                        shape = LocalMonolithButtonShape.current,
                        onClick = { AiSettingsStore.update { it.copy(imageSize = value) } },
                        label = { Text(label) },
                    )
                }
            }

            AiSwitchRow(
                title = "Text & Bild kombinieren",
                subtitle = "Erlaubt neben generierten Bildern auch begleitende Textantworten.",
                checked = aiSettings.imageIncludeText,
                onCheckedChange = { enabled ->
                    AiSettingsStore.update { it.copy(imageIncludeText = enabled) }
                },
            )

            HorizontalDivider(thickness = 0.5.dp)

            // 6. Generierungsparameter
            Text(
                text = "Generierungsparameter",
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.primary,
            )

            Text(
                text = "Werte ohne manuelle Auswahl werden automatisch von der API übernommen.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            Text(
                text = "Denkaufwand",
                style = MaterialTheme.typography.bodyLarge,
            )
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                val levels = listOf(
                    "" to "API-Standard",
                    "minimal" to "Minimal",
                    "low" to "Niedrig",
                    "medium" to "Mittel",
                    "high" to "Hoch",
                    "xhigh" to "Sehr hoch",
                )
                levels.forEach { (value, label) ->
                    MonolithFilterChip(
                        selected = aiSettings.thinkingLevel == value,
                        shape = LocalMonolithButtonShape.current,
                        onClick = { AiSettingsStore.update { it.copy(thinkingLevel = value) } },
                        label = { Text(label) },
                    )
                }
            }

            // Temperatur
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "Temperatur",
                        style = MaterialTheme.typography.bodyLarge,
                    )
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = aiSettings.temperature?.let {
                                String.format(Locale.US, "%.2f", it)
                            } ?: "API-Standard",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        if (aiSettings.temperature != null) {
                            TextButton(
                                onClick = { AiSettingsStore.update { it.copy(temperature = null) } },
                                shape = LocalMonolithButtonShape.current,
                            ) {
                                Text("Standard")
                            }
                        }
                    }
                }
                Slider(
                    value = (aiSettings.temperature ?: 1.0f).coerceIn(0f, 2f),
                    onValueChange = { raw ->
                        val rounded = (raw * 20f).roundToInt() / 20f
                        AiSettingsStore.update { it.copy(temperature = rounded) }
                    },
                    valueRange = 0f..2f,
                )
            }

            // Top-P
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "Top-P",
                        style = MaterialTheme.typography.bodyLarge,
                    )
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = aiSettings.topP?.let {
                                String.format(Locale.US, "%.2f", it)
                            } ?: "API-Standard",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        if (aiSettings.topP != null) {
                            TextButton(
                                onClick = { AiSettingsStore.update { it.copy(topP = null) } },
                                shape = LocalMonolithButtonShape.current,
                            ) {
                                Text("Standard")
                            }
                        }
                    }
                }
                Slider(
                    value = (aiSettings.topP ?: 0.95f).coerceIn(0f, 1f),
                    onValueChange = { raw ->
                        val rounded = (raw * 20f).roundToInt() / 20f
                        AiSettingsStore.update { it.copy(topP = rounded) }
                    },
                    valueRange = 0f..1f,
                )
            }

            OutlinedTextField(
                value = maxTokensDraft,
                onValueChange = { raw ->
                    val digitsOnly = raw.filter { it.isDigit() }
                    maxTokensDraft = digitsOnly
                    val parsed = digitsOnly.toIntOrNull()?.takeIf { it > 0 }
                    AiSettingsStore.update { it.copy(maxOutputTokens = parsed) }
                },
                label = { Text("Maximale Ausgabe-Tokens") },
                placeholder = { Text("API-Standard (leer)") },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )

            AiSwitchRow(
                title = "Serverseitiger Verlauf",
                subtitle = "Speichert den Gesprächsverlauf bei unterstützten APIs serverseitig statt lokal mitzusenden.",
                checked = aiSettings.serverSideHistory,
                onCheckedChange = { enabled ->
                    AiSettingsStore.update { it.copy(serverSideHistory = enabled) }
                },
            )

            HorizontalDivider(thickness = 0.5.dp)

            OutlinedButton(
                onClick = { showResetConfirm = true },
                shape = LocalMonolithButtonShape.current,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text("KI-Einstellungen zurücksetzen")
            }
        }
    }

    if (showAccountDialog) {
        AccountEditorDialog(
            initial = editingAccount,
            onDismiss = {
                showAccountDialog = false
                editingAccount = null
            },
            onSave = { type, label, key, baseUrl ->
                val existing = editingAccount
                if (existing == null) {
                    AiSettingsStore.addAccount(
                        providerType = type,
                        label = label,
                        apiKey = key,
                        baseUrl = baseUrl,
                        activate = true,
                    )
                } else {
                    AiSettingsStore.updateAccount(
                        id = existing.id,
                        providerType = type,
                        label = label,
                        apiKey = key,
                        baseUrl = baseUrl,
                    )
                }
                showAccountDialog = false
                editingAccount = null
            },
        )
    }

    if (showResetConfirm) {
        MonolithDialog(
            onDismissRequest = { showResetConfirm = false },
            title = "KI-Einstellungen zurücksetzen",
            dismissLabel = "Abbrechen",
            onDismissClick = { showResetConfirm = false },
            confirmLabel = "Zurücksetzen",
            onConfirmClick = {
                showResetConfirm = false
                AiSettingsStore.resetAll()
            },
        ) {
            Text(
                "Alle KI-Einstellungen einschließlich gespeicherter API-Zugänge werden auf die Standardwerte zurückgesetzt.",
                style = MaterialTheme.typography.bodyMedium,
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AccountEditorDialog(
    initial: AiProviderAccount?,
    onDismiss: () -> Unit,
    onSave: (AiProviderType, String, String, String) -> Unit,
) {
    var selectedType by remember(initial) {
        mutableStateOf(initial?.providerType ?: AiProviderType.GEMINI)
    }
    var label by remember(initial) { mutableStateOf(initial?.label.orEmpty()) }
    var apiKey by remember(initial) { mutableStateOf(initial?.apiKey.orEmpty()) }
    var baseUrl by remember(initial) { mutableStateOf(initial?.baseUrl.orEmpty()) }
    var showKey by remember { mutableStateOf(false) }

    MonolithDialog(
        onDismissRequest = onDismiss,
        title = if (initial == null) "API hinzufügen" else "API bearbeiten",
        wide = true,
        dismissLabel = "Abbrechen",
        onDismissClick = onDismiss,
        confirmLabel = "Speichern",
        confirmEnabled = apiKey.isNotBlank() || (selectedType == AiProviderType.OPENAI_COMPATIBLE && baseUrl.isNotBlank()),
        onConfirmClick = { onSave(selectedType, label, apiKey, baseUrl) },
    ) {
        Text(
            text = "Anbieter",
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.primary,
        )

        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            AiProviderType.entries.forEach { type ->
                MonolithFilterChip(
                    selected = selectedType == type,
                    shape = LocalMonolithButtonShape.current,
                    onClick = { selectedType = type },
                    label = { Text(type.label) },
                )
            }
        }

        OutlinedTextField(
            value = label,
            onValueChange = { label = it },
            label = { Text("Bezeichnung (optional)") },
            placeholder = { Text("z. B. Privat, Arbeit, Venice") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )

        OutlinedTextField(
            value = apiKey,
            onValueChange = { apiKey = it },
            label = { Text("API-Key") },
            placeholder = { Text(selectedType.keyPlaceholder) },
            singleLine = true,
            visualTransformation = if (showKey) {
                VisualTransformation.None
            } else {
                PasswordVisualTransformation()
            },
            trailingIcon = {
                IconButton(onClick = { showKey = !showKey }) {
                    Icon(
                        imageVector = if (showKey) Icons.Outlined.VisibilityOff else Icons.Outlined.Visibility,
                        contentDescription = if (showKey) "Verbergen" else "Anzeigen",
                    )
                }
            },
            modifier = Modifier.fillMaxWidth(),
        )

        OutlinedTextField(
            value = baseUrl,
            onValueChange = { baseUrl = it },
            label = { Text("Basis-URL (optional)") },
            placeholder = { Text(selectedType.defaultBaseUrl) },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )

        if (selectedType == AiProviderType.OPENAI_COMPATIBLE) {
            Text(
                text = "Unterstützt jede OpenAI-kompatible API, zum Beispiel Venice AI (https://api.venice.ai/api/v1), OpenAI, OpenRouter oder Ollama.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun AiSwitchRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(
            modifier = Modifier
                .weight(1f)
                .padding(end = 12.dp),
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyLarge,
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        MonolithSwitch(
            checked = checked,
            onCheckedChange = onCheckedChange,
        )
    }
}

private fun maskKey(key: String): String {
    val trimmed = key.trim()
    if (trimmed.isEmpty()) return "Kein Key"
    if (trimmed.length <= 10) return "••••••••"
    return "${trimmed.take(6)}••••${trimmed.takeLast(4)}"
}
