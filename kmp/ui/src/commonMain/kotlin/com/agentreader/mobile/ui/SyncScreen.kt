package com.agentreader.mobile.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.material3.Checkbox
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch

/**
 * Settings: two tabs so neither list runs off the screen. The AI tab edits `settings.json`,
 * the sync tab edits the WebDAV block and runs the sync.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SyncScreen(
    controller: SyncController,
    ai: AiSettingsController,
    readAloudSettings: com.agentreader.mobile.sync.SettingsFile?,
    onBack: () -> Unit,
    /** Shown for the online voice; null when the host has no secret store wired. */
    onlineTtsKeyProvider: (() -> String)? = null,
    onOnlineTtsKeyChange: ((String) -> Unit)? = null,
) {
    var tab by remember { mutableStateOf(0) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("设置") },
                navigationIcon = { TextButton(onClick = onBack) { Text("返回") } },
            )
        },
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            TabRow(selectedTabIndex = tab) {
                Tab(
                    selected = tab == 0,
                    onClick = { tab = 0 },
                    text = { Text("AI 对话") },
                )
                Tab(
                    selected = tab == 1,
                    onClick = { tab = 1 },
                    text = { Text("云同步") },
                )
                Tab(
                    selected = tab == 2,
                    onClick = { tab = 2 },
                    text = { Text("朗读") },
                )
            }
            when (tab) {
                0 -> AiSettingsTab(ai)
                2 -> ReadAloudSettingsTab(readAloudSettings, onlineTtsKeyProvider, onOnlineTtsKeyChange)
                else -> SyncTab(controller)
            }
        }
    }
}

