# 冲鸭攒话费自动任务功能 — 设计文档

> 只设计，不写代码、不提交、不构建。
> 证据来源：2026-11-30 07:42–07:44 用户手动做冲鸭任务的完整抓包
> `~/workspace/phone-logs/2026-11-30/debug.2026-11-30.log`（0.1834 `:lite` 探针抓的，
> 39 条 gdbizweb 记录，请求 + 返回体全有，全部 code 10000 成功）；
> 现有代码：`model/task/magicbox/ChongYaSign.java`、`MagicBox.java`、`MagicBoxRpcCall.java`；
> 规范：`~/workspace/custom-skills/sesame_task_module/SKILL.md`。
> 抓包里没有的，一律标「未知，需再抓」，不编造。

## 0. 一句话结论

**只做浏览类（BROWSER）任务；转化类（TRANSFORMER）全部不做。**
浏览类任务的完成不需要模块发任何「完成」接口——完成是目标页自己的后端上报的，
模块只做「报名 → 打开目标页（或只等）→ 轮询状态 → 核对余额」。
全流程走 gdbizweb HTTP 直连（与签到同源），不走 XRiver RPC，不用 P2E 的
`platformTaskComplete` 那一套。

---

## 1. 抓包实证：接口清单

基地址 `https://gdbizweb.alipay-eco.com`，通用 query `channelSource=self&version=5`。
小程序 appId `2021004113642010`，场景 `sceneId=GDS_99`，任务中心 `taskCenId=AP17266821`。

| # | 方法 | URL | 请求参数 | 返回要点 | 用途 | 状态 |
|---|------|-----|----------|----------|------|------|
| 1 | POST | `/gdbizweb/task/list/query` | `{taskCenId, sceneId}` | `{success, code:"10000", data:[任务…]}` | 拉任务列表 | ✅ 已验证，5 次调用参数完全相同 |
| 2 | POST | `/gdbizweb/task/signup/V2?authCode=…` | `{needSignUp, taskId, taskName, type, taskCenId, sceneId, acType:""}` | `data:{taskRecordId, cpaLinkUrl:""}` | 报名 | ✅ 已验证，3 次全部成功 |
| 3 | POST | `/gdbizweb/task/status/query` | `{taskId, taskRecordId, taskCenId, sceneId}` | `data:{taskStatusVO, userSpotVO:null, userLevelVO:null, bubbleVO:null}` | 查单个任务状态 | ✅ 已验证，7 次 |
| 4 | POST | `/gdbizweb/task/sync` | `{chinfo:"default", taskType:"channel_rewards"}` | `data:true` | 未知（见 1.5） | ⚠️ 只出现 1 次，作用不明 |
| 5 | GET | `/gdbizweb/recharge/query/balance` | 无 | `data:{balance:"117"→"119", expiredTime}` | 充值金余额核对 | ✅ 已验证，3 次 |
| 6 | POST | `/gdbizweb/task/signin/query` | `{channelSource:"self"}` | `data:{signinToday, continuousNum, signinRecords[]}` | 签到状态（已有） | ✅ 签到已实现 |
| 7 | GET | `/gdbizweb/goduck/config` | 无 | `data:{onOff:"OFF", partitionOnOff:"ON", signInOnOff:"ON"}` | 功能开关 | ⚠️ 各开关含义不明 |
| 8 | GET | `/gdbizweb/ui/info?sceneId=GDS_99` | `{sceneId}` | 页面配置（见 1.6） | 页面配置 | ✅ 已验证，4 次 |
| 9 | POST | `/gdbizweb/point/goods/query` | `{channelSource, templateId, pageNum, pageSize, campConsult?, homeRecs:1}` | 商品数组（3 或 8 件） | 商品列表 | ✅ 已验证，6 次 |
| 10 | GET | `/gdbizweb/bubble/query?consult=0` | 无 | `data:[]`（两次都空） | 悬浮球 | ✅ 已验证 |
| 11 | POST | `/gdbizweb/plan/material/query` | `{position, fatigueDatas[], taskCenId?, sceneId?}` | `planInfo/materialInfoList` 或 `planInfo:null` | 兑换物料/疲劳计数 | ⚠️ 与任务无直接关系 |
| 12 | POST | `/gdbizweb/mini/template/subscribe/query/one` | `{templateId}` | 订阅状态 | 模板订阅 | ❌ 不需要 |
| 13 | POST | `/gdbizweb/draw/camp/consult` | `{}` | `data:"1795996069879"`（时间戳字符串） | 抽奖咨询 | ❌ 不需要 |

另外 `spm.iyoudui.com/spm/burydata` 是埋点上报，忽略。

### 1.1 任务列表：字段全集（29 个）

从截断的返回体里用括号匹配抠出的 14 个完整任务对象 + 1 个截断任务（见附录 A），
字段并集：

```
taskId, taskName, taskType, bizTaskType, title, subTitle, buttonText, taskPopupTitle,
needSignUp, prizeId, prizeName, prizeType, fixPrice, prize[],
icon, link, linkType, source, sourceConfig, sceneId, isTop, hotTask,
guideTaskFlag, taskBrowseTime, denghuoClickTime, taskExpands,
fuyaoTaskInfo, lunaSessionId, taskStatus
```

