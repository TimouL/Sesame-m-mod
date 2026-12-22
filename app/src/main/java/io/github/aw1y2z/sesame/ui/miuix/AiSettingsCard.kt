package io.github.aw1y2z.sesame.ui.miuix

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupProperties
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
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
import top.yukonga.miuix.kmp.basic.Button
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.HorizontalDivider
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.IconButton
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextField
import top.yukonga.miuix.kmp.preference.RadioButtonPreference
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

/**
 * 卡内小节标签：与偏好行（ArrowPreference/SwitchPreference）同一左距（16dp）、
 * 标题 15sp + 可选小字摘要，不再自绘大标题（卡名由分组页 SmallTitle 给）。
 */
@Composable
private fun AiSectionLabel(title: String, summary: String? = null) {
    Column(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 14.dp, bottom = 6.dp)) {
        Text(title, fontSize = 15.sp, color = MiuixTheme.colorScheme.onBackground)
        if (summary != null) {
            Text(summary, fontSize = 12.sp, color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
        }
    }
}

/**
 * 无边框文字动作（同许愿池「展开/收起」、搜索行「×」的做法）：
 * 行内次要动作不叠 TextButton 的药片底色，避免一排按钮与偏好行风格打架；
 * 主动作（保存）才用 Button 主色按钮，确认弹窗仍用 ConfirmDialog 的 TextButton。
 */
@Composable
private fun AiTextAction(text: String, danger: Boolean = false, onClick: () -> Unit) {
    Text(
        text,
        fontSize = 14.sp,
        color = if (danger) MiuixTheme.colorScheme.error else MiuixTheme.colorScheme.primary,
        modifier = Modifier.clickable { onClick() }.padding(horizontal = 12.dp, vertical = 8.dp)
    )
}

/** 主动作按钮：同协议页 Button 主色/灰底分主次，整行宽、48dp 高。 */
@Composable
private fun AiPrimaryButton(text: String, primary: Boolean, onClick: () -> Unit) {
    Button(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp).height(48.dp),
        colors = if (primary) ButtonDefaults.buttonColorsPrimary() else ButtonDefaults.buttonColors()
    ) {
        Text(
            text = text,
            fontSize = 15.sp,
            fontWeight = FontWeight.Medium,
            color = if (primary) Color.White else MiuixTheme.colorScheme.onBackground
        )
    }
}

/**
 * 模型行结果小字：贴在模型输入框正下方（2026-12-22 预览定稿），
 * 拉模型/测试/已选都在原地看；空时也占一行高，结果出现不顶页面。
 */
@Composable
private fun AiStatusText(status: String) {
    Text(
        status.ifEmpty { " " },
        fontSize = 12.sp,
        color = when {
            status.contains("失败") -> MiuixTheme.colorScheme.error
            status.startsWith("连通正常") || status.startsWith("已拉到") ||
                status.startsWith("已选") -> Color(0xFF2E9E5B)
            else -> MiuixTheme.colorScheme.onSurfaceVariantSummary
        },
        modifier = Modifier.fillMaxWidth().padding(top = 6.dp).heightIn(min = 18.dp)
    )
}

/**
 * 自定义AI卡（2026-12-15 定稿，卡名「自定义AI」由分组页分块 SmallTitle 给）：
 * 地址识别、拉模型浮层单选列表、测试、令牌眼睛、输出上限定位点、显式保存。
 * 2026-12-22 预览优化：拉模型/测试结果贴模型输入框下，模型列表改浮层不顶页面、
 * 选中自动收起、已拉过点输入框重开，未保存提示贴保存按钮上方。
 * 与本地题库是两张独立卡（见 MiuixGroupFieldsActivity 的 ANSWER_AI_BLOCKS）。
 */