@Composable
private fun AiSettingsTab(ai: AiSettingsController) {
    var saved by remember { mutableStateOf<String?>(null) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(
            "接口地址填到 /v1 为止，例如 https://api.openai.com/v1 或 Anthropic 的 https://api.anthropic.com。",
            style = MaterialTheme.typography.bodySmall,
        )
        OutlinedTextField(
            value = ai.baseUrl,
            onValueChange = { ai.baseUrl = it; saved = null },
            label = { Text("接口地址（OpenAI 兼容 / Anthropic）") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        OutlinedTextField(
            value = ai.model,
            onValueChange = { ai.model = it; saved = null },
            label = { Text("模型") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        OutlinedTextField(
            value = ai.apiKey,
            onValueChange = { ai.apiKey = it; saved = null },
            label = { Text("API Key") },
            singleLine = true,
            visualTransformation = PasswordVisualTransformation(),
            modifier = Modifier.fillMaxWidth(),
        )
        OutlinedTextField(
            value = ai.api,
            onValueChange = { ai.api = it; saved = null },
            label = { Text("协议（openai / anthropic）") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )

        HorizontalDivider(Modifier.padding(vertical = 4.dp))
        Text("联网搜索", style = MaterialTheme.typography.titleSmall)
        Row(verticalAlignment = Alignment.CenterVertically) {
            Checkbox(
                checked = ai.webSearchEnabled,
                onCheckedChange = { ai.webSearchEnabled = it; saved = null },
            )
            Text("允许模型调用 web_search")
        }
        OutlinedTextField(
            value = ai.webSearchBackend,
            onValueChange = { ai.webSearchBackend = it; saved = null },
            label = { Text("搜索后端（duckduckgo / tavily / brave / exa）") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        OutlinedTextField(
            value = ai.webSearchApiKey,
            onValueChange = { ai.webSearchApiKey = it; saved = null },
            label = { Text("搜索 API Key（DuckDuckGo 不需要）") },
            singleLine = true,
            visualTransformation = PasswordVisualTransformation(),
            modifier = Modifier.fillMaxWidth(),
        )

        Button(
            onClick = { ai.save(); saved = "已保存" },
            modifier = Modifier.fillMaxWidth(),
        ) { Text("保存 AI 设置") }
        saved?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
        Text(
            "Key 与密码写在本机 settings.json 里，和桌面版同一个文件；同步时按 key 合并。",
            style = MaterialTheme.typography.bodySmall,
        )
    }
}

@Composable
private fun SyncTab(controller: SyncController) {
    val scope = rememberCoroutineScope()
    val config = remember { controller.config() }
    var endpoint by remember { mutableStateOf(config.endpoint) }
    var user by remember { mutableStateOf(config.user) }
    var password by remember { mutableStateOf(config.password) }
    var root by remember { mutableStateOf(config.root) }
    var books by remember { mutableStateOf(config.books) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(
            "任何支持 WebDAV 的网盘都行（坚果云、Nextcloud、群晖…）。填应用密码，不要用登录密码。",
            style = MaterialTheme.typography.bodySmall,
        )
        OutlinedTextField(
            value = endpoint,
            onValueChange = { endpoint = it },
            label = { Text("服务器地址") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        OutlinedTextField(
            value = user,
            onValueChange = { user = it },
            label = { Text("账号") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        OutlinedTextField(
            value = password,
            onValueChange = { password = it },
            label = { Text("应用密码") },
            singleLine = true,
            visualTransformation = PasswordVisualTransformation(),
            modifier = Modifier.fillMaxWidth(),
        )
        OutlinedTextField(
            value = root,
            onValueChange = { root = it },
            label = { Text("同步目录") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        Row(verticalAlignment = Alignment.CenterVertically) {
            Checkbox(checked = books, onCheckedChange = { books = it })
            Text("同时同步原书（占用云盘空间）")
        }
        Button(
            onClick = { scope.launch { controller.sync(endpoint, user, password, root, books) } },
            enabled = controller.state !is SyncUiState.Running && endpoint.isNotBlank(),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text("开始同步")
        }

        when (val state = controller.state) {
            SyncUiState.Idle -> Text(
                "填写地址后同步：设置、标注、阅读进度与会话都会合并；原书可选上传。",
                style = MaterialTheme.typography.bodySmall,
            )

            SyncUiState.Running -> Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                Text("同步中…")
            }

            is SyncUiState.Done -> {
                Text("推送 ${state.pushed} 本 · 拉取 ${state.pulled} 本 · 删除 ${state.deleted} 本")
                for (conflict in state.settingsConflicts.take(10)) {
                    Text(
                        "设置 ${conflict.key}：本机 ${conflict.local ?: "（无）"} / 远端 ${conflict.remote ?: "（无）"}",
                        style = MaterialTheme.typography.bodySmall,
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        TextButton(onClick = {
                            controller.resolveSetting(conflict, keepLocal = true)
                            scope.launch { controller.sync(endpoint, user, password, root, books) }
                        }) { Text("保留本机") }
                        TextButton(onClick = {
                            controller.resolveSetting(conflict, keepLocal = false)
                            scope.launch { controller.sync(endpoint, user, password, root, books) }
                        }) { Text("保留远端") }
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

/** 朗读: speed and engine policy. Both are ordinary settings, so they sync across devices. */
@Composable
private fun ReadAloudSettingsTab(
    settings: com.agentreader.mobile.sync.SettingsFile?,
    onlineTtsKeyProvider: (() -> String)?,
    onOnlineTtsKeyChange: ((String) -> Unit)?,
) {
    if (settings == null) {
        Text("这个宿主没有接入设置存储", modifier = Modifier.padding(24.dp))
        return
    }
    var rate by remember { mutableStateOf(ReadAloudPreference.rate(settings)) }
    var mode by remember { mutableStateOf(ReadAloudPreference.mode(settings)) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(
            "朗读用这台设备自带的语音，不需要下载模型；能离线读，也不需要 API Key。",
            style = MaterialTheme.typography.bodySmall,
        )

        Text("语速", style = MaterialTheme.typography.titleSmall)
        Row(
            // Seven chips do not fit a phone width; scroll instead of squashing the last one.
            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            for (value in listOf(0.7f, 0.85f, 1.0f, 1.15f, 1.3f, 1.6f, 2.0f)) {
                val selected = kotlin.math.abs(rate - value) < 0.01f
                Surface(
                    color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant,
                    contentColor = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant,
                    shape = MaterialTheme.shapes.small,
                    modifier = Modifier.clickable {
                        rate = value
                        ReadAloudPreference.writeRate(settings, value)
                    },
                ) {
                    Text(
                        "${value}×",
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                        style = MaterialTheme.typography.labelMedium,
                        maxLines = 1,
                        softWrap = false,
                    )
                }
            }
        }

        HorizontalDivider(Modifier.padding(vertical = 4.dp))
        Text("在线语音（OpenAI 兼容 /audio/speech）", style = MaterialTheme.typography.titleSmall)
        Text(
            "填了地址与 Key 就会在「自动 / 在线优先」里使用；音频按内容缓存，重复读同一页不再请求。",
            style = MaterialTheme.typography.bodySmall,
        )
        var baseUrl by remember { mutableStateOf(ReadAloudPreference.baseUrl(settings)) }
        var model by remember { mutableStateOf(ReadAloudPreference.model(settings)) }
        var voice by remember { mutableStateOf(ReadAloudPreference.voice(settings)) }
        var apiKey by remember { mutableStateOf(onlineTtsKeyProvider?.invoke().orEmpty()) }
        OutlinedTextField(
            value = baseUrl,
            onValueChange = { baseUrl = it },
            label = { Text("接口地址（含 /v1）") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        OutlinedTextField(
            value = model,
            onValueChange = { model = it },
            label = { Text("模型（tts-1 / tts-1-hd）") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        OutlinedTextField(
            value = voice,
            onValueChange = { voice = it },
            label = { Text("音色（${ReadAloudPreference.VOICES.joinToString(" / ")}）") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        OutlinedTextField(
            value = apiKey,
            onValueChange = { apiKey = it },
            label = { Text("API Key（存系统钥匙串）") },
            singleLine = true,
            visualTransformation = PasswordVisualTransformation(),
            modifier = Modifier.fillMaxWidth(),
        )
        Button(
            onClick = {
                ReadAloudPreference.writeOnline(settings, baseUrl, model, voice)
                onOnlineTtsKeyChange?.invoke(apiKey)
            },
            modifier = Modifier.fillMaxWidth(),
        ) { Text("保存在线语音设置") }

        HorizontalDivider(Modifier.padding(vertical = 4.dp))
        Text("引擎策略", style = MaterialTheme.typography.titleSmall)
        Text(
            "现在移动端只有本机语音可用；「仅在线」会因为没有在线引擎而直接报错，这是预期的。",
            style = MaterialTheme.typography.bodySmall,
        )
        for (option in com.agentreader.mobile.tts.TtsEngineMode.entries) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                RadioButton(
                    selected = mode == option,
                    onClick = {
                        mode = option
                        ReadAloudPreference.writeMode(settings, option)
                    },
                )
                Column {
                    Text(option.label, style = MaterialTheme.typography.bodyMedium)
                    Text(option.desc, style = MaterialTheme.typography.bodySmall)
                }
            }
        }
    }
}