关键发现：

- **`taskStatus` 在列表里恒为 `null`**（5 次拉取、全部任务）。列表不带状态，
  状态只能逐个调 `task/status/query` 查。**P2E/玩赚那种「重拉列表看状态字段」的
  探针模式对冲鸭不适用**（见 §5.3）。
- **做完的任务会从列表里消失**：AP10379341 在 07:42:08/07:42:29/07:43:12 三次
  拉取里都在，07:43:45 和 07:44:13 两次拉取里已不在（它在 07:43:44 被确认完成）。
  列表消失可作完成佐证，但不能作唯一依据（任务也可能因过期/轮换消失）。
- **`taskBrowseTime` 就是服务端下发的停留秒数**（逛一逛 feeds=30、页面有礼=15、
  淘宝闪购果园=5；逛一逛芝麻粒=null）。`denghuoClickTime=3` 只出现在
  「点击3个商品任务」上（bizTaskType=`denghuoClickType`）。
- `prize[]` 是实际奖励明细（`prizeName` 可能滞后：AP10365725 的 `prizeName`
  写「任务奖励—3充值金」，`prize[0].price` 却是 5，`fixPrice` 也是 5；
  以余额核对为准，不以文案为准）。
- `link` 是目标页地址，`linkType` 决定怎么开：`ALIPAY_OPERATION`（render 跳转）、
  `ALIPAY_APPLET`（`alipays://` 小程序内页）、`OPEN_URL`（`u.alipay.cn` 短链）、
  `H5`（直链）、`null`（淘宝 `tbopen://` 外跳）。

### 1.2 报名：`task/signup/V2`

- URL 的 `authCode` 是 query 参数，每次报名都不同（三次报名用了三个不同的 authCode），
  须每次现取（`AuthCodeHelper.getAuthCode(APP_ID)`），不能复用。
- Body 原样照抄抓包：`needSignUp` 取任务的 `needSignUp` 字段，`type` 取 `taskType`
  （`BROWSER`/`TRANSFORMER`），`acType` 为空串，`taskCenId`/`sceneId` 照填。
- **重复报名服务端去重**：AP16388470 报名两次，返回同一个 `taskRecordId`
  （`UT26113006485149300028000009348`），不是两次报名两次记录。
- 响应无奖励字段，报名成功 ≠ 完成。

### 1.3 状态：`task/status/query` 与状态码含义（推断，只各有一个样本，需再验证）

| 样本 | `status` | `sendStatus` | `campaignTaskStatus` | `signUpFlag` | 实际情况 |
|------|----------|--------------|----------------------|--------------|----------|
| AP16388470（网商贷，已报名未完成） | 0 | 0 | `SIGNUP_COMPLETE` | false | 报名后 6 次轮询全是这个值 |
| AP10379341（逛一逛芝麻粒，已完成） | 2 | 3 | null | null | 报名 25 秒后变这个值，余额 +2 |

推断（**待第二样本确认**）：`status` 0=已报名未完成、2=已完成；`sendStatus`
0=未发放、3=奖励已发放（与 `signin/query` 里已到账签到奖励的 `sendStatus:3` 一致）。
`campaignTaskStatus` 只在未完成时有值（`SIGNUP_COMPLETE`），完成后为 null；
其余字段（prizeId/prizeName/price 等）在两次样本里全是 null——奖励信息不在
status 接口里，只能靠余额核对。

### 1.4 完成机制：最关键的结论

**整个抓包里不存在任何「完成/回传/领奖」接口。** 全日志 grep `complete /
finish / browse / report / denghuo / click`，任务写操作只有 `signup/V2`，
其余全是读操作。

两个已报名任务的状态变迁证明完成在目标页一侧：

- AP10379341（BROWSER/WALK）：报名 07:43:19 → 用户跳到芝麻粒应用
  （07:43:20–43 出现 `com.alipay.goldenbean.index / antiep.listTopItemsByScene /
  antiep.itemList / goldenbean.sign / goldenbean.sync` 等 XRiver RPC，
  即目标应用自己的后端调用）→ 07:43:44 状态变 `status=2 / sendStatus=3`，
  07:43:48 余额 117→119（+2，正好等于该任务奖励）。
- AP16388470（TRANSFORMER）：报名 07:42:33 → 用户真实打开网商贷 H5 页
  （07:42:42–54 一串 `mybank.bkloanweb.*` RPC，`loanGroupTaskConsult`
  返回 `canReceive:true`，状态 `CAN_RECEIVE`）→ 6 次轮询（到 07:44:13）
  全部仍是 `SIGNUP_COMPLETE`，**真实访问了页面也没完成**——因为转化任务的
  完成条件是真实转化（看额度结果/升级），不是浏览。

所以：**浏览类任务由目标页/目标应用自己的后端上报访问行为，再同步到冲鸭任务
系统；冲鸭小程序一侧只轮询状态。模块要做的就是复现「报名 → 打开目标页 →
停留 → 轮询」这个链条。** 「只报名、不开页面、干等」能不能完成，目前无证据，
必须做实验（见 §7）。

