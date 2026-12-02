# H5 抓包探针 — 设计文档

> 只设计，不写代码、不提交、不构建。用户 2026-11-30 10:58（CST）下令：「你加下h5抓包试下」。
> 证据来源：2026-11-30 10:09–10:12 分身（天天3）手动执行冲鸭任务的抓包分析；
> 现有代码：`MiniProgramHook.java`、ApplicationHook.java `installLiteMiniProbe`、
> `PuzzleCaptchaHook.java` `hookH5RiskUrl`；规范：`~/workspace/custom-skills/sesame_task_module/SKILL.md`。
> 抓包里没有的、代码里没验证的，一律标「未知，需实测」，不编造。

## 0. 一句话结论

**MINI 探针看不见 H5 页，盲区在 WebView 层。** 加一个只读 H5 探针：
hook `WebView.setWebViewClient` → 对实际下发的 client 类挂
`shouldInterceptRequest`（只记 URL/方法/头，不动请求与响应），
外加已验证的 `WebView.loadUrl` 兜底记页面 URL。
先做 URL 层，不做响应体拦截；装主进程 **和** `:lite` 两边，因为 H5 页在哪个进程渲染未知。
临时诊断代码，确认后整体移除（与 `:lite` 探针同一处理）。

## 1. 为什么 MINI 探针抓不到：实证

- 「点击3个商品」任务页是 H5 外链（`u.alipay.cn` 短链，`linkType=OPEN_URL`，
  `bizTaskType=denghuoClickType`，需点 3 个商品）——见 `CHONGYA_AUTOTASK_DESIGN.md` §1.1。
  页面里的商品加载走 WebView，不经过小程序请求层。
- 2026-11-30 10:09–10:12 分身抓包：51 条冲鸭请求全成功，`goods/query` 6 次都返回
  9 件商品（首页接口正常），但任务页内一次报名/请求都没出现——H5 流量根本没进 MINI hook。
- 悬浮球同理：首页 `bubble/query` 两个账号、两个时段 6 次全是 `[]`，
  但用户有一次在任务页上看到过球。任务页里的请求这次抓包看不到，
  所以「首页空 ≠ 任务页没球」仍是开放问题，H5 探针是唯一能定论的办法。
- 运动任务（AP14365733「逛一逛走路线-运动气泡」）已证实：报名 10:11:13 → 10:11:52
  状态 2/已发放，余额 46→48（+2），15 秒停留+返回即完成，且无球也照样完成。
  所以 H5 探针的诊断目标只有两个：**商品页为什么刷不出商品**、**任务页到底有没有球请求**。

## 2. 现有探针的结构（改动锚点）

- `:lite` 探针（0.1834，ApplicationHook.java `installLiteMiniProbe`，约 1114 行）：
  只在 `:lite*` 进程里装 `MiniProgramHook`。
- `MiniProgramHook`：hook `AsyncRequestHandler.processAsyncRequest`（请求）
  + `HttpRequestResponseTrigger.onHandleResponse`（响应），小程序 HTTP 专用；
  H5/WebView 流量不走这两个类，所以看不见。
- 开关：复用日志页「抓包记录」`AppConfig.enableDebugLog`，与 RPC/MINI 抓包同一开关，
  不新增任何设置项。

## 3. 设计：新文件 `H5CaptureHook.java`（与 MiniProgramHook 平行）

### 3.1 Layer 1 — `WebView.loadUrl`（已验证的模式，直接复用）

- `PuzzleCaptchaHook.hookH5RiskUrl` 已证明可行：对
  `android.webkit.WebView` 和 `com.alipay.mywebview.sdk.WebView` 两个类挂 `loadUrl`。
- 本探针照抄：before-hook 只记 URL（`H5 loadUrl <url>`），拿到 `u.alipay.cn`
  短链的跳转目标与最终页面 URL。零风险：只读，不改参数。

### 3.2 Layer 2 — `shouldInterceptRequest`（主力，只记 URL/方法/头）

