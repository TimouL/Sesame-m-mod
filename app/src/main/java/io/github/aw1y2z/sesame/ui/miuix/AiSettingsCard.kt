package io.github.aw1y2z.sesame.ui.miuix

import androidx.compose.foundation.clickable
import androidx.compose.material.DropdownMenu
import androidx.compose.material.DropdownMenuItem
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.aw1y2z.sesame.data.ConfigV2
import io.github.aw1y2z.sesame.data.ModelField
import io.github.aw1y2z.sesame.model.normal.answerAI.AnswerBank
import io.github.aw1y2z.sesame.util.ToastUtil
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.IconButton
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.basic.TextField
import top.yukonga.miuix.kmp.preference.SliderPreference
import top.yukonga.miuix.kmp.preference.SwitchPreference
import top.yukonga.miuix.kmp.theme.MiuixTheme
import java.net.HttpURLConnection
import java.net.URL
import kotlin.math.roundToInt

private fun aiField(code: String): ModelField<*>? =
    ConfigV2.INSTANCE.getModelFields("AnswerAI")?.get(code)

private fun normalizeAiBase(raw: String): String {
    var r = raw.trim().trimEnd('/')
    if (r.isEmpty()) return ""
    if (r.endsWith("/chat/completions")) r = r.removeSuffix("/chat/completions").trimEnd('/')
    if (!r.endsWith("/v1") && !Regex(".*/v\\d+$").matches(r)) r += "/v1"
    return r
}

private fun httpJson(url: String, token: String, body: String?): Pair<Int, String> {
    val conn = URL(url).openConnection() as HttpURLConnection
    conn.connectTimeout = 15000; conn.readTimeout = 60000
    conn.setRequestProperty("Authorization", "Bearer $token")
    if (body != null) {
        conn.requestMethod = "POST"; conn.doOutput = true
        conn.setRequestProperty("Content-Type", "application/json")
        conn.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
    }
    val code = conn.responseCode
    val stream = if (code in 200..299) conn.inputStream else conn.errorStream
    val text = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() } ?: ""
    conn.disconnect()
    return code to text
}