### 1.5 `task/sync` 是干什么的

只在会话开始 07:42:08 出现一次，参数 `{chinfo:"default", taskType:"channel_rewards"}`，
返回 `data:true`。推测是服务端同步渠道奖励类任务状态（CPA 任务的
`taskExpands.outTaskSyncConfig {chinfo, taskType}` 与此同源：外部渠道完成的任务
靠这个同步回来）。**不是逐任务的完成调用**，第一版不需要调它；若后续发现
BROWSER 任务完成不同步，可实验性地在轮询前补一次。

### 1.6 `ui/info` 与 `taskCenId` / `sceneId` 的来源

- `ui/info` 返回页面配置：`taskPageSizeSwitch:true`、`taskPageSizeThreshold:3`
  （任务墙 UI 分页，与接口无关）、`taskBubbleShowCount:2`、`guideTaskSwitch:true`、
  `bizRewardPoint:3`、`scenarioUiTemplateVo`（首页任务墙）、`openUrlHttpsWhiteList`
 （白名单含 `u.alipay.cn`、`market.m.taobao.com` 等——点击3个商品的短链在白名单内）。
  **返回里没有 `taskCenId`**。
- `sceneId=GDS_99`：`ui/info` 的请求参数和响应里都有，任务对象里也有，
  应是冲鸭任务中心的固定场景 id。
- `taskCenId=AP17266821`：出现在 `task/list/query`、`signup/V2`、`status/query`、
  `plan/material/query`（indexPage 那次）的参数里，**没有任何一个返回体里出现它**。
  它只能来自小程序包内配置或入口跳转参数。第一版按常量写死（加注释标明来源未确认），
  并验证它是否逐日变化（若变，必须找到来源）。

### 1.7 其它接口与任务无关，结论

- `point/goods/query`：商品接口 6 次全返回非空（3 件或 8 件），与任务完成无关，
  不需要。
- `bubble/query`：两次都返回 `[]`，与任务完成无关，不需要。
- `plan/material/query`：兑换物料 + 疲劳计数（`fatigueCount`），与任务完成无关，
  不需要（以后做自动兑换再说）。
- `goduck/config`：`onOff:"OFF"` 含义不明（哪个功能 OFF？），`signInOnOff:"ON"`。
  任务功能是否受它控制未知——若 `onOff` 指任务总开关，OFF 时任务接口可能直接拒绝；
  但本次会话任务接口全通，所以至少当天它不拦任务。记为未知点。
- `draw/camp/consult`、`mini/template/subscribe/query/one`：与任务无关。

---

## 2. 范围建议

### 2.1 做：浏览类（BROWSER），5 个可见任务分三档

| 任务 | bizTaskType | taskBrowseTime | 目标 | 档位 |
|------|-------------|----------------|------|------|
| 逛一逛芝麻粒-换量 AP10379341 | WALK | null（样本里约 25 秒完成） | 站内应用（金豆 appId 2060090000394098） | **第一版**：已实证可完成 |
| 逛一逛 feeds AP12365734 | WALK | 30 | 站内页（冲鸭自己 `packShop/pages/feeds/index`） | **第一版**：站内、无外跳 |
| 逛一逛淘宝闪购果园-换量 AP17365816 | WALK | 5 | 站内 render 跳转（饿了么果园 H5） | **第一版**：站内、停留短 |
| 逛一逛页面有礼 AP18382368 | WALK | 15 | `tbopen://` 跳淘宝 H5 | 第二版：外跳后回不来，停留计时不可靠，需单独处理 |
| 点击3个商品任务 AP10365725 | denghuoClickType | —（`denghuoClickTime=3`） | `u.alipay.cn` 短链商品页 | 第二版：要真点 3 个商品，不是纯停留，机制未知，需单独抓包 |

第一版只做 WALK + 站内目标（前 3 个）。「逛一逛芝麻粒」是唯一有完整
「报名→访问→完成→到账」实证链条的任务，先做它。

### 2.2 不做：转化类（TRANSFORMER），10 个可见任务逐类说明

| 任务 | 为什么不做 |
|------|-----------|
| 下载&登录-蚂蚁阿福-7元（300充值金，奖最大） | 要下载另一个 App 并登录，是真实拉新行为，无法代做；代做等于虚假安装 |
| 转化-网商贷-查看你的网商贷额度-30元 | 贷款产品页；实证：真实访问页面 35 秒以上仍未完成，完成条件未知（可能要看额度结果或升级操作）；金融类，风险高 |
| 转化-健康险-添加 400万/30000元门诊/600万医疗保障 ×3 | 要添加保险保障，涉及保险投保/同意，真实履约行为 |
| CPA任务-交通银行开卡 / 平安银行开卡（各 200 元） | 要真实办银行卡 + 身份验证；且带 `outTaskSyncConfig`，完成由银行侧回传，模块无法伪造 |
| 开通小荷包家庭账户 | 要开通家庭账户，真实金融账户操作 |
| 手机数码回收估价 | 要提交真机估价，真实行为 |
| 出行神卡-新人卡开卡 | 要 0.01 元真实购买公交地铁卡，真实支付 |