- **不能直接 hook `android.webkit.WebViewClient.shouldInterceptRequest`**：
  支付宝实际用的是 WebViewClient 的子类，基类方法被重写后 hook 不生效。
  正确做法：hook `WebView.setWebViewClient(WebViewClient)`，拿到 client 实例后，
  对 `client.getClass()` 用 `hookAllMethodsByName` 挂它的 `shouldInterceptRequest`
  两个重载（`(WebView, String)` 与 `(WebView, WebResourceRequest)`），
  每类只挂一次（去重集合照抄 `MiniProgramHook.deferredHookedClasses` 的做法）。
- before-hook 只读：记请求 URL、方法（GET/POST）、请求头里与诊断有关的字段；
  **不读响应体、不改返回值、不阻塞**。`shouldInterceptRequest` 跑在 IO 线程，
  日志必须轻：复用 `Log.debug` + `clip(20000)`，与 MINI 同一输出格式
  （`时间/方法/参数/数据`，方法行前缀改为 `H5`，以便与 `MINI` 行区分 grep）。
- 过滤：复用 `MiniProgramHook` 的 `MINI_HOST_BLACKLIST` 与 `MINI_STATIC_SUFFIX`
  （埋点/监控/CDN 与 `.js/.css/.png` 等静态资源不记）；**不要白名单只限 gdbizweb**，
  任务页的商品/球接口可能走别的 H5 域名，未知域名正是要发现的东西。

### 3.3 Layer 3 — 响应体拦截（第一版不做，留作后手）

- 若 Layer 2 只看到请求 URL、仍定不了「商品为什么刷不出」（例如请求发出但回包为空
  或报错），才需要读响应体：`shouldInterceptRequest` 里读 `InputStream`、复制一份、
  用复制的字节重建 `WebResourceResponse` 返回。
- 风险：流一旦读错或重建不对，页面直接白屏/加载失败。所以第一版明确不做，
  等 Layer 2 的结果再由用户决定是否加。

### 3.4 Nebula 旁路风险（本设计最大的未知）

- 支付宝 H5 页走 Nebula/XRiver 容器，不一定经过系统 `WebViewClient`；
  若 0.1835 装上后打开任务页一条 `H5` 日志都没有，即说明 Nebula 有自己的网络层，
   bypass 了 WebViewClient。
- 后手是真机 dex 检索 Nebula 的 H5 网络类再定点 hook（与当初核对 XR 钩点同一路数），
  但类名未知、不能现在编。先行指标：`AlipayMiniMarkHelper` 已证实当前版本里
  `H5HttpUtils` 不存在——Nebula 网络类名需要现查，不能凭旧档案推断。

## 4. 装在哪里：主进程 + `:lite` 两边

- H5 任务页在哪个进程渲染，现有证据定不了：小程序在 `:lite1/2/3`，
  但 Nebula H5 页可能在主进程。两边都装最稳：
  - 主进程：`Application.attach` 里 `MiniProgramHook.install` 旁边加
    `H5CaptureHook.install(classLoader, processName)`；
  - `:lite`：`installLiteMiniProbe` 里 `MiniProgramHook.install` 旁边加同一行。
- 日志带进程名（`MiniProgramHook` 已有 `sProcessName` 做法），事后能分清流量出自哪边。

## 5. 版本与验证

- 下一版号：**0.1835**（当前已装机为 0.1834）。
- 验证步骤（用户手动执行，探针只读记录）：
  1. 装 0.1835，确认「抓包记录」开关开着，重启支付宝；
  2. 打开「点击3个商品」任务页，等商品加载（刷不出也算一次样本），返回；
  3. 再打开一次运动类浏览任务页（对照组：已知能完成，看它有没有球请求）；
  4. 拉日志 grep `H5`：成功标准是看到任务页内的商品/球请求 URL
     （及对应的域名），失败标准是打开页面期间零 `H5` 行（即 §3.4 旁路成立）。
- **待确认（装机前问用户一句）**：上次测试是在分身支付宝 + 分身 mod（天天3，
  user-999）里做的；主 profile 装 0.1835 是否覆盖分身 mod，未验证。
  若不覆盖，需把 0.1835 同样装到分身里再测，否则白跑一轮。

## 6. 边界与清理

- 只读探针：不改请求、不改响应、不自动点商品、不碰账号配置；与 `:lite` 探针一样，
  诊断完成后整体移除，不留常驻代码。
- 日志量：H5 页资源请求多，靠 §3.2 的静态过滤控制；若刷屏，再加域名收敛，
  不动业务逻辑。