@Composable
fun AiCustomCard(userId: String? = null) {
    val scope = rememberCoroutineScope()
    var url by remember { mutableStateOf(aiField("customAIUrl")?.value?.toString() ?: "") }
    var model by remember { mutableStateOf(aiField("customAIModel")?.value?.toString() ?: "") }
    var token by remember { mutableStateOf(aiField("customAIKey")?.value?.toString() ?: "") }
    var maxTokens by remember {
        mutableFloatStateOf(((aiField("customAIMaxTokens")?.value as? Int) ?: 1024).coerceIn(0, 8192).toFloat())
    }
    var showToken by remember { mutableStateOf(false) }
    var models by remember { mutableStateOf<List<String>>(emptyList()) }
    var modelsOpen by remember { mutableStateOf(false) }
    var modelQuery by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    // 结果就近：拉模型/测试/已选贴模型行下，保存结果贴保存按钮上，不再共用一行跑到页底
    var modelStatus by remember { mutableStateOf("") }
    var saveStatus by remember { mutableStateOf("") }
    var modelAnchorSize by remember { mutableStateOf(IntSize.Zero) }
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
        // 立即落盘：只写内存靠退出保存会被宿主重载冲掉（地址恢复默认的根因）
        val ok = userId != null && ConfigV2.save(userId, true)
        if (ok) savedSnapshot = listOf(url, model, token, maxTokens.roundToInt().toString())
        saveStatus = if (ok) "已保存" else "保存失败：未获取到账号或写盘失败"
    }
    Column(Modifier.fillMaxWidth().padding(bottom = 14.dp)) {
        Text(
            "仅支持 OpenAI 兼容模式",
            fontSize = 12.sp,
            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
            modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 10.dp)
        )
        AiSectionLabel("接口地址")
        TextField(
            value = url, onValueChange = { url = it }, label = "",
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp)
        )
        val normalized = normalizeAiBase(url)
        Text(
            if (normalized.isEmpty()) "只填域名即可，自动补 /v1；误填 /chat/completions 会自动剥掉"
            else "识别为：$normalized/chat/completions",
            fontSize = 12.sp,
            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
            modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 6.dp)
        )
        HorizontalDivider(modifier = Modifier.padding(start = 16.dp, top = 12.dp))
        AiSectionLabel("模型名", "点刷新图标拉模型列表点选，也可以直接手填；已拉过时点输入框重新打开列表")
        // 模型行 + 结果小字为浮层锚点：列表以 Popup 覆盖在卡片上，不展开顶走令牌/保存
        Box(
            Modifier.fillMaxWidth().onSizeChanged { modelAnchorSize = it }
        ) {
            Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
                Row(
                    Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    TextField(
                        value = model, onValueChange = { model = it }, label = "",
                        // 已拉过模型时点输入框重开列表，不用再刷新；只观察按下不消费，
                        // 手填编辑照常（焦点没变化时 onFocusChanged 不会再触发，故不用它）
                        modifier = Modifier.weight(1f).pointerInput(models.isNotEmpty()) {
                            if (models.isEmpty()) return@pointerInput
                            awaitPointerEventScope {
                                while (true) {
                                    val event = awaitPointerEvent(PointerEventPass.Initial)
                                    if (event.type == PointerEventType.Press) modelsOpen = true
                                }
                            }
                        }
                    )
                    IconButton(onClick = {
                        if (busy) return@IconButton
                        busy = true
                        scope.launch {
                            modelStatus = "拉取模型中…"
                            try {
                                val (code, text) = withContext(Dispatchers.IO) {
                                    httpJson(normalizeAiBase(url) + "/models", token, null)
                                }
                                if (code !in 200..299) { modelStatus = "拉模型失败：HTTP $code"; return@launch }
                                val data = JSONObject(text).optJSONArray("data")
                                val list = mutableListOf<String>()
                                if (data != null) for (i in 0 until data.length()) {
                                    data.optJSONObject(i)?.optString("id")?.takeIf { it.isNotEmpty() }?.let { list.add(it) }
                                }
                                models = list
                                modelQuery = ""
                                modelsOpen = list.isNotEmpty()
                                modelStatus = if (list.isEmpty()) "未拉到模型，可手填" else "已拉到 ${list.size} 个模型，点选或手填"
                            } catch (e: Exception) { modelStatus = "拉模型失败：${e.message}" }
                            finally { busy = false }
                        }
                    }) {
                        Icon(
                            Icons.Filled.Refresh, contentDescription = "拉取模型",
                            tint = if (busy) MiuixTheme.colorScheme.onSurfaceVariantSummary
                            else MiuixTheme.colorScheme.primary
                        )
                    }
                    AiTextAction("测试") {
                        if (busy) return@AiTextAction
                        busy = true
                        scope.launch {
                            modelStatus = "测试中…"
                            val started = System.currentTimeMillis()
                            try {
                                val body = JSONObject().put("model", model)
                                    .put("messages", org.json.JSONArray().put(JSONObject().put("role", "user").put("content", "ping")))
                                    .put("stream", false).toString()
                                val (code, _) = withContext(Dispatchers.IO) {
                                    httpJson(normalizeAiBase(url) + "/chat/completions", token, body)
                                }
                                val ms = System.currentTimeMillis() - started
                                modelStatus = if (code in 200..299) "连通正常，耗时 ${ms}ms" else "测试失败：HTTP $code，耗时 ${ms}ms"
                            } catch (e: Exception) { modelStatus = "测试失败：${e.message}" }
                            finally { busy = false }
                        }
                    }
                }
                AiStatusText(modelStatus)
            }
            if (modelsOpen && models.isNotEmpty()) {
                val filteredModels = models.filter {
                    modelQuery.isBlank() || it.contains(modelQuery, true)
                }
                val density = LocalDensity.current
                Popup(
                    alignment = Alignment.TopStart,
                    offset = IntOffset(
                        with(density) { 16.dp.roundToPx() },
                        modelAnchorSize.height
                    ),
                    onDismissRequest = { modelsOpen = false },
                    properties = PopupProperties(focusable = true)
                ) {
                    Column(
                        Modifier
                            .width(
                                with(density) {
                                    (modelAnchorSize.width - 32.dp.roundToPx())
                                        .coerceAtLeast(0).toDp()
                                }
                            )
                            .shadow(12.dp, RoundedCornerShape(14.dp))
                            .clip(RoundedCornerShape(14.dp))
                            .background(MiuixTheme.colorScheme.surface)
                            .border(
                                1.dp, MiuixTheme.colorScheme.surfaceVariant,
                                RoundedCornerShape(14.dp)
                            )
                            .padding(bottom = 6.dp)
                    ) {
                        Row(
                            Modifier.fillMaxWidth().padding(start = 12.dp, end = 12.dp, top = 10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            TextField(
                                value = modelQuery, onValueChange = { modelQuery = it },
                                label = "搜索模型", modifier = Modifier.weight(1f),
                                trailingIcon = {
                                    if (modelQuery.isNotEmpty()) {
                                        Text(
                                            "×", fontSize = 16.sp,
                                            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                                            modifier = Modifier.padding(end = 12.dp)
                                                .clickable { modelQuery = "" }
                                        )
                                    }
                                }
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(
                                "共 ${filteredModels.size} 个", fontSize = 12.sp,
                                color = MiuixTheme.colorScheme.onSurfaceVariantSummary
                            )
                        }
                        Spacer(Modifier.height(6.dp))
                        if (filteredModels.isEmpty()) {
                            Text(
                                "没有匹配的模型，可直接手填", fontSize = 14.sp,
                                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                                modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp)
                            )
                        } else {
                            Column(
                                Modifier.fillMaxWidth().heightIn(max = 240.dp)
                                    .verticalScroll(rememberScrollState())
                            ) {
                                filteredModels.forEach { m ->
                                    RadioButtonPreference(
                                        title = m,
                                        selected = model == m,
                                        onClick = {
                                            // 选中即填入并自动收起，结果就近显示
                                            model = m
                                            modelsOpen = false
                                            modelStatus = "已选 $m"
                                        }
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
        HorizontalDivider(modifier = Modifier.padding(start = 16.dp, top = 12.dp))
        AiSectionLabel("令牌")
        TextField(
            value = token, onValueChange = { token = it }, label = "",
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
            visualTransformation = if (showToken) VisualTransformation.None else PasswordVisualTransformation(),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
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
        // 保存状态贴保存按钮上方：未保存橙色圆点，保存后变灰「已保存」
        Text(
            when {
                dirty -> "● 有未保存的修改（测试用的是当前输入，不会自动保存）"
                saveStatus.isNotEmpty() -> saveStatus
                else -> "已保存"
            },
            fontSize = 12.sp,
            color = when {
                dirty -> Color(0xFFE08A00)
                saveStatus.contains("失败") -> MiuixTheme.colorScheme.error
                else -> MiuixTheme.colorScheme.onSurfaceVariantSummary
            },
            modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 6.dp)
        )
        AiPrimaryButton(text = if (dirty) "保存修改" else "保存", primary = dirty) {
            if (dirty) save() else saveStatus = "没有未保存的修改"
        }
    }
}

/**
 * 本地题库卡（与自定义AI分开两张卡，卡名「本地题库」由分组页分块 SmallTitle 给）：
 * 开关在卡顶部，搜索/列表（题干/答案/来源/状态）、新增/编辑/删除（确认）、
 * 清空（确认）、导入导出 txt（逐行 题目|答案，失败行回报）。
 */
@Composable
fun AnswerBankCard() {
    // 题库不分账号：主目录单文件，只分主/分身存储，root 到位后合并共享
    val context = LocalContext.current
    val field = aiField("enableAnswerBank")
    var enabled by remember { mutableStateOf(field?.value as? Boolean ?: true) }
    var query by remember { mutableStateOf("") }
    var refresh by remember { mutableIntStateOf(0) }
    var formQuestion by remember { mutableStateOf("") }
    var formAnswer by remember { mutableStateOf("") }
    // 正在编辑的原题干；null = 新增。改题干保存时删旧条目，不留两条
    var editingQuestion by remember { mutableStateOf<String?>(null) }
    var importText by remember { mutableStateOf("") }
    var importFailures by remember { mutableStateOf<List<String>>(emptyList()) }
    var pendingDelete by remember { mutableStateOf<String?>(null) }
    var pendingClear by remember { mutableStateOf(false) }
    val filtered = remember(refresh, query) {
        AnswerBank.entries().filter {
            query.isBlank() || it.any { cell -> cell.contains(query, true) }
        }
    }
    val entries = filtered.take(100)
    Column(Modifier.fillMaxWidth().padding(bottom = 14.dp)) {
        SwitchPreference(
            title = "启用本地题库",
            summary = "本地题库→种子题库→AI答→选择性随机；共 ${AnswerBank.size()} 条",
            checked = enabled,
            onCheckedChange = { enabled = it; field?.setObjectValue(it) }
        )
        HorizontalDivider(modifier = Modifier.padding(start = 16.dp))
        AiSectionLabel("题库条目", "答对登记正确、答错登记排除；来源只作记录")
        TextField(
            value = query, onValueChange = { query = it }, label = "搜索题目 / 答案 / 来源",
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
            trailingIcon = {
                if (query.isNotEmpty()) {
                    Text(
                        "×", fontSize = 16.sp,
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                        modifier = Modifier.padding(end = 12.dp).clickable { query = "" }
                    )
                }
            }
        )
        Text(
            when {
                filtered.isEmpty() && query.isNotBlank() -> "没有匹配「$query」的条目"
                filtered.isEmpty() -> "题库为空，在下方新增或导入后在这里维护"
                filtered.size > entries.size -> "共 ${filtered.size} 条，只显示前 ${entries.size} 条，搜索可缩小范围"
                query.isNotBlank() -> "匹配 ${filtered.size} 条"
                else -> "共 ${filtered.size} 条"
            },
            fontSize = 12.sp,
            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp)
        )
        entries.forEachIndexed { index, entry ->
            val q = entry[0]
            val a = entry[1]
            val excluded = entry.getOrElse(2) { "" }
            val source = entry.getOrElse(3) { "" }
            val entryStatus = entry.getOrElse(4) { "" }
            if (index > 0) HorizontalDivider(modifier = Modifier.padding(start = 16.dp))
            Row(
                Modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp, top = 10.dp, bottom = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            Modifier.size(8.dp).clip(CircleShape)
                                .background(if (a.isNotEmpty()) Color(0xFF2E9E5B) else Color(0xFFD9534F))
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(q, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                            color = MiuixTheme.colorScheme.onBackground)
                    }
                    Text(
                        "答案：" + if (a.isEmpty()) "（无正确答案）" else a, fontSize = 13.sp,
                        maxLines = 1, overflow = TextOverflow.Ellipsis,
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                        modifier = Modifier.padding(start = 16.dp)
                    )
                    val meta = listOf(if (excluded.isEmpty()) "" else "已排除：$excluded")
                        .filter { it.isNotEmpty() }.joinToString(" · ")
                    if (meta.isNotEmpty()) {
                        Text(meta, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                            modifier = Modifier.padding(start = 16.dp))
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        Modifier.clip(RoundedCornerShape(8.dp))
                            .background(MiuixTheme.colorScheme.surfaceContainer)
                            .padding(horizontal = 7.dp, vertical = 2.dp)
                    ) {
                        Text(source.ifEmpty { "手动导入" }, fontSize = 11.sp, maxLines = 1,
                            color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
                    }
                    AiTextAction("编辑") {
                        editingQuestion = q; formQuestion = q; formAnswer = a
                    }
                    AiTextAction("删除", danger = true) { pendingDelete = q }
                }
            }
        }
        HorizontalDivider(modifier = Modifier.padding(start = 16.dp, top = 12.dp))
        AiSectionLabel(
            if (editingQuestion == null) "新增条目" else "编辑条目",
            if (editingQuestion == null) null else "保存后按新题干/答案更新，取消则不改动"
        )
        TextField(
            value = formQuestion, onValueChange = { formQuestion = it }, label = "题目",
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp)
        )
        Spacer(Modifier.height(8.dp))
        TextField(
            value = formAnswer, onValueChange = { formAnswer = it }, label = "答案",
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp)
        )
        Spacer(Modifier.height(10.dp))
        AiPrimaryButton(
            text = if (editingQuestion == null) "新增到题库" else "保存修改",
            primary = formQuestion.isNotBlank() && formAnswer.isNotBlank()
        ) {
            if (formQuestion.isBlank() || formAnswer.isBlank()) {
                ToastUtil.show(context, "题目和答案都要填")
                return@AiPrimaryButton
            }
            val old = editingQuestion
            AnswerBank.upsert(formQuestion.trim(), formAnswer.trim(), "手动维护")
            if (old != null && old != formQuestion.trim()) AnswerBank.removeByQuestion(old)
            ToastUtil.show(context, if (old == null) "已新增" else "已保存修改")
            editingQuestion = null; formQuestion = ""; formAnswer = ""; refresh++
        }
        if (editingQuestion != null) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                AiTextAction("取消编辑") {
                    editingQuestion = null; formQuestion = ""; formAnswer = ""
                }
            }
        }
        HorizontalDivider(modifier = Modifier.padding(start = 16.dp, top = 12.dp))
        AiSectionLabel("导入 / 导出", "逐行「题目|答案」；导出复制到剪贴板，导入把文本粘贴到下方")
        TextField(
            value = importText, onValueChange = { importText = it },
            label = "导入文本（题目|答案，一行一条）",
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
            singleLine = false, maxLines = 6
        )
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            AiTextAction("导入") {
                if (importText.isBlank()) {
                    ToastUtil.show(context, "先把要导入的文本粘贴到上方")
                    return@AiTextAction
                }
                val r = AnswerBank.importTxtDetailed(importText, "手动导入")
                ToastUtil.show(context, "导入成功 ${r.ok} 条，失败 ${r.fail} 条")
                importFailures = r.failures
                if (r.fail == 0) importText = ""
                refresh++
            }
            AiTextAction("导出到剪贴板") {
                val text = AnswerBank.exportTxt()
                if (text.isEmpty()) {
                    ToastUtil.show(context, "没有可导出的条目（需有已确认答案）")
                    return@AiTextAction
                }
                val cm = context.getSystemService(android.content.Context.CLIPBOARD_SERVICE)
                    as android.content.ClipboardManager
                cm.setPrimaryClip(android.content.ClipData.newPlainText("answer_bank", text))
                ToastUtil.show(context, "题库已复制到剪贴板（题目|答案，共 ${text.count { it == '\n' }} 条）")
            }
            Spacer(Modifier.weight(1f))
            AiTextAction("清空题库", danger = true) { pendingClear = true }
        }
        importFailures.forEach { failure ->
            Text(
                failure, fontSize = 12.sp, color = MiuixTheme.colorScheme.error,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 2.dp)
            )
        }
    }
    pendingDelete?.let { q ->
        ConfirmDialog(
            title = "删除这条？",
            text = if (q.length > 80) q.take(80) + "…" else q,
            onConfirm = {
                AnswerBank.removeByQuestion(q)
                if (editingQuestion == q) {
                    editingQuestion = null; formQuestion = ""; formAnswer = ""
                }
                pendingDelete = null; refresh++
                ToastUtil.show(context, "已删除")
            },
            onDismiss = { pendingDelete = null }
        )
    }
    if (pendingClear) {
        ConfirmDialog(
            title = "清空题库？",
            text = "共 ${AnswerBank.size()} 条（含未确认种子），清空后无法恢复，建议先导出到剪贴板留底。",
            onConfirm = {
                AnswerBank.clear()
                editingQuestion = null; formQuestion = ""; formAnswer = ""
                pendingClear = false; refresh++
                ToastUtil.show(context, "题库已清空")
            },
            onDismiss = { pendingClear = false }
        )
    }
}