**共性**：TRANSFORMER 的完成条件都是目标业务的真实转化，模块没有、也不应有
代做的手段；且 07:42 的实证表明即使真实访问页面也不完成，硬做只会空转。
这些任务在代码里明确跳过（记一条当日日志，不拉黑、不重试），与 P2E 的
SWITCH_APP_TASK 处理方式一致。

---

## 3. 完整流程设计

### 3.1 总流程（每轮一次，跟在签到后面）

```
会话建立（复用签到会话，见 §4）
  → 拉任务列表 task/list/query
  → 过滤：只要 BROWSER；TRANSFORMER 记跳过；未知 taskType 记日志跳过（不拉黑）
  → 对每个 BROWSER 任务（按列表顺序）：
      报名 task/signup/V2（取 taskRecordId）
      → 执行：打开目标页（实验 A/B 见 §3.3）+ 停留 taskBrowseTime（null 则 25 秒）
      → 确认：轮询 task/status/query（每 10 秒，最多 6 次≈60 秒）
          status=2 且 sendStatus=3 → 完成
          仍是 SIGNUP_COMPLETE → 本轮记未完成（policy 当日只试一次）
      → 奖励核对：轮询到完成时，调 recharge/query/balance 看余额增量
  → 列表样本存档（仿 P2E 的 dumpTaskListSample，每日一份）
```

状态机（按 `task/status/query` 的返回值）：

```
未报名 --signup/V2--> SIGNUP_COMPLETE(status 0)
  --目标页访问 + 停留--> status 2 / sendStatus 3（完成，到账）
  --轮询 60 秒仍 SIGNUP_COMPLETE--> 本轮放弃，次日再试
```

注意：没有「领奖」接口——奖励随完成自动到账（余额 +2 实证）。`TaskAttemptPolicy`
的 Award 回调传 null（与玩赚的「完成即到账」同构）。

### 3.2 拉任务列表

- 接口：`POST /gdbizweb/task/list/query?channelSource=self&version=5`，
  body `{"taskCenId":"AP17266821","sceneId":"GDS_99"}`。
- 签名头：与签到 POST 同款（userId + authorization + timestamp + nonce + sign，
  见 `ChongYaSign.signHeaders`）。列表接口是否强制验签未知——签到 POST 验签，
  列表大概率同网关同策略，先按签名发；若返回验签失败再实验不签名。
- 响应解析：`data[]` 是任务数组；`taskStatus` 全 null，忽略；按 `taskType` 分派。
- **列表截断问题**：本次抓包的返回体在日志里截断在 20000 字符（是抓包 hook 的
  记录上限，不是接口分页），只看到前 15 个任务，全量未知。`ui/info` 的
  `taskPageSizeSwitch/threshold=3` 是 UI 分页开关，接口本身不带分页参数。
  实现时：列表 JSON 由模块直接拿全量（不受日志截断影响），但**设计上必须容忍
  「列表长度未知、任务每日轮换」**——不要写死任务 id，不要假设任务数量；
  黑名单按标题（与 P2E/玩赚一致）。
- `taskCenId`/`sceneId` 按常量写，来源见 §1.6（需验证是否逐日变化）。

### 3.3 执行：打开目标页——本设计最大的决策点

**实验 A（先做，零打扰）**：只报名 + 等待（`taskBrowseTime` 或 25 秒）+ 轮询，
不开页面。若状态翻为 2/3，说明服务端只认报名 + 时间，皆大欢喜，全程无 UI。

**实验 B（A 失败才做）**：报名后用宿主 context 打开目标页：

```java
context.startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(link))
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
```

先例：`ApplicationHook.resolveJumpLink`（0.1823 动态跳转）就是这么开链接的，
宿主 context 在主进程可用。`link` 取任务对象的 `link` 字段原值：

- `ALIPAY_OPERATION` 的 `link` 是 `render.alipay.com/p/s/i?scheme=alipays%3A…`
  包裹的 scheme，ACTION_VIEW 能解析（支付宝自己的 scheme 路由）。
- `ALIPAY_APPLET` 的 `link` 就是 `alipays://platformapi/startapp?appId=…&page=…`。
- `OPEN_URL` / `H5` 是 https 直链，ACTION_VIEW 走系统/支付宝 H5。
- `tbopen://` 会跳出支付宝到淘宝——第一版排除（见 §2.1）。

**B 的代价，必须向用户说清**：

1. 前台跳转会顶掉用户正在用的界面——只能在用户不用手机的时段跑
   （或只在用户手动点「执行」时跑，不进自动轮次）。
2. 模块无法知道页面何时加载完、用户有没有停留——停留计时从 startActivity
   起算，是近似值；用户中途切走页面，访问可能不计数。
3. 跳到站外应用（淘宝/饿了么）后回不来，计时与回程都不可控——所以第一版
   只开站内目标。

推荐顺序：**先上实验 A 跑一轮（小号），A 失败再上实验 B；B 也只在手动执行
或深夜轮次里开页面。** 不要一上来就默认开页面。

### 3.4 完成确认

探针（`TaskAttemptPolicy.Probe`）定义为：

