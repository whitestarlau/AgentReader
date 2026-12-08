package com.agentreader.mobile.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.agentreader.mobile.sync.SettingsFile
import kotlinx.coroutines.launch

enum class SettingsPage {
    Root, Appearance, Ai, Sync, ReadAloud, Library, About;

    companion object {
        /** Deep-link / screenshot entry ("appearance", "ai"…); an unknown name opens the list. */
        fun byName(name: String?): SettingsPage =
            name?.let { wanted -> entries.firstOrNull { it.name.equals(wanted, ignoreCase = true) } }
                ?: Root
    }
}

/**
 * Settings as the prototype draws it: a grouped list of destinations, each opening a focused
 * subpage. Nothing here needs a tab row, and the root page doubles as the app's "about" card.
 */
@Composable
fun SettingsScreen(
    controller: SyncController?,
    ai: AiSettingsController?,
    readAloudSettings: SettingsFile?,
    appearance: ReaderAppearance,
    onAppearanceChange: (ReaderAppearance) -> Unit,
    onlineTtsKeyProvider: (() -> String)?,
    onOnlineTtsKeyChange: ((String) -> Unit)?,
    /** The platform voice, so 设置 → 朗读 can report it, audition it and pick a voice. */
    systemVoice: com.agentreader.mobile.tts.SystemVoiceEngine? = null,
    onLibraryChanged: () -> Unit,
    modifier: Modifier = Modifier,
    dataDirectory: DataDirectoryInfo? = null,
    onChangeDataDirectory: (() -> Unit)? = null,
    onResetDataDirectory: (() -> Unit)? = null,
    onRevealDataDirectory: (() -> Unit)? = null,
    /**
     * The subpage on screen. The caller owns it ([AppNavigation]) so the system back gesture can
     * close it: a page that only the in-app "‹ 返回设置" bar could leave felt like a trap.
     */
    page: SettingsPage = SettingsPage.Root,
    onPageChange: (SettingsPage) -> Unit = {},
) {
    if (page != SettingsPage.Root) {
        Column(modifier.fillMaxSize()) {
            SettingsBackBar(title(page), onBack = { onPageChange(SettingsPage.Root) })
            Box(
                Modifier.weight(1f).fillMaxWidth(),
                contentAlignment = Alignment.TopCenter,
            ) {
                Box(Modifier.widthIn(max = 720.dp).fillMaxHeight()) {
                    when (page) {
                    SettingsPage.Appearance -> AppearanceSettings(
                        appearance = appearance,
                        onChange = onAppearanceChange,
                    )

                    SettingsPage.Ai -> AiSettings(ai)
                    SettingsPage.Sync -> SyncSettings(controller)
                    SettingsPage.ReadAloud -> ReadAloudSettings(
                        settings = readAloudSettings,
                        onlineTtsKeyProvider = onlineTtsKeyProvider,
                        onOnlineTtsKeyChange = onOnlineTtsKeyChange,
                        systemVoice = systemVoice,
                    )

                    SettingsPage.Library -> LibrarySettings(
                        controller = controller,
                        onLibraryChanged = onLibraryChanged,
                        dataDirectory = dataDirectory,
                        onChangeDataDirectory = onChangeDataDirectory,
                        onResetDataDirectory = onResetDataDirectory,
                        onRevealDataDirectory = onRevealDataDirectory,
                    )

                    SettingsPage.About -> AboutSettings()
                    SettingsPage.Root -> Unit
                    }
                }
            }
        }
        return
    }

    Box(modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        Column(
            Modifier
                .widthIn(max = 720.dp)
                .fillMaxHeight()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp),
        ) {
        ArPageHead(
            title = "设置",
            subtitle = "阅读、AI 与同步，一台设备改完就同步",
            modifier = Modifier.padding(top = 4.dp),
        )

        Row(
            Modifier
                .fillMaxWidth()
                .padding(top = 10.dp, bottom = 16.dp)
                .padding(horizontal = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Box(
                Modifier
                    .size(52.dp)
                    .clip(MaterialTheme.shapes.medium)
                    .background(MaterialTheme.colorScheme.primary),
                contentAlignment = Alignment.Center,
            ) {
                ArIconGlyph(ArIcon.Book, Modifier.size(26.dp), MaterialTheme.colorScheme.onPrimary)
            }
            Column(Modifier.weight(1f)) {
                Text("AgentReader", style = MaterialTheme.typography.titleLarge)
                Text(
                    "Kotlin Multiplatform · 书架与桌面版共用同一份文件",
                    style = MaterialTheme.typography.bodySmall,
                    color = LocalArColors.current.textMuted,
                )
            }
        }

        SettingsGroup("阅读") {
            ArSettingRow(
                icon = ArIcon.Type,
                title = "显示",
                subtitle = "${appearance.theme.label} · 字号 ${(appearance.fontScale * 100).toInt()}%",
                onClick = { onPageChange(SettingsPage.Appearance) },
            )
            SettingsRowDivider()
            ArSettingRow(
                icon = ArIcon.Headphones,
                title = "朗读",
                subtitle = "本机语音、Edge、OpenAI 接口与引擎策略",
                onClick = { onPageChange(SettingsPage.ReadAloud) },
            )
        }

        SettingsGroup("服务") {
            ArSettingRow(
                icon = ArIcon.Sparkle,
                title = "AI 对话",
                subtitle = ai?.let {
                    if (it.baseUrl.isBlank()) "尚未配置接口" else "${it.model} · ${if (it.api == "anthropic") "Anthropic" else "OpenAI 兼容"}"
                } ?: "这个宿主没有接入 AI 设置",
                iconTint = LocalArColors.current.ai,
                onClick = { onPageChange(SettingsPage.Ai) },
            )
            SettingsRowDivider()
            ArSettingRow(
                icon = ArIcon.Cloud,
                title = "云同步",
                subtitle = controller?.let {
                    val config = it.config()
                    if (config.endpoint.isBlank()) "尚未连接 WebDAV" else config.endpoint
                } ?: "这个宿主没有接入同步",
                onClick = { onPageChange(SettingsPage.Sync) },
                trailing = {
                    ArIconGlyph(ArIcon.ChevronRight, Modifier.size(16.dp), LocalArColors.current.textFaint)
                },
            )
        }

        SettingsGroup("资料库") {
            ArSettingRow(
                icon = ArIcon.Book,
                title = "本机书库",
                // The path is the answer to "where are my books?" — show it here, not one level down.
                subtitle = dataDirectory?.path ?: "标注、进度与对话都在书库里",
                onClick = { onPageChange(SettingsPage.Library) },
            )
            SettingsRowDivider()
            ArSettingRow(
                icon = ArIcon.Info,
                title = "关于 AgentReader",
                subtitle = "版本 $APP_VERSION",
                onClick = { onPageChange(SettingsPage.About) },
            )
        }

            Text(
                "设置写入 settings.json，按 key 合并；API Key 与密码存在系统钥匙串，不随同步上传。",
                modifier = Modifier.padding(vertical = 22.dp, horizontal = 2.dp),
                style = MaterialTheme.typography.bodySmall,
                color = LocalArColors.current.textMuted,
            )
        }
    }
}

