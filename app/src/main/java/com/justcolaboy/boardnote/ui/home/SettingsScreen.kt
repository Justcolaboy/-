package com.justcolaboy.boardnote.ui.home

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.justcolaboy.boardnote.BuildConfig
import com.justcolaboy.boardnote.data.AiError
import com.justcolaboy.boardnote.data.CloudAiSettings
import com.justcolaboy.boardnote.data.CustomAiSettings
import com.justcolaboy.boardnote.data.loadCloudAiSettings
import com.justcolaboy.boardnote.data.loadCustomAiSettings
import com.justcolaboy.boardnote.data.saveCloudAiSettings
import com.justcolaboy.boardnote.data.saveCustomAiSettings
import com.justcolaboy.boardnote.data.setUseCustomAi
import com.justcolaboy.boardnote.data.testCustomAi
import com.justcolaboy.boardnote.data.useCustomAi
import com.justcolaboy.boardnote.ui.theme.ThemeMode
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(themeMode: ThemeMode, onThemeChange: (ThemeMode) -> Unit, topLevel: Boolean = false, showCustom: Boolean = false,
    onStudyHistory: (() -> Unit)? = null, onBack: () -> Unit) {
    Scaffold(containerColor = MaterialTheme.colorScheme.background,
        contentWindowInsets = if (topLevel) WindowInsets(0) else ScaffoldDefaults.contentWindowInsets, topBar = {
        TopAppBar(title = { Text(if (topLevel) "我的" else "设置") }, navigationIcon = {
            if (!topLevel) IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "返回") }
        })
    }) { padding ->
        Box(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.TopCenter) {
            Column(Modifier.widthIn(max = 660.dp).fillMaxWidth().verticalScroll(rememberScrollState()).padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)) {
                if (onStudyHistory != null) androidx.compose.material3.OutlinedButton(onClick = onStudyHistory) {
                    Text("错题本与作答历史")
                }
                Text("外观", style = MaterialTheme.typography.titleMedium)
                OutlinedCard(Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.large) {
                    Column(Modifier.selectableGroup()) {
                        ThemeMode.entries.forEach { mode ->
                            Row(Modifier.fillMaxWidth().heightIn(min = 52.dp)
                                .selectable(mode == themeMode, role = Role.RadioButton, onClick = { onThemeChange(mode) })
                                .padding(horizontal = 18.dp), verticalAlignment = Alignment.CenterVertically) {
                                RadioButton(selected = mode == themeMode, onClick = null)
                                Spacer(Modifier.width(12.dp))
                                Text(mode.label, style = MaterialTheme.typography.bodyLarge)
                            }
                        }
                    }
                }
                Text("AI 服务", style = MaterialTheme.typography.titleMedium)
                AiServiceSettings(showCustom)
                Text("本地识别", style = MaterialTheme.typography.titleMedium)
                OutlinedCard(Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.large) {
                    Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(9.dp)) {
                        Text("本地识别模型", style = MaterialTheme.typography.titleMedium)
                        Text("PP-OCRv6 small · 已内置", color = MaterialTheme.colorScheme.onSurfaceVariant)
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                        Text("拍摄、OCR 识别、核对和保存都可以离线使用。", style = MaterialTheme.typography.bodyMedium)
                    }
                }
                Text("应用版本 ${BuildConfig.VERSION_NAME}", color = MaterialTheme.colorScheme.onSurfaceVariant,
                    style = MaterialTheme.typography.labelLarge)
            }
        }
    }
}