```
probe(key):
  taskRecordId = 当轮报名时存下的记录 id（key = "chongya::<taskId>"，记录 id 放 Status 或轮内 Map）
  resp = task/status/query(taskId, taskRecordId)
  解析失败 → UNKNOWN（不判定）
  status==2 && sendStatus==3 → FINISHED
  campaignTaskStatus=="SIGNUP_COMPLETE" → TODO
  其它 → UNKNOWN（不误判）
```

备选佐证：重拉任务列表，任务已消失 → 可视为完成（与玩赚的 GONE 探针同构；
但消失也可能因轮换，所以只作佐证，不作主判据）。

Attempt 返回值映射（`TaskAttemptPolicy.Outcome`）：

- 报名/状态接口明确拒绝（`success:false`，如 CAPTCHA_BLOCK 类风控码）→ `UNABLE`
  （policy 当日不再试；记 resultCode 到日志）。
- 网络失败/超时 → `RETRY`（policy 有限重试）。
- 轮询 60 秒仍未完成 → `DONE` 还是 `RETRY`？——**返回 `RETRY` 但不应当日无限试**：
  policy 的 RETRY 当日最多 3 次（以 `TaskAttemptPolicy` 注释为准），超过则停；
  更稳妥的是返回 `UNABLE`（当日只试一次，次日再试），因为「访问了也没完成」
  大概率不是临时故障。推荐：轮询超时 → `UNABLE` + 日志写明「已报名未完成，
  次日再试」。
- 报名成功且轮询到完成 → `DONE`（policy 随后探针复核，复核用同一 status 接口）。

### 3.5 奖励核对

- 任务完成时（status 2/sendStatus 3），调一次 `GET /gdbizweb/recharge/query/balance`
  （无参数），与本轮开始时的余额比较，增量记入日志
  （`Log.magicBox("魔盒🦆冲鸭任务[标题]#获得[X充值金]")`）。
- 余额是充值金（memberPoint），不是现金；`expiredTime` 是过期时间，不用管。
- 不做 `MagicBoxP2eStats` 式的日统计表——冲鸭奖励直接进余额，第一版只记日志；
  若以后要统计，再仿 P2E 加一张 `MagicBoxChongyaStats`（不急）。

---

## 4. 代码结构（按 sesame_task_module skill）

### 4.1 不新增 ModelTask，不改 ModelOrder

冲鸭已是魔盒业务（`MagicBox` 已注册），自动任务作为魔盒内的新功能块，
与签到并列。新增：

| 文件 | 内容 |
|------|------|
| `model/task/magicbox/ChongYaHttp.java`（新） | 从 `ChongYaSign` 抽出的共享 HTTP 会话层（见 4.2） |
| `model/task/magicbox/ChongYaTask.java`（新） | 任务流程：拉列表 → 报名 → 执行 → 轮询 → 核对（静态方法，仿 `p2eDoViewTasks` 结构） |
| `model/task/magicbox/MagicBox.java`（改） | 加 3 个字段 + 1 个 ExecUnit + run() 里调度 |
| `entity/AlipayChongyaTaskList.java`（新） | 黑名单选项来源（仿 `AlipayWanzhuanTaskList`） |
| `util/idMap/ChongyaTaskListMap.java`（新） | 当日任务标题收集表（仿 `WanzhuanTaskListMap`） |
| `ui/miuix/MiuixGroupFieldsActivity.kt`（改） | `MAGICBOX_SUBPAGES` 的 chongya 项：fieldCodes 加 `chongyaTask/AutoChongyaTaskList/ChongyaTaskList`，unitKeys 加 `chongyaTask`；子页副标题改「签到 · 浏览任务」 |

### 4.2 与 ChongYaSign 的关系：共用会话层，签到不动

`ChongYaSign` 现在是自包含的（authCode→getToken→query/key→签名 POST）。
抽出共享层 `ChongYaHttp`：

```java
// 会话（每轮建一次，token/key 不跨轮复用，与客户端行为一致）
class Session { String uid, token, key, authCode; }
static Session newSession();          // getAuthCode → /goduck/getToken → /gdbizweb/query/key
static JSONObject get(Session, path); // 签名 GET（bubble/balance 这类）
static JSONObject post(Session, path, JSONObject body); // 签名 POST + COMMON_QUERY
static JSONObject postUnsigned(path, body);             // 若实验证明列表不用签名
```

- `ChongYaSign.checkAndSignIn` 改为调 `ChongYaHttp`（行为不变，只换底座），
  签到逻辑、日志、Status 标记全不动。
- `ChongYaTask` 只调 `ChongYaHttp`，不碰 `AuthCodeHelper`/`HttpURLConnection`。
- `getToken` 的响应里 `data.token` + `data.userId`；`query/key` 的响应 `data` 可能是
  对象 `{"key":…}` 也可能是裸字符串（签到代码已处理两种形态，原样复用）。
- 签名算法原样复用：`sign = md5("timestamp="+ts+"&nonce="+nonce+"&"+key)`，
  头五件套 userId/authorization/timestamp/nonce/sign，UA 原样复用
  （`NebulaSDK/1.8.100112 Nebula AliApp(AP/<支付宝版本>) AlipayClient/<版本>`）。

### 4.3 配置字段（`MagicBox.getFields()`）