private fun title(page: SettingsPage): String = when (page) {
    SettingsPage.Appearance -> "显示"
    SettingsPage.Ai -> "AI 对话"
    SettingsPage.Sync -> "云同步"
    SettingsPage.ReadAloud -> "朗读"
    SettingsPage.Library -> "本机书库"
    SettingsPage.About -> "关于"
    SettingsPage.Root -> "设置"
}

@Composable
private fun SettingsBackBar(title: String, onBack: () -> Unit) {
    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
        Row(
            Modifier
                .widthIn(max = 720.dp)
                .fillMaxWidth()
                .padding(start = 4.dp, end = 16.dp, top = 4.dp, bottom = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            ArIconButton(ArIcon.Back, "返回设置", onBack)
            Text(title, style = MaterialTheme.typography.titleLarge)
        }
        ArDivider(Modifier.widthIn(max = 720.dp))
    }
}

@Composable
private fun SettingsGroup(title: String, content: @Composable () -> Unit) {
    Column(Modifier.fillMaxWidth().padding(bottom = 18.dp)) {
        Text(
            title,
            modifier = Modifier.padding(start = 4.dp, bottom = 7.dp),
            style = MaterialTheme.typography.labelMedium,
            color = LocalArColors.current.textMuted,
        )
        ArCard(Modifier.fillMaxWidth()) {
            Column(Modifier.fillMaxWidth().padding(vertical = 2.dp)) { content() }
        }
    }
}

@Composable
private fun SettingsRowDivider() {
    ArDivider(Modifier.padding(start = 62.dp))
}

@Composable
private fun AppearanceSettings(
    appearance: ReaderAppearance,
    onChange: (ReaderAppearance) -> Unit,
) {
    DisplayContent(
        appearance = appearance,
        isReflowable = true,
        onChange = onChange,
        modifier = Modifier.fillMaxSize(),
    )
}