/** 自定义AI卡（2026-12-15 定稿）：地址识别、拉模型下拉、测试、令牌眼睛、输出上限定位点。 */
@Composable
fun AiCustomCard() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var url by remember { mutableStateOf(aiField("customAIUrl")?.value?.toString() ?: "") }
    var model by remember { mutableStateOf(aiField("customAIModel")?.value?.toString() ?: "") }
    var token by remember { mutableStateOf(aiField("customAIKey")?.value?.toString() ?: "") }
    var maxTokens by remember {
        mutableFloatStateOf(((aiField("customAIMaxTokens")?.value as? Int) ?: 1024).coerceIn(0, 8192).toFloat())
    }
    var showToken by remember { mutableStateOf(false) }
    var models by remember { mutableStateOf<List<String>>(emptyList()) }
    var modelsExpanded by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf("") }
    // 不自动保存：输入/选模型/测试都只改当前输入，点「保存」才写配置，
    // 测一个坏地址不会把原来能用的配置冲掉
    var savedSnapshot by remember {
        mutableStateOf(listOf(url, model, token, maxTokens.roundToInt().toString()))
    }
    val dirty = savedSnapshot != listOf(url, model, token, maxTokens.roundToInt().toString())
    fun save() {
        aiField("customAIUrl")?.setObjectValue(url)
        aiField("customAIModel")?.setObjectValue(model)
        aiField("customAIKey")?.setObjectValue(token)
        aiField("customAIMaxTokens")?.setObjectValue(maxTokens.roundToInt())
        savedSnapshot = listOf(url, model, token, maxTokens.roundToInt().toString())
        status = "已保存"
    }
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("自定义AI", fontSize = 16.sp, fontWeight = FontWeight.Medium, color = MiuixTheme.colorScheme.onBackground)
            Spacer(Modifier.width(8.dp))
            Text("仅支持 OpenAI 兼容模式", fontSize = 12.sp, color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
        }
        Spacer(Modifier.height(8.dp))
        Text("接口地址", fontSize = 13.sp, color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
        TextField(value = url, onValueChange = { url = it }, label = "", modifier = Modifier.fillMaxWidth())
        val normalized = normalizeAiBase(url)
        if (normalized.isNotEmpty()) {
            Text(normalized, fontSize = 12.sp, color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
        }
        Spacer(Modifier.height(8.dp))
        Text("模型名", fontSize = 13.sp, color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            TextField(value = model, onValueChange = { model = it }, label = "", modifier = Modifier.weight(1f))
            IconButton(onClick = {
                scope.launch {
                    status = "拉取模型中…"
                    try {
                        val (code, text) = withContext(Dispatchers.IO) {
                            httpJson(normalizeAiBase(url) + "/models", token, null)
                        }
                        if (code !in 200..299) { status = "拉模型失败：HTTP $code"; return@launch }
                        val data = JSONObject(text).optJSONArray("data")
                        val list = mutableListOf<String>()
                        if (data != null) for (i in 0 until data.length()) {
                            data.optJSONObject(i)?.optString("id")?.takeIf { it.isNotEmpty() }?.let { list.add(it) }
                        }
                        models = list
                        status = if (list.isEmpty()) "未拉到模型，可手填" else "已拉到 ${list.size} 个模型，点选或手填"
                    } catch (e: Exception) { status = "拉模型失败：${e.message}" }
                }
            }) {
                Icon(Icons.Filled.Refresh, contentDescription = "拉取模型", tint = MiuixTheme.colorScheme.primary)
            }
            TextButton(text = "测试", onClick = {
                scope.launch {
                    status = "测试中…"
                    val started = System.currentTimeMillis()
                    try {
                        val body = JSONObject().put("model", model)
                            .put("messages", org.json.JSONArray().put(JSONObject().put("role", "user").put("content", "ping")))
                            .put("stream", false).toString()
                        val (code, _) = withContext(Dispatchers.IO) {
                            httpJson(normalizeAiBase(url) + "/chat/completions", token, body)
                        }
                        val ms = System.currentTimeMillis() - started
                        status = if (code in 200..299) "连通正常，耗时 ${ms}ms" else "测试失败：HTTP $code，耗时 ${ms}ms"
                    } catch (e: Exception) { status = "测试失败：${e.message}" }
                }
            })
        }
        if (models.isNotEmpty()) {
            Box {
                TextButton(text = "选择模型（共 ${models.size} 个）", onClick = { modelsExpanded = true })
                DropdownMenu(expanded = modelsExpanded, onDismissRequest = { modelsExpanded = false },
                    modifier = Modifier.heightIn(max = 320.dp)) {
                    models.forEach { m ->
                        DropdownMenuItem(onClick = { model = m; modelsExpanded = false }) {
                            Text(m, fontSize = 13.sp)
                        }
                    }
                }
            }
        }
        Spacer(Modifier.height(8.dp))
        Text("令牌", fontSize = 13.sp, color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
        TextField(
            value = token, onValueChange = { token = it }, label = "",
            modifier = Modifier.fillMaxWidth(),
            visualTransformation = if (showToken) VisualTransformation.None else PasswordVisualTransformation(),
            trailingIcon = {
                IconButton(onClick = { showToken = !showToken }) {
                    Icon(
                        if (showToken) Icons.Filled.Visibility else Icons.Filled.VisibilityOff,
                        contentDescription = if (showToken) "隐藏令牌" else "显示令牌",
                        tint = MiuixTheme.colorScheme.onSurfaceVariantSummary
                    )
                }
            }
        )
        SliderPreference(
            title = "输出上限",
            summary = "512 / 1024 / 2048 为定位点",
            value = maxTokens,
            valueRange = 0f..8192f,
            valueText = if (maxTokens.roundToInt() == 0) "0（不发）" else maxTokens.roundToInt().toString(),
            showKeyPoints = true,
            keyPoints = listOf(512f, 1024f, 2048f),
            steps = 0,
            onValueChange = { maxTokens = it }
        )
        Row(verticalAlignment = Alignment.CenterVertically) {
            TextButton(text = "保存", onClick = { save() })
            if (dirty) {
                Text("有未保存的修改（测试用的是当前输入，不会自动保存）",
                    fontSize = 12.sp, color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
            }
        }
        if (status.isNotEmpty()) {
            Text(status, fontSize = 12.sp, color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
        }
    }
}

/** 本地题库卡：开关在顶部，搜索/新增/编辑/删除/清空、导入导出 txt。 */
@Composable
fun AnswerBankCard() {
    // 题库不分账号：主目录单文件，只分主/分身存储，root 到位后合并共享
    val context = LocalContext.current
    val field = aiField("enableAnswerBank")
    var enabled by remember { mutableStateOf(field?.value as? Boolean ?: true) }
    var query by remember { mutableStateOf("") }
    var refresh by remember { mutableIntStateOf(0) }
    var newQuestion by remember { mutableStateOf("") }
    var newAnswer by remember { mutableStateOf("") }
    var importText by remember { mutableStateOf("") }
    var importFailures by remember { mutableStateOf<List<String>>(emptyList()) }
    val entries = remember(refresh, query) {
        AnswerBank.entries().filter {
            query.isBlank() || it.any { cell -> cell.contains(query, true) }
        }.take(100)
    }
    Column(Modifier.fillMaxWidth()) {
        SwitchPreference(
            title = "启用本地题库",
            summary = "本地题库→种子题库→AI答→选择性随机；共 ${AnswerBank.size()} 条",
            checked = enabled,
            onCheckedChange = { enabled = it; field?.setObjectValue(it) }
        )
        Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp)) {
            TextField(value = query, onValueChange = { query = it }, label = "搜索题目/答案", modifier = Modifier.fillMaxWidth())
            entries.forEach {
                val q = it[0]
                val a = it[1]
                val excluded = it.getOrElse(2) { "" }
                val source = it.getOrElse(3) { "" }
                val entryStatus = it.getOrElse(4) { "" }
                Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(q, fontSize = 13.sp, color = MiuixTheme.colorScheme.onBackground)
                        Text(if (a.isEmpty()) "（无正确答案）" else a,
                            fontSize = 12.sp, color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
                        val meta = listOf(entryStatus, source,
                            if (excluded.isEmpty()) "" else "已排除：$excluded")
                            .filter { s -> s.isNotEmpty() }.joinToString(" · ")
                        if (meta.isNotEmpty()) {
                            Text(meta, fontSize = 11.sp,
                                color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
                        }
                    }
                    TextButton(text = "编辑", onClick = { newQuestion = q; newAnswer = a })
                    TextButton(text = "删除", onClick = { AnswerBank.removeByQuestion(q); refresh++ })
                }
            }
            Spacer(Modifier.height(6.dp))
            TextField(value = newQuestion, onValueChange = { newQuestion = it }, label = "题目", modifier = Modifier.fillMaxWidth())
            TextField(value = newAnswer, onValueChange = { newAnswer = it }, label = "答案", modifier = Modifier.fillMaxWidth())
            Row {
                TextButton(text = "新增/保存", onClick = {
                    if (newQuestion.isNotBlank() && newAnswer.isNotBlank()) {
                        AnswerBank.upsert(newQuestion.trim(), newAnswer.trim(), "手动维护")
                        newQuestion = ""; newAnswer = ""; refresh++
                    }
                })
                TextButton(text = "清空", onClick = { AnswerBank.clear(); refresh++ })
                TextButton(text = "导出", onClick = {
                    val cm = context.getSystemService(android.content.Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
                    cm.setPrimaryClip(android.content.ClipData.newPlainText("answer_bank", AnswerBank.exportTxt()))
                    ToastUtil.show(context, "题库已复制到剪贴板（题目|答案）")
                })
            }
            TextField(value = importText, onValueChange = { importText = it }, label = "导入：逐行 题目|答案", modifier = Modifier.fillMaxWidth())
            TextButton(text = "导入", onClick = {
                val r = AnswerBank.importTxtDetailed(importText, "手动导入")
                ToastUtil.show(context, "导入成功 ${r.ok} 条，失败 ${r.fail} 条")
                importFailures = r.failures
                if (r.fail == 0) importText = ""
                refresh++
            })
            importFailures.forEach { failure ->
                Text(failure, fontSize = 12.sp, color = MiuixTheme.colorScheme.error)
            }
        }
    }
}