@Composable
private fun AiServiceSettings(showCustom: Boolean) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var saved by remember { mutableStateOf(loadCustomAiSettings(context)) }
    var custom by rememberSaveable { mutableStateOf(showCustom || useCustomAi(context)) }
    var baseUrl by rememberSaveable { mutableStateOf(saved?.baseUrl.orEmpty()) }
    var modelId by rememberSaveable { mutableStateOf(saved?.modelId.orEmpty()) }
    var key by remember { mutableStateOf("") }
    var testing by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<String?>(null) }
    val team = BuildConfig.PUBLIC_AI_URL.isNotEmpty()
    val savedKey = saved?.takeIf { it.baseUrl == baseUrl.trim() }?.apiKey.orEmpty()
    val draft = CustomAiSettings(baseUrl.trim(), key.trim().ifBlank { savedKey }, modelId.trim())
    val ready = draft.baseUrl.isNotBlank() && draft.apiKey.isNotBlank() && draft.modelId.isNotBlank()

    OutlinedCard(Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.large) {
        Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(Modifier.selectableGroup(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(selected = !custom, enabled = !testing, onClick = {
                    try {
                        setUseCustomAi(context, false)
                        custom = false
                        message = null
                    } catch (_: Exception) { message = "切换失败，请重试" }
                }, label = { Text(if (team) "团队默认" else "板书网关") })
                FilterChip(selected = custom, enabled = !testing, onClick = {
                    custom = true
                    message = null
                }, label = { Text("自定义模型") })
            }
            if (!custom && team) Text("使用团队网关。打开笔记即可联网整理。", style = MaterialTheme.typography.bodyMedium)
            if (custom) {
                Text("整理时会将本页文字和相关课程片段发送到所选服务。", style = MaterialTheme.typography.bodySmall)
                OutlinedTextField(baseUrl, { baseUrl = it; message = null }, label = { Text("Base URL") },
                    placeholder = { Text("https://服务地址/v1") }, enabled = !testing, singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri), modifier = Modifier.fillMaxWidth())
                OutlinedTextField(key, { key = it; message = null }, label = { Text("API Key") },
                    placeholder = { if (savedKey.isNotEmpty()) Text("已保存，留空继续使用") },
                    enabled = !testing, singleLine = true, visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password), modifier = Modifier.fillMaxWidth())
                OutlinedTextField(modelId, { modelId = it; message = null }, label = { Text("模型 ID") },
                    enabled = !testing, singleLine = true, modifier = Modifier.fillMaxWidth())
                Text(
                    "需要支持结构化 JSON 输出。公开版未配置网页检索。",
                    style = MaterialTheme.typography.bodySmall
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(enabled = ready && !testing, onClick = {
                        try {
                            saveCustomAiSettings(context, draft)
                            setUseCustomAi(context, true)
                            saved = draft
                            key = ""
                            message = "正在使用自定义模型"
                        } catch (error: AiError) { message = error.hint }
                        catch (_: Exception) { message = "保存失败，请重试" }
                    }) { Text("保存并使用") }
                    OutlinedButton(enabled = ready && !testing, onClick = {
                        testing = true
                        message = null
                        scope.launch {
                            try {
                                testCustomAi(draft)
                                message = "连接成功，模型支持 JSON 输出"
                            } catch (error: CancellationException) { throw error }
                            catch (error: AiError) { message = error.hint }
                            catch (_: Exception) { message = "连接测试失败，请重试" }
                            finally { testing = false }
                        }
                    }) { Text(if (testing) "测试中" else "测试连接") }
                }
                if (saved != null) TextButton(enabled = !testing, onClick = {
                    try {
                        setUseCustomAi(context, false)
                        saveCustomAiSettings(context, null)
                        saved = null
                        baseUrl = ""
                        modelId = ""
                        key = ""
                        custom = false
                        message = "已清除自定义配置"
                    } catch (_: Exception) { message = "清除失败，请重试" }
                }) { Text("清除自定义配置") }
            }
            message?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
        }
    }
    if (!custom && !team) CloudAiSettingsCard()
}

@Composable
private fun CloudAiSettingsCard() {
    val context = LocalContext.current
    var saved by remember { mutableStateOf(loadCloudAiSettings(context)) }
    var server by rememberSaveable { mutableStateOf(saved?.server.orEmpty()) }
    var token by remember { mutableStateOf("") }
    var message by remember { mutableStateOf<String?>(null) }
    OutlinedCard(Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.large) {
        Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(if (saved == null) "尚未配置服务" else "服务地址和令牌已保存", style = MaterialTheme.typography.titleMedium)
            Text("点开始整理时，将本页笔记文字发送到下面配置的服务。", style = MaterialTheme.typography.bodyMedium)
            OutlinedTextField(value = server, onValueChange = { server = it; message = null },
                label = { Text("服务地址") }, placeholder = { Text("https://notes.example.com") },
                singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                modifier = Modifier.fillMaxWidth())
            OutlinedTextField(value = token, onValueChange = { token = it; message = null },
                label = { Text("访问令牌") }, singleLine = true,
                visualTransformation = PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                modifier = Modifier.fillMaxWidth())
            message?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = {
                    try {
                        val next = CloudAiSettings(server.trim().trimEnd('/'), token.trim())
                        saveCloudAiSettings(context, next)
                        saved = next
                        token = ""
                        message = "服务配置已保存"
                    } catch (error: AiError) {
                        message = error.hint
                    } catch (_: Exception) {
                        message = "保存失败，请重试"
                    }
                }, enabled = server.isNotBlank() && token.isNotBlank()) { Text("保存配置") }
                if (saved != null) {
                    TextButton(onClick = {
                        saveCloudAiSettings(context, null)
                        saved = null
                        token = ""
                        server = ""
                        message = "已清除服务配置"
                    }) { Text("清除配置") }
                }
            }
        }
    }
}