@Composable
private fun AiSettings(ai: AiSettingsController?) {
    if (ai == null) {
        ArEmptyState(
            icon = ArIcon.Sparkle,
            title = "没有 AI 设置",
            body = "这个宿主没有接入 settings.json。",
            modifier = Modifier.fillMaxSize(),
        )
        return
    }
    var saved by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    var probing by remember { mutableStateOf(false) }
    var probe by remember { mutableStateOf<com.agentreader.mobile.ai.AiProbeResult?>(null) }

    // Which chip is lit: the preset the address happens to match, else 自定义.
    var provider by remember {
        mutableStateOf(matchProviderPreset(ai.baseUrl)?.id ?: if (ai.baseUrl.isBlank()) "" else "custom")
    }
    val preset = AiProviderPresets.firstOrNull { it.id == provider }

    var revealKey by remember { mutableStateOf(false) }

    // The provider publishes its own model list; a hard-coded one is wrong within a release.
    var liveModels by remember { mutableStateOf<List<String>?>(null) }
    var modelsLoading by remember { mutableStateOf(false) }
    var modelsError by remember { mutableStateOf<String?>(null) }
    var modelsReload by remember { mutableStateOf(0) }
    var modelMenu by remember { mutableStateOf(false) }

    // Edits are persisted shortly after they happen: selecting a provider and pasting a key but
    // never pressing 保存 used to leave the reader insisting there is no AI configuration. Nothing
    // is written while the page sits untouched, so merely opening it does not stamp empty values.
    var openedWith by remember { mutableStateOf(ai.fingerprint()) }
    // Leaving the page kills the debounced effect below, so save on the way out too — otherwise
    // typing a key and immediately going back to the book loses it.
    DisposableEffect(Unit) {
        onDispose {
            if (ai.fingerprint() != openedWith) runCatching { ai.save() }
        }
    }
    LaunchedEffect(ai.fingerprint()) {
        kotlinx.coroutines.delay(600)
        if (ai.fingerprint() != openedWith) {
            ai.save()
            openedWith = ai.fingerprint()
            saved = true
        }
    }

    LaunchedEffect(ai.baseUrl, ai.api, modelsReload) {
        val base = ai.baseUrl.trim()
        liveModels = null
        modelsError = null
        if (base.isEmpty()) return@LaunchedEffect
        modelsLoading = true
        runCatching {
            com.agentreader.mobile.ai.fetchModelIds(
                com.agentreader.mobile.ai.AiConfig(base, effectiveKey(ai), ai.model.trim(), ai.api),
            )
        }
            .onSuccess {
                liveModels = it
                println("AR-MODELS: ${it.size} from $base")
            }
            .onFailure {
                modelsError = it.message ?: "读不到模型列表"
                println("AR-MODELS: failed for $base — ${it.message}")
            }
        modelsLoading = false
    }

    var backend by remember {
        mutableStateOf(matchSearchBackend(ai.webSearchBackend)?.id ?: if (ai.webSearchBackend.isBlank()) "duckduckgo" else "custom")
    }
    val backendPreset = matchSearchBackend(backend)

    val endpoint = aiChatEndpoint(ai.baseUrl, ai.api)

    SettingsForm {
        Text(
            "选一个提供商就行：地址、API 形态和常用模型都会填好，Key 填一次存在系统钥匙串。",
            style = MaterialTheme.typography.bodySmall,
            color = LocalArColors.current.textMuted,
        )

        SectionLabel("提供商")
        Row(
            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            for (option in AiProviderPresets) {
                ArChip(
                    option.name,
                    provider == option.id,
                    onClick = {
                        provider = option.id
                        ai.baseUrl = option.baseUrl
                        ai.api = option.api
                        // A model from another provider would 404 here; only fill when blank or foreign.
                        val foreign = ai.model.isBlank() || AiProviderPresets
                            .filter { it.id != option.id }
                            .any { ai.model in it.models }
                        if (foreign) ai.model = option.models.first()
                        saved = false
                        probe = null
                    },
                )
            }
            ArChip("自定义", provider == "custom", onClick = { provider = "custom"; saved = false; probe = null })
        }
        if (preset != null) {
            Text(
                "Key 可以只放在环境变量 ${preset.keyEnv}（桌面版会读），也可以填在下面——填了会存进系统钥匙串，不进 settings.json。",
                style = MaterialTheme.typography.bodySmall,
                color = LocalArColors.current.textMuted,
            )
        }

        SettingsField(
            value = ai.baseUrl,
            onValueChange = {
                ai.baseUrl = it
                provider = matchProviderPreset(it)?.id ?: "custom"
                saved = false
                probe = null
            },
            label = "接口地址",
            placeholder = "选上面的提供商，或填 https://…/v1",
        )
        if (endpoint.isNotEmpty()) {
            Text(
                "实际请求：$endpoint",
                style = MaterialTheme.typography.labelSmall.copy(fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace),
                color = LocalArColors.current.textFaint,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }

        SectionLabel("模型")
        val models = liveModels ?: preset?.models.orEmpty()
        if (models.isNotEmpty()) {
            Row(
                Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                for (model in models.take(12)) {
                    ArChip(
                        model,
                        ai.model == model,
                        onClick = { ai.model = model; saved = false; probe = null },
                    )
                }
            }
        }
        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Box {
                ArInlineAction(
                    when {
                        modelsLoading -> "正在读取模型列表…"
                        liveModels != null -> "全部 ${liveModels!!.size} 个模型"
                        else -> "查看全部模型"
                    },
                    onClick = { modelMenu = true },
                    color = LocalArColors.current.textMuted,
                )
                DropdownMenu(
                    expanded = modelMenu,
                    onDismissRequest = { modelMenu = false },
                    modifier = Modifier.heightIn(max = 340.dp),
                ) {
                    val all = liveModels ?: preset?.models.orEmpty()
                    if (all.isEmpty()) {
                        DropdownMenuItem(
                            text = { Text("先选提供商，或填好接口地址") },
                            onClick = { modelMenu = false },
                        )
                    }
                    for (id in all) {
                        DropdownMenuItem(
                            text = { Text(if (id == ai.model) "✓ $id" else id) },
                            onClick = {
                                ai.model = id
                                modelMenu = false
                                saved = false
                                probe = null
                            },
                        )
                    }
                }
            }
            ArInlineAction(
                "刷新",
                onClick = {
                    modelMenu = false
                    modelsReload++
                },
                color = LocalArColors.current.textMuted,
            )
            if (liveModels != null) {
                Text(
                    "来自 ${ai.baseUrl.trimEnd('/')}/models",
                    style = MaterialTheme.typography.labelSmall,
                    color = LocalArColors.current.textFaint,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        modelsError?.let { message ->
            Text(
                "读不到模型列表：$message（下面是内置的常用模型，也可以直接手填模型名）",
                style = MaterialTheme.typography.bodySmall,
                color = LocalArColors.current.textMuted,
            )
        }
        SettingsField(
            value = ai.model,
            onValueChange = { ai.model = it; saved = false; probe = null },
            label = "模型",
            placeholder = preset?.models?.firstOrNull() ?: "gpt-4o-mini",
        )
        Text(
            "模型名可以直接手填；「全部模型」来自提供商自己的 /models 接口。",
            style = MaterialTheme.typography.bodySmall,
            color = LocalArColors.current.textMuted,
        )

        SettingsField(
            value = ai.apiKey,
            onValueChange = { ai.apiKey = it; saved = false; probe = null },
            label = if (ai.environmentKey.isNotBlank()) "API Key（已从环境变量读到，可留空）" else "API Key",
            // Revealable on purpose: a password field hides a wrong paste until something explodes.
            password = !revealKey,
        )
        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            ArInlineAction(if (revealKey) "隐藏" else "显示", { revealKey = !revealKey }, color = LocalArColors.current.textMuted)
            if (ai.apiKey.isNotBlank()) {
                ArInlineAction("清空", {
                    ai.apiKey = ""
                    saved = false
                    probe = null
                }, color = LocalArColors.current.textMuted)
                Text(
                    "${com.agentreader.mobile.ai.sanitizeApiKey(ai.apiKey).length} 个字符",
                    style = MaterialTheme.typography.labelSmall,
                    color = LocalArColors.current.textFaint,
                )
            }
        }
        com.agentreader.mobile.ai.apiKeyProblem(ai.apiKey)?.let { problem ->
            Text(
                problem,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error,
            )
        }
        if (ai.environmentKey.isNotBlank() && ai.apiKey.isBlank()) {
            Text(
                "正在使用环境变量里的 Key；填在下面会覆盖它。",
                style = MaterialTheme.typography.bodySmall,
                color = LocalArColors.current.success,
            )
        }
        if (preset == null) {
            // Only a hand-typed endpoint needs the API flavour spelled out.
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                for (api in listOf("openai", "anthropic")) {
                    ArChip(api, ai.api == api, { ai.api = api; saved = false; probe = null })
                }
            }
        }

        SectionLabel("联网搜索")
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            ArChip(
                if (ai.webSearchEnabled) "已开启" else "已关闭",
                ai.webSearchEnabled,
                { ai.webSearchEnabled = !ai.webSearchEnabled; saved = false },
                icon = ArIcon.Search,
            )
            Text(
                "允许模型调用 web_search",
                style = MaterialTheme.typography.bodySmall,
                color = LocalArColors.current.textMuted,
            )
        }
        Row(
            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            for (option in SearchBackendPresets) {
                ArChip(
                    if (option.needsKey) option.name else "${option.name} · 免 Key",
                    backend == option.id,
                    onClick = {
                        backend = option.id
                        ai.webSearchBackend = option.id
                        saved = false
                    },
                )
            }
            ArChip("自定义", backend == "custom", onClick = { backend = "custom"; saved = false })
        }
        backendPreset?.hint?.let { hint ->
            Text(
                hint,
                style = MaterialTheme.typography.bodySmall,
                color = LocalArColors.current.textMuted,
            )
        }
        if (backend == "custom") {
            SettingsField(
                value = ai.webSearchBackend,
                onValueChange = { ai.webSearchBackend = it; saved = false },
                label = "搜索后端",
                placeholder = "duckduckgo / tavily / brave / exa",
            )
        }
        if (backendPreset?.needsKey == true) {
            SettingsField(
                value = ai.webSearchApiKey,
                onValueChange = { ai.webSearchApiKey = it; saved = false },
                label = "${backendPreset.name} API Key",
                password = true,
            )
        }

        ArButton(
            if (saved) "已保存" else "保存 AI 设置",
            {
                ai.save()
                saved = true
            },
            modifier = Modifier.fillMaxWidth(),
            tone = ArButtonTone.Primary,
        )
        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            ArButton(
                if (probing) "正在连接…" else "测试连接",
                {
                    // Save first: the probe must use what is on screen, not what was last saved.
                    ai.save()
                    saved = true
                    probing = true
                    probe = null
                    scope.launch {
                        probe = com.agentreader.mobile.ai.probeAiConnection(
                            com.agentreader.mobile.ai.AiConfig(
                                baseUrl = ai.baseUrl.trim(),
                                apiKey = ai.effectiveApiKey(),
                                model = ai.model.trim(),
                                api = ai.api,
                            ),
                        )
                        probing = false
                    }
                },
                modifier = Modifier.weight(1f),
                tone = ArButtonTone.Outline,
                icon = ArIcon.Sparkle,
                enabled = !probing,
            )
        }
        probe?.let { result ->
            Text(
                result.message,
                style = MaterialTheme.typography.bodySmall,
                color = if (result.ok) LocalArColors.current.success else MaterialTheme.colorScheme.error,
            )
        }
        Text(
            "测试连接会真的发一条只含 1 个 token 的消息：地址、Key、模型名任一不对都会在这里说明。",
            style = MaterialTheme.typography.bodySmall,
            color = LocalArColors.current.textMuted,
        )
        Text(
            "Key 与密码写在本机钥匙串里；settings.json 只保存地址、模型和非敏感选项。地址与模型会随同步带走，Key 不会。",
            style = MaterialTheme.typography.bodySmall,
            color = LocalArColors.current.textMuted,
        )
    }
}