```java
chongyaTask = new BooleanModelField("chongyaTask", "冲鸭攒话费 | 浏览任务", false);
AutoChongyaTaskList = new BooleanModelField("AutoChongyaTaskList", "冲鸭攒话费 | 自动黑名单", true)
        .setDependsOn("chongyaTask");
ChongyaTaskList = new SelectModelField("ChongyaTaskList", "冲鸭攒话费 | 黑名单列表",
        new LinkedHashSet<>(), AlipayChongyaTaskList::getList)
        .setDependsOn("AutoChongyaTaskList");
```

字段 id 全仓唯一（`chongyaTask` / `AutoChongyaTaskList` / `ChongyaTaskList`
与现有字段无冲突，已 grep 核对：`chongya` 只出现在 `ChongYaSign.java`、
`MagicBox.java` 的 `chongyaSignIn` 上）。

### 4.4 执行单元与调度

```java
// getExecUnits() 加：
units.add(new ExecUnit("chongyaTask", "冲鸭攒话费任务", "冲鸭攒话费小程序：浏览任务报名与完成"));
// run() 里签到后面加：
if (chongyaTask.getValue() && ExecContext.isSelected("chongyaTask")) {
    ChongYaTask.doTasks(ExecContext.isForce(), AutoChongyaTaskList.getValue());
}
```

### 4.5 子任务类型（按 skill 的五型分类）

- **服务端任务列表型（主）**：拉列表 → 逐条分派 → `TaskAttemptPolicy.handle`
  （key 前缀 `chongya::` + taskId，site 的 listField=`"ChongyaTaskList"`，
  logPrefix=`"冲鸭任务"`，bizKey=`taskType`，probe=`ChongYaTask::probeChongyaTask`）。
  Award 传 null（完成即到账，无领奖接口）。
- **每日一次型（辅）**：任务列表样本存档（仿 `dumpTaskListSample`，每日一份
  `chongya_tasklist_sample.json`）+ 黑名单标题同步（仿 `syncWanzhuanTaskListMap`，
  `Status.hasFlagToday("chongyaTaskListMapSynced")`）。
- TRANSFORMER 跳过记一条当日汇总日志（仿玩赚的 `wanzhuanSkipSummary`），
  不拉黑、不重试。

### 4.6 日志（`Log.magicBox`，与签到同前缀）

- `魔盒🦆冲鸭任务[标题]#已报名`
- `魔盒🦆冲鸭任务[标题]#已完成，获得[X充值金]`（余额核对后）
- `魔盒🦆冲鸭任务[标题]#已报名未完成，次日再试`
- `魔盒🦆冲鸭任务[标题]#报名被拒（<resultCode>），今日跳过`
- `魔盒🦆冲鸭任务🧾本日N个转化任务（下载/开卡/保险等）已跳过`
- 异常一律 `Log.err(TAG, "xxx err:", t)`，单任务失败不拖垮整轮（skill 铁律）。

---

## 5. 与 P2E 浏览任务的对照（不要生搬）

| 维度 | P2E（游戏中心赚现金） | 冲鸭（本设计） |
|------|----------------------|----------------|
| 通道 | XRiver RPC（`ApplicationHook.requestString`） | gdbizweb HTTP 直连（`HttpURLConnection`，签到同款） |
| 列表 | `p2eQueryTaskList`，`taskStatus` 字段齐全 | `task/list/query`，`taskStatus` 恒 null，状态要另查 |
| 报名 | `platformTaskSignUp`（taskToken） | `task/signup/V2`（authCode 在 URL 里，每次现取） |
| 完成 | **有明确完成接口** `platformTaskComplete`（报名同构参数） | **无完成接口**；完成靠目标页后端上报，模块只轮询 |
| 领奖 | `gameP2eTaskReceive`，`receiveSuccess` | 无领奖接口，完成即到账 |
| 探针 | 重拉列表看 `taskStatus==COMPLETED` | `task/status/query`（status 2/sendStatus 3）；列表消失作佐证 |
| 停留 | `floatingBall.timeSeconds`（悬浮球计时） | `taskBrowseTime`（服务端下发，无则 25 秒经验值） |
| 任务轮换 | 列表字段稳定 | 列表截断导致全量未知；任务每日轮换，按标题拉黑 |

**P2E 能复用的只有流程骨架**（列表型 + TaskAttemptPolicy + 当日只试一次 +
黑名单 + 样本存档），**完成路径必须按冲鸭的实证重写**。

---

## 6. 风险与未知点清单

