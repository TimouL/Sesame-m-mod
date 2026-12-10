package io.github.aw1y2z.sesame.ui.miuix

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.activity.compose.setContent
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import io.github.aw1y2z.sesame.R
import io.github.aw1y2z.sesame.data.AccountSwitchConfig
import io.github.aw1y2z.sesame.data.Agreement
import io.github.aw1y2z.sesame.data.ViewAppInfo
import io.github.aw1y2z.sesame.util.GitHubLogUploader
import io.github.aw1y2z.sesame.util.ToastUtil
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.basic.SmallTitle
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.basic.TextField
import top.yukonga.miuix.kmp.preference.ArrowPreference
import top.yukonga.miuix.kmp.theme.MiuixTheme

/** 关于应用二级页:图标 + 项目名 + 版本 + 链接/维护者信息,与其它二级页统一风格(LogTopBar)。 */
class MiuixAboutActivity : MiuixBaseActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setAppContent {
            AboutScreen(this)
        }
    }
}

@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
fun AboutScreen(activity: MiuixAboutActivity) {
    // 日志上传（2026-12-10）：token 是否已设置、上次上传摘要、上传中状态；保存/上传完成后刷新。
    var tokenSet by remember { mutableStateOf(AccountSwitchConfig.getGithubLogToken().isNotEmpty()) }
    var lastUpload by remember { mutableStateOf(AccountSwitchConfig.getGithubLogLastUpload()) }
    var lastIssueUrl by remember { mutableStateOf(AccountSwitchConfig.getGithubLogLastIssueUrl()) }
    var showTokenDialog by remember { mutableStateOf(false) }
    var uploading by remember { mutableStateOf(false) }
    Scaffold(
        topBar = {
            LogTopBar(
                title = "关于",
                onBack = { activity.finish() }
            )
        },
        containerColor = MiuixTheme.colorScheme.surface
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                // 左右留白与其它页面保持一致，否则卡片会顶到屏幕两边
                .padding(horizontal = 16.dp)
                .padding(top = 24.dp, bottom = 16.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Box(
                modifier = Modifier
                    .size(96.dp)
                    .clip(CircleShape)
                    .background(MiuixTheme.colorScheme.primary)
            ) {
                Image(
                    painter = painterResource(R.drawable.logo),
                    contentDescription = null,
                    modifier = Modifier.size(96.dp).clip(CircleShape)
                )
            }
            Spacer(Modifier.height(16.dp))
            Text(
                text = ViewAppInfo.getAppTitle(),
                fontSize = 24.sp,
                fontWeight = FontWeight.Bold,
                color = MiuixTheme.colorScheme.onBackground
            )
            Spacer(Modifier.height(4.dp))
            Text(
                text = "版本: ${ViewAppInfo.getAppVersion()}",
                fontSize = 13.sp,
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary
            )
            Spacer(Modifier.height(24.dp))
            CardColumn {
                ArrowPreference(
                    title = "在 GitHub 查看源码",
                    onClick = { openWebUrl(activity, "https://github.com/TimouL/Sesame-m-mod") }
                )
                ArrowPreference(
                    title = "用户协议",
                    // 同意时间只落在本机，这里回读展示，顺带说明「同意的是哪一版」
                    summary = "条款版本 ${Agreement.VERSION} · " +
                            (Agreement.acceptedAtText()?.let { "同意于 $it" } ?: "未记录同意时间"),
                    onClick = { openWebUrl(activity, TERMS_URL) }
                )
            }
            Spacer(Modifier.height(12.dp))
            SmallTitle(text = "日志上传")
            CardColumn {
                ArrowPreference(
                    title = "GitHub Token",
                    // 摘要不明文，只显示是否已设置（照设置页 PASSWORD 分支）
                    summary = if (tokenSet) "••••••••" else "未设置",
                    onClick = { showTokenDialog = true }
                )
                ArrowPreference(
                    title = "上传全部日志",
                    summary = if (uploading) "上传中…" else "打包日志并上传到私有仓 issue",
                    onClick = {
                        if (uploading) return@ArrowPreference
                        if (!tokenSet) {
                            ToastUtil.show(activity, "请先设置 GitHub Token")
                            return@ArrowPreference
                        }
                        uploading = true
                        ToastUtil.show(activity, "开始上传日志…")
                        GitHubLogUploader.uploadAllLogs { _, message, _ ->
                            activity.runOnUiThread {
                                uploading = false
                                ToastUtil.show(activity, message)
                                lastUpload = AccountSwitchConfig.getGithubLogLastUpload()
                                lastIssueUrl = AccountSwitchConfig.getGithubLogLastIssueUrl()
                            }
                        }
                    }
                )
                ArrowPreference(
                    title = "上次上传",
                    summary = lastUpload.ifEmpty { "暂无" },
                    onClick = {
                        if (lastIssueUrl.isNotEmpty()) {
                            openWebUrl(activity, lastIssueUrl)
                        }
                    }
                )
            }
            if (showTokenDialog) {
                var tokenText by remember { mutableStateOf(AccountSwitchConfig.getGithubLogToken()) }
                Dialog(onDismissRequest = { showTokenDialog = false }) {
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .background(MiuixTheme.colorScheme.surface, RoundedCornerShape(16.dp))
                            .padding(16.dp)
                    ) {
                        Column {
                            Text(
                                "GitHub Token（细粒度 PAT，只给 xr-reverse 的 contents:write + issues:write）",
                                color = MiuixTheme.colorScheme.onBackground
                            )
                            Spacer(Modifier.height(8.dp))
                            TextField(
                                value = tokenText,
                                onValueChange = { tokenText = it },
                                label = "",
                                modifier = Modifier.fillMaxWidth(),
                                visualTransformation = PasswordVisualTransformation(),
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                            )
                            Spacer(Modifier.height(8.dp))
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                                TextButton(text = "取消", onClick = { showTokenDialog = false })
                                Spacer(Modifier.width(8.dp))
                                TextButton(text = "保存", onClick = {
                                    // 保存失败要明说：之前这里不看返回值，写盘失败也报“已保存”。
                                    if (AccountSwitchConfig.setGithubLogToken(tokenText.trim())) {
                                        tokenSet = tokenText.trim().isNotEmpty()
                                        showTokenDialog = false
                                        ToastUtil.show(activity, "GitHub Token 已保存")
                                    } else {
                                        ToastUtil.show(activity, "保存失败，请重试")
                                    }
                                })
                            }
                        }
                    }
                }
            }
        }
    }
}

/** 条款文档地址：路径含中文，用百分号编码，避免个别浏览器或应用解析失败 */
private const val TERMS_URL =
    "https://github.com/aw1y2z/Sesame-M/blob/main/docs/%E5%90%88%E8%A7%84%E4%B8%8E%E5%85%8D%E8%B4%A3.md"

private fun openWebUrl(activity: MiuixBaseActivity, url: String) {
    try {
        activity.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
    } catch (e: Exception) {
        ToastUtil.show(activity, "无法打开链接")
    }
}