@Composable
private fun SyncSettings(controller: SyncController?) {
    if (controller == null) {
        ArEmptyState(
            icon = ArIcon.Cloud,
            title = "没有云同步",
            body = "这个宿主没有接入 WebDAV 同步。",
            modifier = Modifier.fillMaxSize(),
        )
        return
    }
    val scope = rememberCoroutineScope()
    val config = remember { controller.config() }
    var endpoint by remember { mutableStateOf(config.endpoint) }
    var user by remember { mutableStateOf(config.user) }
    var password by remember { mutableStateOf(config.password) }
    var root by remember { mutableStateOf(config.root) }
    var books by remember { mutableStateOf(config.books) }

    SettingsForm {
        Text(
            "任何支持 WebDAV 的网盘都行（坚果云、Nextcloud、群晖…）。填应用密码，不要用登录密码。",
            style = MaterialTheme.typography.bodySmall,
            color = LocalArColors.current.textMuted,
        )
        SettingsField(endpoint, { endpoint = it }, "服务器地址", placeholder = "https://dav.example.com/remote.php/dav/files/me")
        SettingsField(user, { user = it }, "账号")
        SettingsField(password, { password = it }, "应用密码", password = true)
        SettingsField(root, { root = it }, "同步目录", placeholder = "AgentReader")
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            ArChip(
                if (books) "同时同步原书" else "只同步设置与标注",
                books,
                { books = !books },
                icon = ArIcon.Book,
            )
            Text(
                "原书会占用云盘空间",
                style = MaterialTheme.typography.bodySmall,
                color = LocalArColors.current.textMuted,
            )
        }
        ArButton(
            "开始同步",
            {
                scope.launch { controller.sync(endpoint, user, password, root, books) }
            },
            modifier = Modifier.fillMaxWidth(),
            enabled = controller.state !is SyncUiState.Running && endpoint.isNotBlank(),
        )

        when (val state = controller.state) {
            SyncUiState.Idle -> Text(
                "同步会合并设置、标注、阅读进度与会话；原书可选。",
                style = MaterialTheme.typography.bodySmall,
                color = LocalArColors.current.textMuted,
            )

            SyncUiState.Running -> Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                Text("同步中…")
            }

            is SyncUiState.Done -> {
                Box(
                    Modifier
                        .fillMaxWidth()
                        .clip(MaterialTheme.shapes.medium)
                        .background(LocalArColors.current.successContainer)
                        .padding(12.dp),
                ) {
                    Text(
                        "推送 ${state.pushed} 本 · 拉取 ${state.pulled} 本 · 删除 ${state.deleted} 本",
                        style = MaterialTheme.typography.bodyMedium,
                        color = LocalArColors.current.success,
                    )
                }
                for (conflict in state.settingsConflicts.take(10)) {
                    Text(
                        "设置 ${conflict.key}：本机 ${conflict.local ?: "（无）"} / 远端 ${conflict.remote ?: "（无）"}",
                        style = MaterialTheme.typography.bodySmall,
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        ArButton(
                            "保留本机",
                            {
                                controller.resolveSetting(conflict, keepLocal = true)
                                scope.launch { controller.sync(endpoint, user, password, root, books) }
                            },
                            tone = ArButtonTone.Outline,
                            size = ArButtonSize.Small,
                        )
                        ArButton(
                            "保留远端",
                            {
                                controller.resolveSetting(conflict, keepLocal = false)
                                scope.launch { controller.sync(endpoint, user, password, root, books) }
                            },
                            tone = ArButtonTone.Outline,
                            size = ArButtonSize.Small,
                        )
                    }
                }
                for (conflict in state.docConflicts.take(20)) {
                    Text("· $conflict", style = MaterialTheme.typography.bodySmall)
                }
                if (state.bookProblems.isNotEmpty()) {
                    HorizontalDivider(Modifier.padding(vertical = 4.dp))
                    Text("原书未同步", style = MaterialTheme.typography.titleSmall)
                    for (problem in state.bookProblems.take(10)) {
                        Text("· $problem", style = MaterialTheme.typography.bodySmall)
                    }
                }
            }

            is SyncUiState.Failed -> Text(state.message, color = MaterialTheme.colorScheme.error)
        }
    }
}

