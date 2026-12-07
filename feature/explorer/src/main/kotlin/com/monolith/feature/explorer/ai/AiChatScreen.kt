package com.monolith.feature.explorer.ai

import android.content.Context
import android.media.MediaScannerConnection
import android.os.Environment
import android.webkit.MimeTypeMap
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CutCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.AutoFixHigh
import androidx.compose.material.icons.outlined.Build
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.Psychology
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Stop
import androidx.compose.material.icons.outlined.ViewInAr
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.monolith.core.common.AiSettingsStore
import com.monolith.core.model.AiProviderAccount
import com.monolith.core.model.AiProviderType
import com.monolith.core.model.ThemeMode
import com.monolith.core.ui.components.CornerMenuItem
import com.monolith.core.ui.components.MonolithCornerMenuOverlay
import com.monolith.core.ui.components.MonolithDialog
import com.monolith.core.ui.components.MonolithDialogOption
import com.monolith.core.ui.components.MonolithFilterChip
import com.monolith.core.ui.components.MonolithSwitch
import com.monolith.core.ui.components.monolithMenuBackdrop
import com.monolith.core.ui.components.monolithSelectedDialogOptionColor
import com.monolith.core.ui.haptics.MonolithHaptics
import com.monolith.core.ui.theme.LocalMonolithButtonShape
import com.monolith.core.ui.theme.LocalMonolithThemeMode
import com.monolith.feature.explorer.MonolithToolDestination
import com.monolith.feature.explorer.MonolithToolStarMenu
import com.monolith.feature.explorer.archive.LocalPathPickerDialog
import com.monolith.feature.explorer.archive.LocalPickerMode
import com.monolith.feature.explorer.archive.LocalPickerRequest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID

enum class ChatRole {
    USER,
    ASSISTANT,
    ERROR,
}