| # | 未知/风险 | 现状 | 如何消除 |
|---|-----------|------|----------|
| 1 | **只报名不开页面能不能完成**（核心未知） | 唯一完成的样本（芝麻粒）用户真实访问了目标页；无反例 | 实验 A：小号跑一轮只报名+等待+轮询，看状态翻不翻 |
| 2 | 状态码含义（status 2/sendStatus 3） | 各只有一个样本 | 实验 A/B 各完成一单后对照；再攒两个样本即确认 |
| 3 | `taskCenId` 来源与是否逐日变化 | 无任何返回体含它；本次 5 次调用全是 AP17266821 | 连抓两天对比；若变，抓小程序启动参数/入口 URL |
| 4 | 列表接口是否强制验签 | 未知 | 先按签名发；若 30001/验签失败，试不签名 |
| 5 | `task/sync` 的作用 | 只出现一次，`{chinfo:"default", taskType:"channel_rewards"}` → true | 暂不调；若 BROWSER 任务完成不同步，再实验 |
| 6 | `goduck/config` 的 `onOff:"OFF"` 指什么 | 含义不明；当天任务接口全通 | 观察它是否变化；若任务突然全拒，先查它 |
| 7 | 风控：裸调报名/状态会不会被拦 | 本次 39 条全成功；但玩赚同日 10 次 `CAPTCHA_BLOCK` 是前车之鉴——风控按业务分，冲鸭今天干净不代表明天干净 | 报名被拒 → UNABLE 当日停试 + 记 resultCode；小号先跑；轮询间隔放宽到 10 秒（客户端页内轮询是 2 秒，模块没必要跟那么紧） |
| 8 | 开页面顶掉用户界面 | ACTION_VIEW 前台跳转 | 实验 B 只在手动执行或深夜轮次；第一版默认只做实验 A |
| 9 | 外跳目标（tbopen:// 淘宝）回不来 | 07:42 会话没做这类任务 | 第一版排除；第二版再议（可能要用户手动回支付宝） |
| 10 | 「点击3个商品」要真点 3 个商品 | 只有 `denghuoClickTime=3` 一个字段，无点击上报接口样本 | 单独抓一次该任务：点商品时看有没有点击上报请求 |
| 11 | 列表全量未知（日志截断 20000 字符） | 只看到前 15 个任务 | 模块直接拿全量 JSON 不受影响；但设计上不假设任务数；另：探针若改 hook 上限需另案处理（不属于本功能） |
| 12 | 任务每日轮换，taskId 是否稳定 | 未知 | 按标题拉黑（不按 id）；key 用 taskId + 当日标记 |
| 13 | 目标页加载失败/白名单 | `ui/info` 有 `openUrlHttpsWhiteList`；`u.alipay.cn` 在列 | 开页面失败记日志跳过，不重试 |
| 14 | TRANSFORMER 代做的合规风险 | 见 §2.2 | 全部跳过，不留后门 |

---

## 7. 推荐：第一版做到什么程度

**第一版（v1）只做三件事**：

1. `ChongYaHttp` 会话层抽取（签到改底座，行为不变）+ `ChongYaTask.doTasks`：
   拉列表 → 只做 WALK + 站内目标的 BROWSER 任务 → 报名 → **实验 A
   （只等不打开）** → 轮询确认 → 余额核对。
2. 字段 + 执行单元 + 冲鸭子页 + 黑名单（§4.3–4.5），日志按 §4.6。
3. 小号试跑一轮，看日志再定实验 B 要不要做。

**明确不做**：TRANSFORMER（全部跳过）、「点击3个商品」（第二版）、
`tbopen://` 外跳任务（第二版）、自动兑换（不在本功能内）、
`task/sync` 调用（暂不调）。

**上线顺序**：小号跑实验 A 一轮 → 看「逛一逛芝麻粒」能否只报名就完成 →
能则 v1 完成；不能则上实验 B（开页面）再跑一轮 → 再定。

## 8. 需要用户配合抓的包（按优先级）

1. **最高优：点一次「点击3个商品任务」**（AP10365725，抓包开着）：看点商品时
   有没有点击上报请求（`denghuo` 相关）、商品页用哪个 goods/query 参数
   （`campConsult=0` 那次返回 3 件是否就是这个任务的商品）。
2. **实验 A 的验证**：小号上跑一轮只报名不开页面的版本，看芝麻粒任务状态
   翻不翻（决定实验 B 做不做）。
3. **第二样本**：再完成一单 BROWSER 任务（任意），确认 status 2/sendStatus 3
   的含义（目前各只有一个样本）。
4. **连抓两天任务列表**：确认 `taskCenId` 是否逐日变化、任务 id 是否轮换。
5. （可选）点一次网商贷任务并在额度页多停留 1 分钟，看状态是否翻出
   SIGNUP_COMPLETE——确认转化任务到底要什么条件（只为彻底排除，不为做它）。

---

## 附录 A：本次可见的 15 个任务（07:42–07:44，列表截断，只看到前 15 个）

### BROWSER（5 个）

| taskId | 任务名 | bizTaskType | taskBrowseTime | denghuoClickTime | linkType | 奖励 |
|--------|--------|-------------|----------------|------------------|----------|------|
| AP10365725 | 点击3个商品任务 | denghuoClickType | — | 3 | OPEN_URL | 3充值金（prize[] 写 5） |
| AP10379341 | 逛一逛芝麻粒-换量 | WALK | null | — | ALIPAY_OPERATION | 2充值金 ✅ 已实证完成 |
| AP12365734 | 逛一逛feeds | WALK | 30 | — | ALIPAY_APPLET | 1充值金 |
| AP18382368 | 逛一逛页面有礼 | WALK | 15 | — | null（tbopen） | 2充值金 |
| AP17365816 | 逛一逛淘宝闪购果园-换量 | WALK | 5 | — | ALIPAY_OPERATION | 2充值金 |