@Composable
private fun ReadAloudSettings(
    settings: SettingsFile?,
    onlineTtsKeyProvider: (() -> String)?,
    onOnlineTtsKeyChange: ((String) -> Unit)?,
    systemVoice: com.agentreader.mobile.tts.SystemVoiceEngine?,
) {
    if (settings == null) {
        ArEmptyState(
            icon = ArIcon.Headphones,
            title = "没有朗读设置",
            body = "这个宿主没有接入 settings.json。",
            modifier = Modifier.fillMaxSize(),
        )
        return
    }
    var rate by remember { mutableStateOf(ReadAloudPreference.rate(settings)) }
    var mode by remember { mutableStateOf(ReadAloudPreference.mode(settings)) }
    var baseUrl by remember { mutableStateOf(ReadAloudPreference.baseUrl(settings)) }
    var model by remember { mutableStateOf(ReadAloudPreference.model(settings)) }
    var voice by remember { mutableStateOf(ReadAloudPreference.voice(settings)) }
    var apiKey by remember { mutableStateOf(onlineTtsKeyProvider?.invoke().orEmpty()) }
    var edgeEnabled by remember { mutableStateOf(ReadAloudPreference.edgeEnabled(settings)) }
    var edgeVoice by remember { mutableStateOf(ReadAloudPreference.edgeVoice(settings)) }

    SettingsForm {
        Text(
            "朗读按句推进：每句单独合成，后两句会提前合成好，句与句之间几乎不用等。" +
                "下面三个引擎各自独立，按「引擎策略」里的顺序挑一个来念。",
            style = MaterialTheme.typography.bodySmall,
            color = LocalArColors.current.textMuted,
        )

        SectionLabel("语速")
        Row(
            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            for (value in listOf(0.7f, 0.85f, 1.0f, 1.15f, 1.3f, 1.6f, 2.0f)) {
                ArChip(
                    "${value}×",
                    kotlin.math.abs(rate - value) < 0.01f,
                    {
                        rate = value
                        ReadAloudPreference.writeRate(settings, value)
                    },
                )
            }
        }

        SystemVoiceCard(settings, systemVoice, rate)

        EdgeCard(settings, edgeEnabled, edgeVoice) { enabled, picked ->
            edgeEnabled = enabled
            edgeVoice = picked
        }

        OpenAiCard(
            baseUrl = baseUrl,
            model = model,
            voice = voice,
            apiKey = apiKey,
            onBaseUrl = { baseUrl = it },
            onModel = { model = it },
            onVoice = { voice = it },
            onApiKey = { apiKey = it },
            onSave = {
                ReadAloudPreference.writeOnline(settings, baseUrl, model, voice)
                onOnlineTtsKeyChange?.invoke(apiKey)
            },
        )

        SectionLabel("引擎策略")
        Text(
            "决定一句话该由谁念。自动模式下顺序是：上次成功的引擎 → Edge → OpenAI 兼容接口 → 本机语音。" +
                "「仅在线」在没有在线引擎时会直接报错，这是预期行为。",
            style = MaterialTheme.typography.bodySmall,
            color = LocalArColors.current.textMuted,
        )
        for (option in com.agentreader.mobile.tts.TtsEngineMode.entries) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .clip(MaterialTheme.shapes.small)
                    .clickable {
                        mode = option
                        ReadAloudPreference.writeMode(settings, option)
                    }
                    .padding(horizontal = 10.dp, vertical = 9.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Box(
                    Modifier
                        .size(18.dp)
                        .clip(CircleShape)
                        .background(
                            if (mode == option) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant,
                        ),
                    contentAlignment = Alignment.Center,
                ) {
                    if (mode == option) {
                        ArIconGlyph(ArIcon.Check, Modifier.size(11.dp), MaterialTheme.colorScheme.onPrimary, 2.6f)
                    }
                }
                Column(Modifier.weight(1f)) {
                    Text(option.label, style = MaterialTheme.typography.bodyMedium)
                    Text(
                        option.desc,
                        style = MaterialTheme.typography.bodySmall,
                        color = LocalArColors.current.textMuted,
                    )
                }
            }
        }
    }
}