data class AiChatMessage(
    val id: Long,
    val role: ChatRole,
    val text: String,
    val attachments: List<AiAttachment> = emptyList(),
    val generatedMedia: List<AiGeneratedMedia> = emptyList(),
    val thinkingSteps: List<ThinkingStep> = emptyList(),
    val toolStatus: String? = null,
    val modelLabel: String? = null,
    val thinkingLabel: String? = null,
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AiChatScreen(
    currentDirectory: String,
    onBack: () -> Unit,
    onOpenArchives: () -> Unit = {},
    onOpenStorage: () -> Unit = {},
    onOpenDownloader: () -> Unit = {},
    onSelectApps: () -> Unit = {},
    onOpenSettings: () -> Unit = {},
    onOpenImage: (String) -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val view = LocalView.current
    AiSettingsStore.init(context)
    val aiSettings by AiSettingsStore.settings.collectAsState()
    val activeAccount = aiSettings.activeAccount
    val activeProviderType = activeAccount?.providerType ?: AiProviderType.GEMINI
    val activeProvider = remember(activeProviderType) { AiProviderRegistry.forType(activeProviderType) }

    val scope = rememberCoroutineScope()
    val listState = rememberLazyListState()
    val snackbarHostState = remember { SnackbarHostState() }
    val messages = remember { mutableStateListOf<AiChatMessage>() }
    val pendingAttachments = remember { mutableStateListOf<AiAttachment>() }
    var currentSessionId by remember { mutableStateOf<String?>(null) }
    var previousInteractionId by remember { mutableStateOf<String?>(null) }
    var inputText by remember { mutableStateOf("") }
    var isStreaming by remember { mutableStateOf(false) }
    var activeJob by remember { mutableStateOf<Job?>(null) }
    var nextMessageId by remember { mutableStateOf(1L) }

    var showAiSettings by remember { mutableStateOf(false) }
    var openAddApiOnSettingsStart by remember { mutableStateOf(false) }

    val hasApiAccess = activeAccount != null &&
        (activeAccount.apiKey.isNotBlank() || activeAccount.providerType == AiProviderType.OPENAI_COMPATIBLE)

    var availableModels by remember(activeAccount?.id, activeAccount?.apiKey, activeAccount?.baseUrl) {
        mutableStateOf(
            activeAccount?.let { activeProvider.getCachedModels(it) }
                ?: activeProvider.fallbackModels(),
        )
    }
    var isLoadingModels by remember { mutableStateOf(false) }
    var modelsLoadError by remember { mutableStateOf<String?>(null) }

    fun refreshModels(forceRefresh: Boolean) {
        val acc = activeAccount
        if (acc == null || (acc.apiKey.isBlank() && acc.providerType != AiProviderType.OPENAI_COMPATIBLE)) {
            availableModels = activeProvider.fallbackModels()
            modelsLoadError = null
            return
        }
        scope.launch {
            isLoadingModels = true
            modelsLoadError = null
            activeProvider.fetchModels(acc, forceRefresh = forceRefresh)
                .onSuccess { fetched ->
                    if (fetched.isNotEmpty()) {
                        availableModels = fetched
                    }
                }
                .onFailure { err ->
                    modelsLoadError = err.message ?: "Modelle konnten nicht geladen werden."
                }
            isLoadingModels = false
        }
    }

    LaunchedEffect(activeAccount?.id, activeAccount?.apiKey, activeAccount?.baseUrl) {
        refreshModels(forceRefresh = false)
    }

    val currentModelOption = remember(availableModels, aiSettings.modelId, activeProviderType) {
        availableModels.firstOrNull { it.id == aiSettings.modelId }
            ?: activeProvider.fallbackModels().firstOrNull { it.id == aiSettings.modelId }
            ?: AiModelOption(
                id = aiSettings.modelId,
                label = aiSettings.modelId,
                providerType = activeProviderType,
                capabilities = if (activeProviderType == AiProviderType.GEMINI) {
                    val lowerId = aiSettings.modelId.lowercase()
                    val levels = GeminiAiProvider.resolveThinkingLevels(lowerId, null)
                    GeminiAiProvider.resolveCapabilities(
                        GeminiAiProvider.classifyModelFamily(lowerId, ""),
                        levels,
                        GeminiAiProvider.resolveDefaultThinkingLevelId(lowerId, levels),
                    )
                } else {
                    AiModelCapabilities()
                },
            ).takeIf { aiSettings.modelId.isNotBlank() }
            ?: availableModels.first()
    }

    val currentThinkingOption = remember(currentModelOption, aiSettings.thinkingLevel) {
        val levels = currentModelOption.capabilities.supportedThinkingLevels
        if (levels.isEmpty()) {
            null
        } else {
            val selectedId = aiSettings.thinkingLevel.trim()
            levels.firstOrNull { it.id == selectedId }
                ?: currentModelOption.capabilities.defaultThinkingLevel
                ?: levels.first()
        }
    }

    var starMenuExpanded by remember { mutableStateOf(false) }
    var starAnchorCenter by remember { mutableStateOf(Offset.Unspecified) }
    var menuAnchorCenter by remember { mutableStateOf(Offset.Unspecified) }
    var rootOrigin by remember { mutableStateOf(Offset.Zero) }

    var menuExpanded by remember { mutableStateOf(false) }
    var showModelDialog by remember { mutableStateOf(false) }
    var selectedModelFolder by remember { mutableStateOf<String?>(null) }
    var modelSearchQuery by remember { mutableStateOf("") }
    var thinkingMenuExpanded by remember { mutableStateOf(false) }
    var showImageFormatDialog by remember { mutableStateOf(false) }
    var showNewChatConfirm by remember { mutableStateOf(false) }
    var showHistoryDialog by remember { mutableStateOf(false) }
    var historySessions by remember { mutableStateOf<List<AiChatSession>>(emptyList()) }
    var localPickerRequest by remember { mutableStateOf<LocalPickerRequest?>(null) }

    if (showAiSettings) {
        AiSettingsScreen(
            currentDirectory = currentDirectory,
            openAddApiOnStart = openAddApiOnSettingsStart,
            onBack = {
                showAiSettings = false
                openAddApiOnSettingsStart = false
            },
            modifier = modifier,
        )
        return
    }

    BackHandler(enabled = starMenuExpanded || menuExpanded) {
        starMenuExpanded = false
        menuExpanded = false
    }

    BackHandler(enabled = !starMenuExpanded && !menuExpanded) {
        activeJob?.cancel()
        onBack()
    }

    LaunchedEffect(messages.size, messages.lastOrNull()?.text?.length, messages.lastOrNull()?.generatedMedia?.size) {
        if (messages.isNotEmpty()) {
            listState.animateScrollToItem(messages.lastIndex)
        }
    }

    fun persistCurrentSession() {
        val snapshot = messages.toList()
        if (snapshot.isEmpty()) return
        val sessionId = currentSessionId ?: UUID.randomUUID().toString().also { currentSessionId = it }
        val firstUserText = snapshot.firstOrNull { it.role == ChatRole.USER }?.text?.trim().orEmpty()
        val title = firstUserText
            .lineSequence()
            .firstOrNull { it.isNotBlank() }
            ?.take(48)
            ?.ifBlank { "Chat" }
            ?: "Bild-Chat"
        AiChatHistoryStore.saveSession(
            context = context,
            session = AiChatSession(
                id = sessionId,
                title = title,
                updatedAtMs = System.currentTimeMillis(),
                previousInteractionId = previousInteractionId,
                messages = snapshot,
            ),
        )
    }

    fun startNewChat() {
        activeJob?.cancel()
        activeJob = null
        isStreaming = false
        messages.clear()
        pendingAttachments.clear()
        currentSessionId = null
        previousInteractionId = null
    }

    fun sendUserMessage(rawText: String) {
        val trimmed = rawText.trim()
        val attachmentsSnapshot = pendingAttachments.toList()
        if ((trimmed.isEmpty() && attachmentsSnapshot.isEmpty()) || isStreaming) return

        if (!hasApiAccess) {
            openAddApiOnSettingsStart = true
            showAiSettings = true
            return
        }
        val account = activeAccount ?: return

        val usedModel = currentModelOption
        val usedThinking = currentThinkingOption
        val historySnapshot = messages
            .filter { it.role == ChatRole.USER || it.role == ChatRole.ASSISTANT }
            .map {
                AiHistoryMessage(
                    isUser = it.role == ChatRole.USER,
                    text = it.text,
                    attachments = it.attachments,
                )
            }

        inputText = ""
        pendingAttachments.clear()

        val userMsg = AiChatMessage(
            id = nextMessageId++,
            role = ChatRole.USER,
            text = trimmed,
            attachments = attachmentsSnapshot,
        )
        val assistantId = nextMessageId++
        val assistantMsg = AiChatMessage(
            id = assistantId,
            role = ChatRole.ASSISTANT,
            text = "",
            modelLabel = usedModel.label,
            thinkingLabel = usedThinking?.label,
        )
        messages.add(userMsg)
        messages.add(assistantMsg)
        isStreaming = true

        activeJob = scope.launch {
            val result = activeProvider.sendMessage(
                context = context,
                account = account,
                request = AiChatRequest(
                    model = usedModel,
                    userText = trimmed,
                    attachments = attachmentsSnapshot,
                    history = historySnapshot,
                    previousInteractionId = previousInteractionId,
                    currentDirectory = currentDirectory,
                    settings = aiSettings,
                ),
                callbacks = AiStreamCallbacks(
                    onTextDelta = { delta ->
                        val idx = messages.indexOfFirst { it.id == assistantId }
                        if (idx >= 0) {
                            val current = messages[idx]
                            messages[idx] = current.copy(text = current.text + delta)
                        }
                    },
                    onThoughtDelta = { thoughtDelta ->
                        val idx = messages.indexOfFirst { it.id == assistantId }
                        if (idx >= 0) {
                            val current = messages[idx]
                            val steps = current.thinkingSteps.toMutableList()
                            val last = steps.lastOrNull()
                            if (last != null && last.type == ThinkingStepType.THOUGHT) {
                                steps[steps.lastIndex] = last.copy(text = last.text + thoughtDelta)
                            } else {
                                steps.add(ThinkingStep(type = ThinkingStepType.THOUGHT, text = thoughtDelta))
                            }
                            messages[idx] = current.copy(thinkingSteps = steps)
                        }
                    },
                    onImageGenerated = { media ->
                        val idx = messages.indexOfFirst { it.id == assistantId }
                        if (idx >= 0) {
                            val current = messages[idx]
                            messages[idx] = current.copy(generatedMedia = current.generatedMedia + media)
                        }
                    },
                    onToolCallTrace = { trace ->
                        val idx = messages.indexOfFirst { it.id == assistantId }
                        if (idx >= 0) {
                            val current = messages[idx]
                            val step = ThinkingStep(
                                type = ThinkingStepType.TOOL_CALL,
                                toolName = trace.name,
                                toolArguments = trace.arguments,
                                toolResultPreview = trace.resultPreview,
                            )
                            messages[idx] = current.copy(thinkingSteps = current.thinkingSteps + step)
                        }
                    },
                    onToolStatus = { status ->
                        val idx = messages.indexOfFirst { it.id == assistantId }
                        if (idx >= 0) {
                            val current = messages[idx]
                            messages[idx] = current.copy(toolStatus = status)
                        }
                    },
                ),
            )

            result.onSuccess { output ->
                previousInteractionId = output.interactionId
                val idx = messages.indexOfFirst { it.id == assistantId }
                if (idx >= 0) {
                    val current = messages[idx]
                    val fallbackText = if (current.generatedMedia.isEmpty()) "(Keine Textantwort erhalten)" else ""
                    messages[idx] = current.copy(
                        text = current.text.ifBlank { fallbackText },
                        toolStatus = null,
                        modelLabel = usedModel.label,
                        thinkingLabel = usedThinking?.label,
                    )
                }
                persistCurrentSession()
            }.onFailure { err ->
                val idx = messages.indexOfFirst { it.id == assistantId }
                if (idx >= 0) {
                    val existing = messages[idx]
                    if (existing.text.isBlank() && existing.generatedMedia.isEmpty()) {
                        messages[idx] = AiChatMessage(
                            id = assistantId,
                            role = ChatRole.ERROR,
                            text = err.message ?: "Anfrage fehlgeschlagen.",
                        )
                    } else {
                        messages[idx] = existing.copy(
                            toolStatus = null,
                            modelLabel = usedModel.label,
                            thinkingLabel = usedThinking?.label,
                        )
                        messages.add(
                            AiChatMessage(
                                id = nextMessageId++,
                                role = ChatRole.ERROR,
                                text = err.message ?: "Streaming unterbrochen.",
                            ),
                        )
                    }
                }
                persistCurrentSession()
            }
            isStreaming = false
            activeJob = null
        }
    }

    val caps = currentModelOption.capabilities

    Box(
        modifier = modifier
            .fillMaxSize()
            .onGloballyPositioned { rootOrigin = it.positionInRoot() },
    ) {
        val backgroundRecedeState = animateFloatAsState(
            targetValue = if (starMenuExpanded) 1f else 0f,
            label = "aiStarMenuBackgroundRecede",
        )
        val cornerMenuRecedeState = animateFloatAsState(
            targetValue = if (menuExpanded) 1f else 0f,
            label = "aiCornerMenuBackgroundRecede",
        )

        Scaffold(
            modifier = Modifier
                .fillMaxSize()
                .monolithMenuBackdrop(backgroundRecedeState, cornerMenuRecedeState),
            containerColor = if (LocalMonolithThemeMode.current == ThemeMode.OBSIDIAN) {
                Color.Transparent
            } else {
                MaterialTheme.colorScheme.background
            },
            snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
            topBar = {
                TopAppBar(
                    title = {
                        Text(
                            text = "Monolith",
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    },
                    navigationIcon = {
                        IconButton(
                            onClick = {
                                MonolithHaptics.monolithMenuOpen(context, view)
                                starMenuExpanded = !starMenuExpanded
                            },
                            modifier = Modifier.onGloballyPositioned { coords ->
                                starAnchorCenter = coords.boundsInRoot().center - rootOrigin
                            },
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.ViewInAr,
                                contentDescription = "Monolith-Menü",
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(22.dp),
                            )
                        }
                    },
                    actions = {
                        IconButton(
                            onClick = {
                                MonolithHaptics.cornerMenuOpen(context, view)
                                menuExpanded = !menuExpanded
                            },
                            modifier = Modifier.onGloballyPositioned { coords ->
                                menuAnchorCenter = coords.boundsInRoot().center - rootOrigin
                            },
                        ) {
                            Icon(Icons.Outlined.MoreVert, contentDescription = "Menü")
                        }
                    },
                )
            },
            bottomBar = {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .navigationBarsPadding()
                        .imePadding()
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    // Dynamic function chips in chat (only capabilities supported by active model)
                    val showCapabilityBar = caps.supportsImageOutput ||
                        caps.supportsWebSearch ||
                        caps.supportsImageSearch ||
                        caps.supportsUrlContext ||
                        caps.supportsCodeExecution
                    if (showCapabilityBar) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            if (caps.supportsImageOutput) {
                                val ratioLabel = aiSettings.imageAspectRatio.ifBlank { "Automatisch" }
                                val sizeLabel = aiSettings.imageSize.ifBlank {
                                    caps.supportedImageSizes.firstOrNull() ?: "1K"
                                }
                                MonolithFilterChip(
                                    selected = false,
                                    shape = LocalMonolithButtonShape.current,
                                    onClick = { showImageFormatDialog = true },
                                    label = { Text("Bild: $ratioLabel · $sizeLabel") },
                                )
                            }
                            if (caps.supportsWebSearch) {
                                MonolithFilterChip(
                                    selected = aiSettings.webSearchEnabled,
                                    shape = LocalMonolithButtonShape.current,
                                    onClick = {
                                        AiSettingsStore.update { it.copy(webSearchEnabled = !it.webSearchEnabled) }
                                    },
                                    label = { Text("Web-Suche") },
                                )
                            }
                            if (caps.supportsImageSearch) {
                                MonolithFilterChip(
                                    selected = aiSettings.imageSearchEnabled,
                                    shape = LocalMonolithButtonShape.current,
                                    onClick = {
                                        AiSettingsStore.update { it.copy(imageSearchEnabled = !it.imageSearchEnabled) }
                                    },
                                    label = { Text("Bild-Suche") },
                                )
                            }
                            if (caps.supportsUrlContext) {
                                MonolithFilterChip(
                                    selected = aiSettings.urlContextEnabled,
                                    shape = LocalMonolithButtonShape.current,
                                    onClick = {
                                        AiSettingsStore.update { it.copy(urlContextEnabled = !it.urlContextEnabled) }
                                    },
                                    label = { Text("URL-Kontext") },
                                )
                            }
                            if (caps.supportsCodeExecution) {
                                MonolithFilterChip(
                                    selected = aiSettings.codeExecutionEnabled,
                                    shape = LocalMonolithButtonShape.current,
                                    onClick = {
                                        AiSettingsStore.update { it.copy(codeExecutionEnabled = !it.codeExecutionEnabled) }
                                    },
                                    label = { Text("Code") },
                                )
                            }
                        }
                    }

                    // Pending attachments preview
                    if (pendingAttachments.isNotEmpty()) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            pendingAttachments.forEach { att ->
                                AttachmentPreviewChip(
                                    attachment = att,
                                    onRemove = { pendingAttachments.remove(att) },
                                )
                            }
                        }
                    }

                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = MaterialTheme.shapes.extraLarge,
                        color = MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = 0.94f),
                        border = BorderStroke(
                            1.dp,
                            MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f),
                        ),
                        tonalElevation = 3.dp,
                        shadowElevation = 2.dp,
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(start = 6.dp, end = 6.dp, top = 4.dp, bottom = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            IconButton(
                                onClick = {
                                    localPickerRequest = LocalPickerRequest(
                                        mode = LocalPickerMode.FILES_AND_FOLDERS_MULTI,
                                        title = "Dateien anhängen",
                                        initialDirectory = currentDirectory.ifBlank {
                                            Environment.getExternalStorageDirectory().absolutePath
                                        },
                                        onConfirm = { paths ->
                                            val added = paths.mapNotNull { p ->
                                                attachmentFromLocalFile(File(p), caps)
                                            }
                                            pendingAttachments.addAll(added)
                                            if (added.size < paths.size) {
                                                scope.launch {
                                                    snackbarHostState.showSnackbar(
                                                        "Einige gewählte Dateien werden von diesem Modell nicht unterstützt.",
                                                    )
                                                }
                                            }
                                        },
                                    )
                                },
                                enabled = !isStreaming,
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.Add,
                                    contentDescription = "Dateien aus Monolith anhängen",
                                )
                            }

                            TextField(
                                value = inputText,
                                onValueChange = { inputText = it },
                                placeholder = {
                                    Text(
                                        text = when {
                                            !hasApiAccess -> "API-Zugang in KI-Einstellungen hinzufügen…"
                                            caps.supportsImageOutput -> "Bild beschreiben oder bearbeiten…"
                                            else -> "Nachricht schreiben…"
                                        },
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                },
                                maxLines = 4,
                                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                                keyboardActions = KeyboardActions(
                                    onSend = { sendUserMessage(inputText) },
                                ),
                                colors = TextFieldDefaults.colors(
                                    focusedContainerColor = Color.Transparent,
                                    unfocusedContainerColor = Color.Transparent,
                                    disabledContainerColor = Color.Transparent,
                                    focusedIndicatorColor = Color.Transparent,
                                    unfocusedIndicatorColor = Color.Transparent,
                                    disabledIndicatorColor = Color.Transparent,
                                ),
                                modifier = Modifier.weight(1f),
                            )

                            if (isStreaming) {
                                FilledIconButton(
                                    onClick = {
                                        activeJob?.cancel()
                                        activeJob = null
                                        isStreaming = false
                                    },
                                    shape = LocalMonolithButtonShape.current,
                                    modifier = Modifier.size(40.dp),
                                    colors = IconButtonDefaults.filledIconButtonColors(
                                        containerColor = MaterialTheme.colorScheme.primaryContainer,
                                        contentColor = MaterialTheme.colorScheme.primary,
                                    ),
                                ) {
                                    Icon(
                                        imageVector = Icons.Outlined.Stop,
                                        contentDescription = "Abbrechen",
                                        modifier = Modifier.size(20.dp),
                                    )
                                }
                            } else {
                                FilledIconButton(
                                    onClick = { sendUserMessage(inputText) },
                                    enabled = inputText.isNotBlank() || pendingAttachments.isNotEmpty(),
                                    shape = LocalMonolithButtonShape.current,
                                    modifier = Modifier.size(40.dp),
                                    colors = IconButtonDefaults.filledIconButtonColors(
                                        containerColor = MaterialTheme.colorScheme.primary,
                                        contentColor = MaterialTheme.colorScheme.onPrimary,
                                        disabledContainerColor = MaterialTheme.colorScheme.surfaceVariant,
                                        disabledContentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                    ),
                                ) {
                                    Icon(
                                        imageVector = Icons.AutoMirrored.Filled.Send,
                                        contentDescription = "Senden",
                                        modifier = Modifier.size(18.dp),
                                    )
                                }
                            }
                        }
                    }
                }
            },
        ) { innerPadding ->
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                        .padding(horizontal = 16.dp, vertical = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Surface(
                        shape = LocalMonolithButtonShape.current,
                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                        modifier = Modifier.clickable { showModelDialog = true },
                    ) {
                        Row(
                            modifier = Modifier.padding(start = 12.dp, end = 8.dp, top = 7.dp, bottom = 7.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Text(
                                text = currentModelOption.label,
                                style = MaterialTheme.typography.labelLarge,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Icon(
                                imageVector = Icons.Outlined.ExpandMore,
                                contentDescription = "Modell wählen",
                                modifier = Modifier.size(18.dp),
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }

                    if (currentThinkingOption != null) {
                        Box {
                            Surface(
                                shape = LocalMonolithButtonShape.current,
                                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                                modifier = Modifier.clickable { thinkingMenuExpanded = true },
                            ) {
                                Row(
                                    modifier = Modifier.padding(start = 12.dp, end = 8.dp, top = 7.dp, bottom = 7.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                                ) {
                                    Text(
                                        text = currentThinkingOption.label,
                                        style = MaterialTheme.typography.labelLarge,
                                        color = MaterialTheme.colorScheme.onSurface,
                                        maxLines = 1,
                                    )
                                    Icon(
                                        imageVector = Icons.Outlined.ExpandMore,
                                        contentDescription = "Denkaufwand wählen",
                                        modifier = Modifier.size(18.dp),
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }

                            DropdownMenu(
                                expanded = thinkingMenuExpanded,
                                onDismissRequest = { thinkingMenuExpanded = false },
                                shape = CutCornerShape(10.dp),
                                containerColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                                tonalElevation = 6.dp,
                                shadowElevation = 10.dp,
                            ) {
                                caps.supportedThinkingLevels.forEach { option ->
                                    val isSelected = currentThinkingOption.id == option.id
                                    Box(
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                                    ) {
                                        Surface(
                                            shape = CutCornerShape(8.dp),
                                            color = if (isSelected) {
                                                monolithSelectedDialogOptionColor()
                                            } else {
                                                Color.Transparent
                                            },
                                            border = if (isSelected) {
                                                BorderStroke(1.2.dp, MaterialTheme.colorScheme.primary)
                                            } else {
                                                null
                                            },
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .clickable {
                                                    thinkingMenuExpanded = false
                                                    AiSettingsStore.update { it.copy(thinkingLevel = option.id) }
                                                },
                                        ) {
                                            Text(
                                                text = option.label,
                                                style = MaterialTheme.typography.bodyMedium,
                                                fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal,
                                                color = if (isSelected) {
                                                    MaterialTheme.colorScheme.primary
                                                } else {
                                                    MaterialTheme.colorScheme.onSurface
                                                },
                                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f),
                ) {
                    if (messages.isNotEmpty()) {
                        LazyColumn(
                            state = listState,
                            modifier = Modifier.fillMaxSize(),
                            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            items(messages, key = { it.id }) { msg ->
                                ChatBubble(
                                    message = msg,
                                    isStreamingThis = isStreaming && msg.id == messages.lastOrNull()?.id && msg.role == ChatRole.ASSISTANT,
                                    onOpenImage = onOpenImage,
                                    onSaveGeneratedImage = { media ->
                                        scope.launch {
                                            val savedPath = withContext(Dispatchers.IO) {
                                                saveImageToPictures(context, media)
                                            }
                                            if (savedPath != null) {
                                                snackbarHostState.showSnackbar("Bild gespeichert: $savedPath")
                                            } else {
                                                snackbarHostState.showSnackbar("Bild konnte nicht gespeichert werden.")
                                            }
                                        }
                                    },
                                    onEditGeneratedImage = { media ->
                                        val file = File(media.localPath)
                                        if (file.exists()) {
                                            pendingAttachments.add(
                                                AiAttachment(
                                                    id = UUID.randomUUID().toString(),
                                                    fileName = media.fileName,
                                                    mimeType = media.mimeType,
                                                    kind = AiAttachmentKind.IMAGE,
                                                    localPath = media.localPath,
                                                    sizeBytes = file.length(),
                                                ),
                                            )
                                        }
                                    },
                                )
                            }
                        }
                    }
                }
            }
        }

        MonolithToolStarMenu(
            expanded = starMenuExpanded,
            anchorCenter = starAnchorCenter,
            anchorIcon = Icons.Outlined.ViewInAr,
            activeDestination = MonolithToolDestination.AI,
            onAnchorClick = {
                starMenuExpanded = false
                activeJob?.cancel()
                onBack()
            },
            onSelectFiles = {
                activeJob?.cancel()
                onBack()
            },
            onSelectArchives = {
                activeJob?.cancel()
                onOpenArchives()
            },
            onSelectStorage = {
                activeJob?.cancel()
                onOpenStorage()
            },
            onSelectDownloader = {
                activeJob?.cancel()
                onOpenDownloader()
            },
            onSelectApps = {
                activeJob?.cancel()
                onSelectApps()
            },
            onSelectAi = {
                starMenuExpanded = false
            },
            onDismiss = { starMenuExpanded = false },
        )

        MonolithCornerMenuOverlay(
            expanded = menuExpanded,
            anchorCenter = menuAnchorCenter,
            items = listOf(
                CornerMenuItem(
                    id = "new_chat",
                    label = "Neuer Chat",
                    onClick = {
                        if (messages.isEmpty() && previousInteractionId == null) {
                            startNewChat()
                        } else {
                            showNewChatConfirm = true
                        }
                    },
                ),
                CornerMenuItem(
                    id = "history",
                    label = "Chatverlauf",
                    onClick = {
                        historySessions = AiChatHistoryStore.loadSessions(context)
                        showHistoryDialog = true
                    },
                ),
                CornerMenuItem(
                    id = "ai_settings",
                    label = "KI-Einstellungen",
                    onClick = {
                        openAddApiOnSettingsStart = false
                        showAiSettings = true
                    },
                ),
                CornerMenuItem(
                    id = "settings",
                    label = "App-Einstellungen",
                    onClick = onOpenSettings,
                ),
            ),
            onDismiss = { menuExpanded = false },
        )
    }

    localPickerRequest?.let { req ->
        LocalPathPickerDialog(
            request = req,
            defaultRootDir = currentDirectory.ifBlank {
                Environment.getExternalStorageDirectory().absolutePath
            },
            onDismiss = { localPickerRequest = null },
        )
    }

    if (showHistoryDialog) {
        val dateFormat = remember { SimpleDateFormat("dd.MM.yyyy · HH:mm", Locale.GERMAN) }
        var showClearHistoryConfirm by remember { mutableStateOf(false) }
        MonolithDialog(
            onDismissRequest = { showHistoryDialog = false },
            title = "Chatverlauf",
            wide = true,
            dismissLabel = if (historySessions.isNotEmpty()) "Alle löschen" else null,
            onDismissClick = if (historySessions.isNotEmpty()) {
                { showClearHistoryConfirm = true }
            } else {
                null
            },
            confirmLabel = "Schließen",
            onConfirmClick = { showHistoryDialog = false },
        ) {
            if (historySessions.isEmpty()) {
                Text(
                    text = "Noch keine gespeicherten Chats vorhanden.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else {
                historySessions.forEach { session ->
                    val isCurrent = session.id == currentSessionId
                    val msgCount = session.messages.size
                    val msgLabel = if (msgCount == 1) "1 Nachricht" else "$msgCount Nachrichten"
                    val timeLabel = dateFormat.format(Date(session.updatedAtMs))
                    MonolithDialogOption(
                        label = session.title,
                        subtitle = "$timeLabel · $msgLabel",
                        selected = isCurrent,
                        onClick = {
                            activeJob?.cancel()
                            activeJob = null
                            isStreaming = false
                            messages.clear()
                            messages.addAll(session.messages)
                            pendingAttachments.clear()
                            currentSessionId = session.id
                            previousInteractionId = session.previousInteractionId
                            nextMessageId = (session.messages.maxOfOrNull { it.id } ?: 0L) + 1L
                            showHistoryDialog = false
                        },
                        trailing = {
                            IconButton(
                                onClick = {
                                    AiChatHistoryStore.deleteSession(context, session.id)
                                    historySessions = AiChatHistoryStore.loadSessions(context)
                                    if (currentSessionId == session.id) {
                                        startNewChat()
                                    }
                                },
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.DeleteOutline,
                                    contentDescription = "Chat löschen",
                                )
                            }
                        },
                    )
                }
            }
        }

        if (showClearHistoryConfirm) {
            MonolithDialog(
                onDismissRequest = { showClearHistoryConfirm = false },
                title = "Chatverlauf löschen",
                dismissLabel = "Abbrechen",
                onDismissClick = { showClearHistoryConfirm = false },
                confirmLabel = "Alle löschen",
                onConfirmClick = {
                    showClearHistoryConfirm = false
                    AiChatHistoryStore.clearAll(context)
                    historySessions = emptyList()
                    startNewChat()
                },
            ) {
                Text(
                    "Möchtest du wirklich alle gespeicherten Chats unwiderruflich löschen?",
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
        }
    }

    if (showNewChatConfirm) {
        MonolithDialog(
            onDismissRequest = { showNewChatConfirm = false },
            title = "Neuer Chat",
            dismissLabel = "Abbrechen",
            onDismissClick = { showNewChatConfirm = false },
            confirmLabel = "Neu starten",
            onConfirmClick = {
                showNewChatConfirm = false
                startNewChat()
            },
        ) {
            Text(
                "Der aktuelle Chatverlauf geht dabei verloren. Möchtest du wirklich einen neuen Chat starten?",
            )
        }
    }

    if (showModelDialog) {
        val groupedByFolder = remember(availableModels) {
            availableModels
                .groupBy { it.folder }
                .entries
                .map { it.key to it.value }
        }
        val query = modelSearchQuery.trim()
        val searchMatches = remember(availableModels, query) {
            if (query.isEmpty()) {
                emptyList()
            } else {
                val q = query.lowercase()
                availableModels.filter {
                    it.label.lowercase().contains(q) ||
                        it.id.lowercase().contains(q) ||
                        it.folder.lowercase().contains(q)
                }
            }
        }
        val activeFolder = selectedModelFolder
        MonolithDialog(
            onDismissRequest = {
                showModelDialog = false
                selectedModelFolder = null
                modelSearchQuery = ""
            },
            title = activeFolder ?: "Modell wählen",
            dismissLabel = when {
                activeFolder != null -> "Zurück"
                activeAccount != null -> "Aktualisieren"
                else -> null
            },
            onDismissClick = when {
                activeFolder != null -> {
                    { selectedModelFolder = null }
                }
                activeAccount != null -> {
                    { refreshModels(forceRefresh = true) }
                }
                else -> null
            },
            dismissEnabled = activeFolder != null || !isLoadingModels,
            confirmLabel = "Schließen",
            onConfirmClick = {
                showModelDialog = false
                selectedModelFolder = null
                modelSearchQuery = ""
            },
        ) {
            if (aiSettings.accounts.size > 1 && activeFolder == null) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    aiSettings.accounts.forEach { acc: AiProviderAccount ->
                        MonolithFilterChip(
                            selected = acc.id == activeAccount?.id,
                            shape = LocalMonolithButtonShape.current,
                            onClick = {
                                selectedModelFolder = null
                                AiSettingsStore.selectAccount(acc.id)
                            },
                            label = { Text(acc.label) },
                        )
                    }
                }
            }

            if (activeFolder == null) {
                OutlinedTextField(
                    value = modelSearchQuery,
                    onValueChange = { modelSearchQuery = it },
                    placeholder = { Text("Modell suchen…") },
                    leadingIcon = {
                        Icon(
                            imageVector = Icons.Outlined.Search,
                            contentDescription = null,
                        )
                    },
                    trailingIcon = {
                        if (modelSearchQuery.isNotEmpty()) {
                            IconButton(onClick = { modelSearchQuery = "" }) {
                                Icon(
                                    imageVector = Icons.Outlined.Close,
                                    contentDescription = "Leeren",
                                )
                            }
                        }
                    },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
            }

            if (isLoadingModels) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.padding(bottom = 4.dp),
                ) {
                    CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                    Text(
                        text = "Verfügbare Modelle werden geladen…",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            } else if (activeAccount == null) {
                Text(
                    text = "Ohne API-Zugang wird die Standardliste angezeigt.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else if (modelsLoadError != null) {
                Text(
                    text = "Abruf fehlgeschlagen ($modelsLoadError). Standardliste wird angezeigt.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                )
            }

            if (query.isNotEmpty() && activeFolder == null) {
                if (searchMatches.isEmpty()) {
                    Text(
                        text = "Keine passenden Modelle gefunden.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                } else {
                    searchMatches.forEach { option ->
                        MonolithDialogOption(
                            label = option.label,
                            subtitle = option.folder,
                            selected = currentModelOption.id == option.id,
                            onClick = {
                                AiSettingsStore.update {
                                    it.copy(
                                        modelId = option.id,
                                        thinkingLevel = option.capabilities.defaultThinkingLevel?.id.orEmpty(),
                                    )
                                }
                                showModelDialog = false
                                selectedModelFolder = null
                                modelSearchQuery = ""
                            },
                        )
                    }
                }
            } else if (activeFolder == null) {
                if (groupedByFolder.size == 1) {
                    groupedByFolder.first().second.forEach { option ->
                        MonolithDialogOption(
                            label = option.label,
                            selected = currentModelOption.id == option.id,
                            onClick = {
                                AiSettingsStore.update {
                                    it.copy(
                                        modelId = option.id,
                                        thinkingLevel = option.capabilities.defaultThinkingLevel?.id.orEmpty(),
                                    )
                                }
                                showModelDialog = false
                                modelSearchQuery = ""
                            },
                        )
                    }
                } else {
                    groupedByFolder.forEach { (folderName, modelsInFolder) ->
                        val isFolderActive = currentModelOption.folder == folderName
                        val countText = if (modelsInFolder.size == 1) {
                            "1 Modell"
                        } else {
                            "${modelsInFolder.size} Modelle"
                        }
                        val folderSubtitle = if (isFolderActive) {
                            "$countText · ${currentModelOption.label.removePrefix("Gemini ")}"
                        } else {
                            countText
                        }
                        Surface(
                            modifier = Modifier.fillMaxWidth(),
                            shape = CutCornerShape(8.dp),
                            color = if (isFolderActive) {
                                monolithSelectedDialogOptionColor()
                            } else {
                                MaterialTheme.colorScheme.surfaceContainerHigh
                            },
                            border = BorderStroke(
                                width = if (isFolderActive) 1.3.dp else 1.dp,
                                color = if (isFolderActive) {
                                    MaterialTheme.colorScheme.primary
                                } else {
                                    MaterialTheme.colorScheme.outlineVariant
                                },
                            ),
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { selectedModelFolder = folderName }
                                    .padding(horizontal = 12.dp, vertical = 12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.Folder,
                                    contentDescription = null,
                                    tint = if (isFolderActive) {
                                        MaterialTheme.colorScheme.primary
                                    } else {
                                        MaterialTheme.colorScheme.onSurfaceVariant
                                    },
                                    modifier = Modifier.size(22.dp),
                                )
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = folderName,
                                        style = MaterialTheme.typography.bodyLarge,
                                        fontWeight = if (isFolderActive) FontWeight.SemiBold else FontWeight.Normal,
                                    )
                                    Text(
                                        text = folderSubtitle,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                                Icon(
                                    imageVector = Icons.Outlined.ChevronRight,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(20.dp),
                                )
                            }
                        }
                    }
                }
            } else {
                val modelsInFolder = groupedByFolder.firstOrNull { it.first == activeFolder }?.second.orEmpty()
                modelsInFolder.forEach { option ->
                    MonolithDialogOption(
                        label = option.label,
                        selected = currentModelOption.id == option.id,
                        onClick = {
                            AiSettingsStore.update { it.copy(modelId = option.id, thinkingLevel = "") }
                            showModelDialog = false
                            selectedModelFolder = null
                            modelSearchQuery = ""
                        },
                    )
                }
            }
        }
    }

    if (showImageFormatDialog) {
        val ratios = listOf("" to "Automatisch") + caps.supportedAspectRatios.map { it to it }
        val activeSize = aiSettings.imageSize.ifBlank {
            caps.supportedImageSizes.firstOrNull().orEmpty()
        }
        MonolithDialog(
            onDismissRequest = { showImageFormatDialog = false },
            title = "Bildformat",
            confirmLabel = "Schließen",
            onConfirmClick = { showImageFormatDialog = false },
        ) {
            Text(
                text = "Seitenverhältnis",
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.primary,
            )
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                ratios.forEach { (value, label) ->
                    MonolithFilterChip(
                        selected = aiSettings.imageAspectRatio == value,
                        shape = LocalMonolithButtonShape.current,
                        onClick = { AiSettingsStore.update { it.copy(imageAspectRatio = value) } },
                        label = { Text(label) },
                    )
                }
            }

            if (caps.supportedImageSizes.isNotEmpty()) {
                Text(
                    text = "Auflösung",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary,
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    caps.supportedImageSizes.forEach { size ->
                        MonolithFilterChip(
                            selected = activeSize == size,
                            shape = LocalMonolithButtonShape.current,
                            onClick = { AiSettingsStore.update { it.copy(imageSize = size) } },
                            label = { Text(size) },
                        )
                    }
                }
            }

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
                        text = "Text & Bild kombinieren",
                        style = MaterialTheme.typography.bodyLarge,
                    )
                    Text(
                        text = "Erlaubt neben generierten Bildern auch begleitende Textantworten.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                MonolithSwitch(
                    checked = aiSettings.imageIncludeText,
                    onCheckedChange = { enabled ->
                        AiSettingsStore.update { it.copy(imageIncludeText = enabled) }
                    },
                )
            }
        }
    }
}

@Composable
private fun AttachmentPreviewChip(
    attachment: AiAttachment,
    onRemove: () -> Unit,
) {
    Surface(
        shape = MaterialTheme.shapes.small,
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        Row(
            modifier = Modifier.padding(start = 6.dp, end = 2.dp, top = 4.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            if (attachment.kind == AiAttachmentKind.IMAGE) {
                AsyncImage(
                    model = File(attachment.localPath),
                    contentDescription = attachment.fileName,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .size(28.dp)
                        .clip(MaterialTheme.shapes.extraSmall),
                )
            } else {
                Icon(
                    imageVector = Icons.Outlined.Description,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                    tint = MaterialTheme.colorScheme.primary,
                )
            }
            Text(
                text = attachment.fileName,
                style = MaterialTheme.typography.labelMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.widthIn(max = 120.dp),
            )
            IconButton(
                onClick = onRemove,
                modifier = Modifier.size(24.dp),
            ) {
                Icon(
                    imageVector = Icons.Outlined.Close,
                    contentDescription = "Entfernen",
                    modifier = Modifier.size(14.dp),
                )
            }
        }
    }
}

@Composable
private fun ChatBubble(
    message: AiChatMessage,
    isStreamingThis: Boolean,
    onOpenImage: (String) -> Unit,
    onSaveGeneratedImage: (AiGeneratedMedia) -> Unit,
    onEditGeneratedImage: (AiGeneratedMedia) -> Unit,
) {
    val isUser = message.role == ChatRole.USER
    val isError = message.role == ChatRole.ERROR
    val alignment = if (isUser) Alignment.CenterEnd else Alignment.CenterStart

    val containerColor = when {
        isUser -> MaterialTheme.colorScheme.primaryContainer
        isError -> MaterialTheme.colorScheme.errorContainer
        else -> MaterialTheme.colorScheme.surfaceVariant
    }
    val contentColor = when {
        isUser -> MaterialTheme.colorScheme.onPrimaryContainer
        isError -> MaterialTheme.colorScheme.onErrorContainer
        else -> MaterialTheme.colorScheme.onSurfaceVariant
    }

    var processExpanded by remember(message.id) { mutableStateOf(false) }

    Box(
        modifier = Modifier.fillMaxWidth(),
        contentAlignment = alignment,
    ) {
        Surface(
            modifier = Modifier.widthIn(max = 320.dp),
            shape = MaterialTheme.shapes.medium,
            color = containerColor,
            contentColor = contentColor,
        ) {
            SelectionContainer {
                Column(
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    if (message.attachments.isNotEmpty()) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            message.attachments.forEach { att ->
                                if (att.kind == AiAttachmentKind.IMAGE) {
                                    AsyncImage(
                                        model = File(att.localPath),
                                        contentDescription = att.fileName,
                                        contentScale = ContentScale.Crop,
                                        modifier = Modifier
                                            .size(84.dp)
                                            .clip(MaterialTheme.shapes.small)
                                            .clickable { onOpenImage(att.localPath) },
                                    )
                                } else {
                                    Surface(
                                        shape = MaterialTheme.shapes.small,
                                        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.6f),
                                    ) {
                                        Row(
                                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                                        ) {
                                            Icon(
                                                imageVector = Icons.Outlined.Description,
                                                contentDescription = null,
                                                modifier = Modifier.size(14.dp),
                                            )
                                            Text(
                                                text = att.fileName,
                                                style = MaterialTheme.typography.labelSmall,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                        }
                                    }
                                }
                                if (message.modelLabel != null) {
                                    val metaText = if (message.thinkingLabel != null) {
                                        "${message.modelLabel} · ${message.thinkingLabel}"
                                    } else {
                                        message.modelLabel
                                    }
                                    Text(
                                        text = metaText,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.72f),
                                        modifier = Modifier.padding(top = 2.dp),
                                    )
                                }
                            }
                        }
                    }

                    if (message.thinkingSteps.isNotEmpty()) {
                        val toolCount = message.thinkingSteps.count { it.type == ThinkingStepType.TOOL_CALL }
                        val hasThought = message.thinkingSteps.any { it.type == ThinkingStepType.THOUGHT && it.text.isNotBlank() }
                        val headerText = when {
                            hasThought && toolCount > 0 -> "Denkprozess · $toolCount Tool${if (toolCount == 1) "" else "s"}"
                            hasThought -> "Denkprozess"
                            else -> "Tool-Aufrufe ($toolCount)"
                        }
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { processExpanded = !processExpanded }
                                .padding(vertical = 2.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Icon(
                                imageVector = if (hasThought) Icons.Outlined.Psychology else Icons.Outlined.Build,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(15.dp),
                            )
                            Text(
                                text = headerText,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.weight(1f),
                            )
                            Icon(
                                imageVector = if (processExpanded) {
                                    Icons.Outlined.ExpandLess
                                } else {
                                    Icons.Outlined.ExpandMore
                                },
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(16.dp),
                            )
                        }
                        AnimatedVisibility(visible = processExpanded) {
                            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                message.thinkingSteps.forEach { step ->
                                    when (step.type) {
                                        ThinkingStepType.THOUGHT -> {
                                            if (step.text.isNotBlank()) {
                                                Surface(
                                                    shape = MaterialTheme.shapes.small,
                                                    color = MaterialTheme.colorScheme.surface.copy(alpha = 0.55f),
                                                    modifier = Modifier.fillMaxWidth(),
                                                ) {
                                                    Text(
                                                        text = step.text.trim(),
                                                        style = MaterialTheme.typography.bodySmall,
                                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                        modifier = Modifier.padding(8.dp),
                                                    )
                                                }
                                            }
                                        }
                                        ThinkingStepType.TOOL_CALL -> {
                                            Surface(
                                                shape = MaterialTheme.shapes.small,
                                                color = MaterialTheme.colorScheme.surface.copy(alpha = 0.55f),
                                                modifier = Modifier.fillMaxWidth(),
                                            ) {
                                                Column(
                                                    modifier = Modifier.padding(8.dp),
                                                    verticalArrangement = Arrangement.spacedBy(2.dp),
                                                ) {
                                                    Row(
                                                        verticalAlignment = Alignment.CenterVertically,
                                                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                                                    ) {
                                                        Icon(
                                                            imageVector = Icons.Outlined.Build,
                                                            contentDescription = null,
                                                            tint = MaterialTheme.colorScheme.secondary,
                                                            modifier = Modifier.size(12.dp),
                                                        )
                                                        Text(
                                                            text = "${step.toolName}(${step.toolArguments})",
                                                            style = MaterialTheme.typography.labelSmall.copy(
                                                                fontFamily = FontFamily.Monospace,
                                                            ),
                                                            color = MaterialTheme.colorScheme.primary,
                                                        )
                                                    }
                                                    if (step.toolResultPreview.isNotBlank()) {
                                                        Text(
                                                            text = step.toolResultPreview,
                                                            style = MaterialTheme.typography.bodySmall.copy(
                                                                fontFamily = FontFamily.Monospace,
                                                            ),
                                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                            maxLines = 4,
                                                            overflow = TextOverflow.Ellipsis,
                                                        )
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }
                                if (message.modelLabel != null) {
                                    val metaText = if (message.thinkingLabel != null) {
                                        "${message.modelLabel} · ${message.thinkingLabel}"
                                    } else {
                                        message.modelLabel
                                    }
                                    Text(
                                        text = metaText,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.72f),
                                        modifier = Modifier.padding(top = 2.dp),
                                    )
                                }
                            }
                        }
                    }

                    if (!message.toolStatus.isNullOrBlank()) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(12.dp),
                                strokeWidth = 1.5.dp,
                            )
                            Text(
                                text = message.toolStatus,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary,
                            )
                        }
                    }

                    message.generatedMedia.forEach { media ->
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            AsyncImage(
                                model = File(media.localPath),
                                contentDescription = media.fileName,
                                contentScale = ContentScale.FillWidth,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(max = 300.dp)
                                    .clip(MaterialTheme.shapes.small)
                                    .clickable { onOpenImage(media.localPath) },
                            )
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                OutlinedButton(
                                    onClick = { onSaveGeneratedImage(media) },
                                    shape = LocalMonolithButtonShape.current,
                                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                                ) {
                                    Icon(
                                        imageVector = Icons.Outlined.Download,
                                        contentDescription = null,
                                        modifier = Modifier.size(16.dp),
                                    )
                                    Text(
                                        text = "Speichern",
                                        style = MaterialTheme.typography.labelSmall,
                                        modifier = Modifier.padding(start = 4.dp),
                                    )
                                }
                                TextButton(
                                    onClick = { onEditGeneratedImage(media) },
                                    shape = LocalMonolithButtonShape.current,
                                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                                ) {
                                    Icon(
                                        imageVector = Icons.Outlined.AutoFixHigh,
                                        contentDescription = null,
                                        modifier = Modifier.size(16.dp),
                                    )
                                    Text(
                                        text = "Bearbeiten",
                                        style = MaterialTheme.typography.labelSmall,
                                        modifier = Modifier.padding(start = 4.dp),
                                    )
                                }
                            }
                        }
                    }

                    if (message.text.isNotEmpty()) {
                        if (isUser || isError) {
                            Text(
                                text = message.text,
                                style = MaterialTheme.typography.bodyMedium,
                            )
                        } else {
                            MarkdownText(
                                text = message.text,
                                color = contentColor,
                            )
                        }
                    } else if (isStreamingThis && message.toolStatus.isNullOrBlank() && message.generatedMedia.isEmpty()) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(14.dp),
                                strokeWidth = 1.8.dp,
                            )
                            Text(
                                text = "Denke nach…",
                                style = MaterialTheme.typography.bodySmall,
                            )
                        }
                    }

                    if (!isUser && !isError && message.modelLabel != null) {
                        val metaText = if (message.thinkingLabel != null) {
                            "${message.modelLabel} · ${message.thinkingLabel}"
                        } else {
                            message.modelLabel
                        }
                        Text(
                            text = metaText,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.72f),
                        )
                    }
                }
            }
        }
    }
}

private fun attachmentFromLocalFile(
    file: File,
    caps: AiModelCapabilities,
): AiAttachment? {
    if (!file.exists() || !file.isFile) return null
    val ext = file.extension.lowercase()
    val mime = MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext) ?: "application/octet-stream"
    val kind = classifyAttachmentKind(mime, file.name)
    val allowed = when (kind) {
        AiAttachmentKind.IMAGE -> caps.supportsImageInput
        AiAttachmentKind.DOCUMENT -> caps.supportsDocumentInput
        AiAttachmentKind.AUDIO -> caps.supportsAudioInput
        AiAttachmentKind.VIDEO -> caps.supportsVideoInput
        AiAttachmentKind.TEXT_FILE -> true
    }
    if (!allowed) return null
    return AiAttachment(
        id = UUID.randomUUID().toString(),
        fileName = file.name,
        mimeType = mime,
        kind = kind,
        localPath = file.absolutePath,
        sizeBytes = file.length(),
    )
}

private fun classifyAttachmentKind(
    mime: String,
    fileName: String,
): AiAttachmentKind {
    val lowerMime = mime.lowercase()
    val ext = fileName.substringAfterLast('.', "").lowercase()
    return when {
        lowerMime.startsWith("image/") -> AiAttachmentKind.IMAGE
        lowerMime.startsWith("audio/") -> AiAttachmentKind.AUDIO
        lowerMime.startsWith("video/") -> AiAttachmentKind.VIDEO
        lowerMime == "application/pdf" -> AiAttachmentKind.DOCUMENT
        lowerMime.startsWith("text/") || ext in setOf(
            "txt", "md", "json", "xml", "yaml", "yml", "csv", "log",
            "kt", "java", "py", "js", "ts", "html", "css", "sh", "gradle", "kts",
        ) -> AiAttachmentKind.TEXT_FILE
        else -> AiAttachmentKind.DOCUMENT
    }
}

private fun saveImageToPictures(
    context: Context,
    media: AiGeneratedMedia,
): String? {
    return runCatching {
        val src = File(media.localPath)
        if (!src.exists()) return null
        val picturesDir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES)
        val targetDir = File(picturesDir, "Monolith").apply { mkdirs() }
        val targetFile = File(targetDir, media.fileName)
        src.copyTo(targetFile, overwrite = true)
        MediaScannerConnection.scanFile(context, arrayOf(targetFile.absolutePath), arrayOf(media.mimeType), null)
        targetFile.absolutePath
    }.getOrNull()
}