### TRANSFORMER（10 个，全部跳过，理由见 §2.2）

| taskId | 任务名 | 奖励 |
|--------|--------|------|
| AP15379678 | 下载&登录-蚂蚁阿福-7元 | 300充值金 |
| AP16388470 | 转化-网商贷-查看你的网商贷额度-30元 | 1充值金（副标题：完成得8元话费） |
| AP18384126 | 开通小荷包家庭账户&冲鸭攒话费&0.8元-3元话费红包 | 40充值金 |
| AP13386439 | 手机数码回收估价换充值金&冲鸭攒话费&0.3元 | 1充值金 |
| AP18387610 | 转化-健康险-添加400万健康保障-6元 | 1充值金 |
| AP13387839 | 转化-健康险-添加30000元门诊保障-6元 | 1充值金 |
| AP17387738 | 转化-健康险-添加600万医疗保障-6元 | 1充值金 |
| AP19382075 | CPA任务-交通银行开卡-200元 | 1充值金 + 150元话费红包 |
| AP16386843 | 出行神卡-新人卡开卡&冲鸭攒话费&1元 | 40充值金 |
| AP15382303 | CPA任务-平安银行开卡-200元 | 1充值金 + 150元话费红包 |

（注：14 个完整对象 = 4 BROWSER + 10 TRANSFORMER；第 15 个截断对象
AP17365816 是 BROWSER。可见合计 15 个任务 = 5 BROWSER + 10 TRANSFORMER。）

## 附录 B：本次会话时间线（07:42:08–07:44:13，全部 code 10000）

```
07:42:08 会话开始：bubble/query[]、goods/query、goduck/config、ui/info、
         draw/camp/consult、task/sync、plan/material/query、signin/query、
         task/list/query（5 次拉取中第 1 次）
07:42:12 ui/info、balance=117
07:42:13 bubble/query[]（第 2 次）
07:42:29 task/list/query（第 2 次）、balance=117
07:42:33 报名 AP16388470（网商贷）→ taskRecordId ...09348
07:42:37 ui/info
07:42:42-54 用户在网商贷页（mybank.bkloanweb.* RPC，loanGroupTaskConsult canReceive=true）
07:43:08 goods/query、status AP16388470 → SIGNUP_COMPLETE
07:43:10 status AP16388470 → SIGNUP_COMPLETE
07:43:12 status AP16388470 → SIGNUP_COMPLETE；task/list/query（第 3 次）
07:43:19 报名 AP10379341（芝麻粒）→ taskRecordId ...02007
07:43:20-43 用户在芝麻粒应用（goldenbean.* RPC：index/listTopItems/itemList/sign/sync）
07:43:44 status AP10379341 → status 2 / sendStatus 3；goods/query
07:43:45 task/list/query（第 4 次，AP10379341 已消失）
07:43:46 ui/info
07:43:48 balance=119（+2，到账）
07:43:54 再次报名 AP16388470 → 同一 taskRecordId（服务端去重）
07:44:09 goods/query、status AP16388470 → SIGNUP_COMPLETE
07:44:11 status AP16388470 → SIGNUP_COMPLETE
07:44:13 status AP16388470 → SIGNUP_COMPLETE；task/list/query（第 5 次）
```

## 附录 C：抓包原文关键片段（供实现时核对）

- 报名请求：`POST /gdbizweb/task/signup/V2?channelSource=self&version=5&authCode=<现取>`
  body：`{"needSignUp":true,"taskId":"AP10379341","taskName":"逛一逛芝麻粒-换量","type":"BROWSER","taskCenId":"AP17266821","sceneId":"GDS_99","acType":""}`
  响应：`{"success":true,"code":"10000","msg":"成功","data":{"taskRecordId":"UT26113007431929100028000002007","cpaLinkUrl":""}}`
- 状态请求：`POST /gdbizweb/task/status/query?channelSource=self&version=5`
  body：`{"taskId":"AP10379341","taskRecordId":"UT26113007431929100028000002007","taskCenId":"AP17266821","sceneId":"GDS_99"}`
- 列表请求：`POST /gdbizweb/task/list/query?channelSource=self&version=5`
  body：`{"taskCenId":"AP17266821","sceneId":"GDS_99"}`
- 余额：`GET /gdbizweb/recharge/query/balance?channelSource=self&version=5`
  → `{"balance":"119","toExpiredPoint":null,"expiredTime":"2026-11-30T15:59:59.999+00:00"}`
- 完成态 status 响应 data：`{"taskStatusVO":{"taskId":"AP10379341","sendStatus":3,"status":2,"campaignTaskStatus":null,"prizeId":null,"prizeName":null,"price":null,"prizeType":null,"prizeMerchantName":null,"prizeIcon":null,"prizeDisplayName":null,"extPrizeHintText":null,"extButtonRedirectUrl":null,"signUpFlag":null,"todayTaskCount":null,"needFinishTaskCount":null,"triggerGfFinish":null,"taskStatusVOS":null,"prizeExpireTime":null,"taskRecordId":null},"userSpotVO":null,"userLevelVO":null,"bubbleVO":null}`