/**
 * 本机语音：the platform's own engine. It is the only card that can report whether it actually
 * works on this device (voice data is a separate download on Android), so it carries the status
 * line, the installed voices, a 试听 button and the way into the system's TTS settings.
 */
@Composable
private fun SystemVoiceCard(
    settings: SettingsFile,
    engine: com.agentreader.mobile.tts.SystemVoiceEngine?,
    rate: Float,
) {
    val scope = rememberCoroutineScope()
    var status by remember(engine) { mutableStateOf<com.agentreader.mobile.tts.SystemVoiceStatus?>(null) }
    var voices by remember(engine) { mutableStateOf(emptyList<com.agentreader.mobile.tts.SystemVoice>()) }
    var picked by remember(engine) { mutableStateOf(ReadAloudPreference.systemVoice(settings)) }
    var auditioning by remember(engine) { mutableStateOf(false) }
    var error by remember(engine) { mutableStateOf<String?>(null) }

    LaunchedEffect(engine) {
        if (engine == null) return@LaunchedEffect
        status = runCatching { engine.status() }.getOrNull()
        voices = runCatching { engine.voices() }.getOrDefault(emptyList())
    }

    EngineCard(
        icon = ArIcon.Headphones,
        title = "本机语音",
        badge = "离线 · 免 Key",
        subtitle = "系统自带，不联网；断网也能读",
    ) {
        val current = status
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Box(
                Modifier
                    .size(8.dp)
                    .clip(CircleShape)
                    .background(
                        when {
                            current == null -> LocalArColors.current.textFaint
                            current.available -> LocalArColors.current.success
                            else -> LocalArColors.current.danger
                        },
                    ),
            )
            Text(
                current?.detail ?: if (engine == null) "这个宿主没有接入系统语音" else "正在检查系统语音…",
                style = MaterialTheme.typography.bodySmall,
                color = if (current?.available == false) LocalArColors.current.danger else LocalArColors.current.textMuted,
            )
        }

        if (voices.isNotEmpty()) {
            Row(
                Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                ArChip("默认音色", picked == null, {
                    picked = null
                    ReadAloudPreference.writeSystemVoice(settings, null)
                    scope.launch { runCatching { engine?.selectVoice(null) } }
                })
                for (option in voices) {
                    ArChip(option.label, picked == option.id, {
                        picked = option.id
                        ReadAloudPreference.writeSystemVoice(settings, option.id)
                        scope.launch { runCatching { engine?.selectVoice(option.id) } }
                    })
                }
            }
        }

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            ArButton(
                if (auditioning) "停止" else "试听",
                tone = ArButtonTone.Outline,
                size = ArButtonSize.Small,
                icon = if (auditioning) ArIcon.Stop else ArIcon.Play,
                enabled = engine != null && (status?.available != false),
                onClick = {
                    val voice = engine
                    when {
                        voice == null -> Unit
                        auditioning -> {
                            voice.stop()
                            auditioning = false
                        }
                        else -> {
                            auditioning = true
                            error = null
                            scope.launch {
                                val outcome = runCatching {
                                    voice.audition("这是本机语音的试听，语速和朗读正文时一样。", rate)
                                }.getOrNull()
                                auditioning = false
                                if (outcome is com.agentreader.mobile.tts.SpeakOutcome.Failed) {
                                    error = outcome.error.message
                                }
                            }
                        }
                    }
                },
            )
            if (engine != null && engine.canOpenSystemSettings()) {
                ArButton(
                    "系统语音设置",
                    tone = ArButtonTone.Ghost,
                    size = ArButtonSize.Small,
                    onClick = { engine.openSystemSettings() },
                )
            }
        }
        error?.let {
            Text(it, style = MaterialTheme.typography.bodySmall, color = LocalArColors.current.danger)
        }
    }
}

/** Edge 朗读: free, online, no key — a switch and the Mandarin voices. */
@Composable
private fun EdgeCard(
    settings: SettingsFile,
    enabled: Boolean,
    voice: String,
    onChange: (Boolean, String) -> Unit,
) {
    EngineCard(
        icon = ArIcon.Cloud,
        title = "Edge 朗读",
        badge = "免费在线 · 免 Key",
        subtitle = "微软的免费端点，中文接近真人；正文会发到微软服务器",
    ) {
        Row(
            Modifier
                .fillMaxWidth()
                .clip(MaterialTheme.shapes.small)
                .clickable { onChange(!enabled, voice) }
                .padding(horizontal = 2.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Box(
                Modifier
                    .size(18.dp)
                    .clip(CircleShape)
                    .background(
                        if (enabled) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant,
                    ),
                contentAlignment = Alignment.Center,
            ) {
                if (enabled) {
                    ArIconGlyph(ArIcon.Check, Modifier.size(11.dp), MaterialTheme.colorScheme.onPrimary, 2.6f)
                }
            }
            Text(if (enabled) "已启用" else "已关闭", style = MaterialTheme.typography.bodyMedium)
        }
        Text(
            "网络不好时自动退回下一个引擎；关掉它就完全不联网。",
            style = MaterialTheme.typography.bodySmall,
            color = LocalArColors.current.textMuted,
        )
        Row(
            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            for (option in com.agentreader.mobile.tts.EdgeVoices.mandarin) {
                ArChip(
                    option.label,
                    voice == option.id,
                    {
                        ReadAloudPreference.writeEdge(settings, enabled, option.id)
                        onChange(enabled, option.id)
                    },
                    icon = if (voice == option.id) ArIcon.Headphones else null,
                )
            }
        }
    }
}

/** The OpenAI-compatible endpoint: the only engine the user has to configure by hand. */
@Composable
private fun OpenAiCard(
    baseUrl: String,
    model: String,
    voice: String,
    apiKey: String,
    onBaseUrl: (String) -> Unit,
    onModel: (String) -> Unit,
    onVoice: (String) -> Unit,
    onApiKey: (String) -> Unit,
    onSave: () -> Unit,
) {
    var saved by remember { mutableStateOf(false) }
    EngineCard(
        icon = ArIcon.Sparkle,
        title = "OpenAI 兼容接口",
        badge = "需要地址与 Key",
        subtitle = "你自己的 /audio/speech 服务；不填就不参与朗读",
    ) {
        SettingsField(baseUrl, { onBaseUrl(it); saved = false }, "接口地址（含 /v1）", placeholder = "https://api.openai.com/v1")
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Box(Modifier.weight(1f)) {
                SettingsField(model, { onModel(it); saved = false }, "模型", placeholder = "tts-1")
            }
            Box(Modifier.weight(1f)) {
                SettingsField(voice, { onVoice(it); saved = false }, "音色", placeholder = "alloy")
            }
        }
        Text(
            "常用音色：" + ReadAloudPreference.VOICES.joinToString(" / "),
            style = MaterialTheme.typography.bodySmall,
            color = LocalArColors.current.textMuted,
        )
        SettingsField(apiKey, { onApiKey(it); saved = false }, "API Key（存系统钥匙串）", password = true)
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            ArButton("保存", size = ArButtonSize.Small, onClick = { onSave(); saved = true })
            if (saved) {
                Text("已保存", style = MaterialTheme.typography.bodySmall, color = LocalArColors.current.success)
            }
        }
    }
}

/** The header + body shape the three engine cards share, so they cannot drift apart. */
@Composable
private fun EngineCard(
    icon: ArIcon,
    title: String,
    badge: String,
    subtitle: String,
    content: @Composable androidx.compose.foundation.layout.ColumnScope.() -> Unit,
) {
    ArCard(Modifier.fillMaxWidth()) {
        Column(
            Modifier.fillMaxWidth().padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.Top,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Box(
                    Modifier
                        .size(34.dp)
                        .clip(MaterialTheme.shapes.small)
                        .background(MaterialTheme.colorScheme.surfaceVariant),
                    contentAlignment = Alignment.Center,
                ) {
                    ArIconGlyph(icon, Modifier.size(18.dp), MaterialTheme.colorScheme.onSurfaceVariant)
                }
                // The badge sits under the title rather than beside it: on a phone the card is only
                // ~180dp wide, and a pill in the same row squeezed the title to one character a line.
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(title, style = MaterialTheme.typography.titleSmall)
                    Text(
                        subtitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = LocalArColors.current.textMuted,
                    )
                    Text(
                        badge,
                        style = MaterialTheme.typography.labelSmall,
                        color = LocalArColors.current.textMuted,
                    )
                }
            }
            content()
        }
    }
}

@Composable
private fun LibrarySettings(
    controller: SyncController?,
    onLibraryChanged: () -> Unit,
    dataDirectory: DataDirectoryInfo?,
    onChangeDataDirectory: (() -> Unit)?,
    onResetDataDirectory: (() -> Unit)?,
    onRevealDataDirectory: (() -> Unit)?,
) {
    SettingsForm {
        Text("本机书库", style = MaterialTheme.typography.titleMedium)
        Text(
            "书架、标注、进度、对话和原书都保存在同一个 library 目录里，桌面版读的也是它。",
            style = MaterialTheme.typography.bodySmall,
            color = LocalArColors.current.textMuted,
        )
        if (dataDirectory != null) {
            SectionLabel("数据目录")
            DataDirectoryCard(
                info = dataDirectory,
                onChange = onChangeDataDirectory,
                onReset = onResetDataDirectory,
                onReveal = onRevealDataDirectory,
            )
        }
        Row(
            Modifier
                .fillMaxWidth()
                .clip(MaterialTheme.shapes.medium)
                .background(MaterialTheme.colorScheme.surfaceVariant)
                .padding(14.dp),
            horizontalArrangement = Arrangement.spacedBy(20.dp),
        ) {
            ArLabelValue("同步", if (controller == null) "未接入" else "已接入")
            ArLabelValue("存储", "library/")
        }
        ArButton(
            "刷新书架",
            onLibraryChanged,
            modifier = Modifier.fillMaxWidth(),
            tone = ArButtonTone.Outline,
            icon = ArIcon.Restart,
        )
        Text(
            "删除一本书会连同它的标注、进度和对话一起移除；云端副本在下次同步时处理。",
            style = MaterialTheme.typography.bodySmall,
            color = LocalArColors.current.textMuted,
        )
    }
}

/**
 * 设置 → 本机书库 → 数据目录.
 *
 * The path is shown verbatim (and selectable) instead of being described, because the whole point is
 * that the user can find their books in Finder and paste the path into a backup script. Switching
 * writes the host's own choice file next to the app — never into the library it is pointing at, or a
 * broken directory could not be escaped.
 */
@Composable
private fun DataDirectoryCard(
    info: DataDirectoryInfo,
    onChange: (() -> Unit)?,
    onReset: (() -> Unit)?,
    onReveal: (() -> Unit)?,
) {
    val ar = LocalArColors.current
    val errorColor = MaterialTheme.colorScheme.error
    Column(
        Modifier
            .fillMaxWidth()
            .clip(MaterialTheme.shapes.medium)
            .background(MaterialTheme.colorScheme.surfaceVariant)
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(9.dp),
    ) {
        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(9.dp),
        ) {
            ArIconGlyph(ArIcon.Folder, Modifier.size(18.dp), ar.textMuted)
            Box(Modifier.weight(1f)) {
                SelectionContainer {
                    Text(
                        info.path,
                        style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                        maxLines = 4,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            DirectoryPill(if (info.writable) "可写" else "只读", ok = info.writable)
            Text(info.source, style = MaterialTheme.typography.labelSmall, color = ar.textMuted)
        }
        info.note?.let { note ->
            Text(
                note,
                style = MaterialTheme.typography.bodySmall,
                color = if (info.writable) ar.textMuted else errorColor,
            )
        }
        if (changeable(info, onChange)) {
            ArButton(
                "更改位置…",
                onChange ?: {},
                modifier = Modifier.fillMaxWidth(),
                tone = ArButtonTone.Outline,
                icon = ArIcon.Folder,
                enabled = info.changeable,
            )
        }
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (info.customised && info.changeable) {
                onReset?.let { ArInlineAction("恢复默认", it, color = ar.textMuted) }
            }
            onReveal?.let { ArInlineAction("在文件夹中显示", it, color = ar.textMuted) }
        }
        Text(
            if (info.changeable) {
                "切换目录后以新目录为书库，重启应用生效；新目录只在第一次使用时接管，不会删掉旧书库。"
            } else {
                "这个目录由启动环境固定，界面里改不了。"
            },
            style = MaterialTheme.typography.labelSmall,
            color = ar.textFaint,
        )
    }
}

private fun changeable(info: DataDirectoryInfo, onChange: (() -> Unit)?): Boolean =
    onChange != null && info.changeable

@Composable
private fun DirectoryPill(text: String, ok: Boolean) {
    val color = if (ok) LocalArColors.current.success else MaterialTheme.colorScheme.error
    Text(
        text,
        style = MaterialTheme.typography.labelSmall,
        color = color,
        modifier = Modifier
            .clip(MaterialTheme.shapes.extraSmall)
            .background(color.copy(alpha = 0.14f))
            .padding(horizontal = 7.dp, vertical = 2.dp),
    )
}

@Composable
private fun AboutSettings() {
    SettingsForm {
        Row(
            Modifier.fillMaxWidth().padding(bottom = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Box(
                Modifier
                    .size(64.dp)
                    .clip(MaterialTheme.shapes.large)
                    .background(MaterialTheme.colorScheme.primary),
                contentAlignment = Alignment.Center,
            ) {
                ArIconGlyph(ArIcon.Book, Modifier.size(32.dp), MaterialTheme.colorScheme.onPrimary)
            }
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text("AgentReader", style = MaterialTheme.typography.headlineSmall)
                Text(
                    "版本 $APP_VERSION",
                    style = MaterialTheme.typography.labelMedium,
                    color = LocalArColors.current.textMuted,
                )
            }
        }
        Text(
            "一个安静的 PDF / EPUB 阅读器：把书读完，顺手记下想法，需要时还能问一问。",
            style = MaterialTheme.typography.bodyMedium,
        )

        SettingsGroup("能做什么") {
            AboutFeature(
                ArIcon.Book,
                "书架与阅读",
                "导入 PDF 和 EPUB，单页、双页、连续滚动随时切换；字号、字体、白纸 / 护眼 / 夜间三种底色，调一次就记住。",
            )
            SettingsRowDivider()
            AboutFeature(
                ArIcon.Notes,
                "标注",
                "选中一段文字或框出一块，做上自己的记号；翻到哪一页都能看到标过的地方。",
            )
            SettingsRowDivider()
            AboutFeature(
                ArIcon.Search,
                "搜索",
                "在整本书里找词句，点结果直接跳到那一段。",
            )
            SettingsRowDivider()
            AboutFeature(
                ArIcon.Headphones,
                "朗读",
                "让它读给你听，通勤、做家务时接着读；没网也能用，网络顺畅时声音更自然。",
            )
            SettingsRowDivider()
            AboutFeature(
                ArIcon.Sparkle,
                "边读边问",
                "对着一句话、一段话发问，回答会引用书里的原文和你自己的标注。",
            )
            SettingsRowDivider()
            AboutFeature(
                ArIcon.Cloud,
                "多设备同步",
                "手机、平板、电脑共用一套书架，读到哪里、标了什么都会对上。",
            )
        }

        HorizontalDivider(Modifier.padding(vertical = 4.dp))
        Text(
            "为读下去而做，不为收藏。",
            style = MaterialTheme.typography.bodySmall,
            color = LocalArColors.current.textMuted,
        )
    }
}

/** One line on the 关于 page: what it does, in plain words, one icon per feature. */
@Composable
private fun AboutFeature(icon: ArIcon, title: String, body: String) {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.Top,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Box(
            Modifier
                .size(26.dp)
                .clip(MaterialTheme.shapes.small)
                .background(MaterialTheme.colorScheme.surfaceVariant),
            contentAlignment = Alignment.Center,
        ) {
            ArIconGlyph(icon, Modifier.size(15.dp), LocalArColors.current.textMuted, 2.1f)
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(title, style = MaterialTheme.typography.bodyMedium)
            Text(
                body,
                style = MaterialTheme.typography.bodySmall,
                color = LocalArColors.current.textMuted,
            )
        }
    }
}

@Composable
private fun SettingsForm(content: @Composable () -> Unit) {
    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(11.dp),
    ) {
        content()
        Box(Modifier.padding(bottom = 28.dp))
    }
}

@Composable
private fun SectionLabel(text: String) {
    Text(
        text,
        modifier = Modifier.padding(top = 6.dp),
        style = MaterialTheme.typography.titleSmall,
    )
}

@Composable
private fun SettingsField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    placeholder: String = "",
    password: Boolean = false,
) {
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        label = { Text(label) },
        placeholder = if (placeholder.isBlank()) null else {
            { Text(placeholder, maxLines = 1, overflow = TextOverflow.Ellipsis) }
        },
        singleLine = true,
        visualTransformation = if (password) PasswordVisualTransformation() else androidx.compose.ui.text.input.VisualTransformation.None,
        keyboardOptions = KeyboardOptions(keyboardType = if (password) KeyboardType.Password else KeyboardType.Text),
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.small,
    )
}

/** The key a background call should use: the field, else the environment. */
private fun effectiveKey(ai: AiSettingsController): String = ai.effectiveApiKey()
