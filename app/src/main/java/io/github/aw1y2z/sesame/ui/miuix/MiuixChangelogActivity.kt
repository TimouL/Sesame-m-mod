package io.github.aw1y2z.sesame.ui.miuix

import android.os.Bundle
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme

/** 更新日志二级页：内置手写列表，不联网（提交信息是开发语言，不适合直接给用户看）。
 * 最新版本在最上。发版时顺手在这里补一条；更早的版本只写从仓库历史核实过的，不编。 */
class MiuixChangelogActivity : MiuixBaseActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setAppContent {
            ChangelogScreen(this)
        }
    }
}

@Composable
private fun ChangelogScreen(activity: MiuixChangelogActivity) {
    Scaffold(
        topBar = {
            LogTopBar(
                title = "更新日志",
                onBack = { activity.finish() }
            )
        },
        containerColor = MiuixTheme.colorScheme.surface
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(horizontal = 16.dp)
                .verticalScroll(rememberScrollState())
                .padding(top = 16.dp, bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            CHANGELOG.forEach { (version, items) ->
                CardColumn {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 12.dp)
                    ) {
                        Text(
                            text = version,
                            fontSize = 17.sp,
                            fontWeight = FontWeight.Bold,
                            color = MiuixTheme.colorScheme.onBackground
                        )
                        items.forEach { item ->
                            Text(
                                text = "• $item",
                                fontSize = 14.sp,
                                color = MiuixTheme.colorScheme.onBackground,
                                modifier = Modifier.padding(top = 6.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}

/** 版本号 + 面向用户的短句。版本号按发版顺序倒序（最新在最上）。 */
private val CHANGELOG: List<Pair<String, List<String>>> = listOf(
    "0.1887" to listOf(
        "农场执行顺序改 XR 式：做一个任务、就地领一个奖励、再做下一个——不再先报完所有任务再统一领奖。每个任务领到后只打一条「完成[标题]+Xg」日志，不再先打上报行、后打领奖行。已完成但未领的任务（上一轮完成、或别处完成）同样就地领。领奖失败时不拉黑（任务还没翻转时失败是预期的，下轮变 FINISHED 再领），核对仍以任务列表为准。汇总计数口径不变。另含 0.1886 的全部内容（厂商上报体去掉 gid、农场静默跳过 ANTFARM_*），装 0.1887 即可"
    ),
    "0.1886" to listOf(
        "厂商上报体去掉 gid：0.1885 的 v3 上报被厂商拒 4007「签名为空或不匹配」，逐项抠 XR GameTask.js 后确认签名公式、versionApp（undefined）、Ba 串化、t（毫秒级）都对得上，唯一体结构差异是 mod 的上报体多了个 gid 字段——XR fn147 造的体只有 version/versionApp/platformType/appid/uid/token/t/message/signature 九个字段，没有 gid；0.1872 按 fn158/fn134/fn160 加 gid 是错的，那些函数是别的厂商的体。gid 只在登录体里（登录要 gid 且能成功），上报体不发。另：庄园任务 ANTFARM_COLLECT_MANURE（收集肥料）漏进农场清单、每轮都因无标题跳过刷屏，农场现在静默跳过 ANTFARM_* 任务（庄园模块另行处理）。t 保持毫秒级不动。0.1885 的全部内容也包含在本版，装 0.1886 即可，不用再装 0.1885"
    ),
    "0.1885" to listOf(
        "厂商上报改走 XR 的厂商适配器：删掉 0.1877 自创的 format 字段——aslk2018 登录走简单体、上报走 v3 签名信封（照 GameTask.js fn144–148），qufang 登录上报都走 v3，其余厂商行为不变；会话建立 + 登录挪进每轮上报循环内（照 XR db），失败后重建会话再登录。修农场挪了个箭上报成功但支付宝不记账的问题。日志查看页：页面开着时新跑的轮次现在也能正常分轮（刷新时重读轮次锚点）。农场本轮汇总现在计入派送/信息流任务、领奖、活动肥料（之前只计主清单）。浏览/派送任务的日志名改读嵌套的 gameItem.gameName，不再打裸任务 id。另查实：炼金页晚间三轮其实都跑了（在 other 日志里），不是没执行，不用修。0.1884 的全部内容也包含在本版，装 0.1885 即可，不用再装 0.1884"
    ),
    "0.1884" to listOf(
        "芭芭农场种子生命周期 + 自动合种（照 XR AntOrchard.js）：树到可兑换时自动收获、收完种新种子、12 级自动换种（30 档→20 档），组队按账号设队长/队员模式——队长建队定向邀请、把队伍 id/邀请码写进 Gitee 私有库，队员从私有库取码接受邀请进队。收获/种下是安全开关，默认都关（XR 本身没有这两个开关，树熟了就收；mod 留开关是为了不自动发货，首轮只记日志）。合种中转的仓库地址、文件路径、Token 在配置页「模块功能」里填。0.1883 的全部内容也包含在本版，装 0.1884 即可，不用再装 0.1883"
    ),
    "0.1883" to listOf(
        "芝麻乐游记游戏组件任务（zmxy_jdrwlb）接上：以前农场遇到这类任务直接跳过，现在按 XR GameTask.js 的 queryGameComponentTask 原样做——从任务链接抠 appId/频道/originalMap，调游戏中心 queryGameComponent 拿组件任务列表，逐个做（厂商上报 + 阶梯/走格子领奖），返回证书数/已领奖数。另拆掉抽抽乐的 doFarmTask 伪申报：第二清单失败报 400000040 时不再替报完成，与 XR 的抽抽乐对齐（拆法与 0.1882 拆乐园同款）。0.1882 的全部内容也包含在本版，装 0.1883 即可，不用再装 0.1882"
    ),
    "0.1882" to listOf(
        "农场任务按 XR 的完整分发重做，路由器手术式移除：0.1870 建的共享完成上报路由器（TaskCompletionRouter）删掉——XR 根本没有路由器，各模块自己分发；农场（AntOrchard）现在自己按 XR AntOrchard.js 的 U 形状分发：TRIGGER 家族/趣头条/时长类/灯火订单按剩余次数循环调 finishTask，金豆 3000 不走 kb（它进通用分支）、TAB3 走 prize.trigger、其余走 handleTask→游戏上报→悬浮球→xlight 四段回落，FINISHED 由领奖扫尾（灯火订单除外）。第二清单（抽抽乐）按 Bb：第三方跳转先回告、再走游戏、游戏类跳过直接报、其余调 finishTaskantorchard（体对齐 XR 抓到的包：无 requestType、无下划线分隔）。乐园先走游戏上报，400000040 时不再 doFarmTask 伪申报。拉表参数对齐 XR（source 轮换、version 20261022.01）。另新增：其他肥料（adTask）、懒加载清单、快递入口、信息流（Ga/Ha/Fa）三入口。格式仍由调用方查游戏表传入，上报器只接受格式参数不决定格式（0.1877 的设计不变）。0.1881 的炼金当轮核对也包含在本版，装 0.1882 即可，不用再装 0.1881"
    ),
    "0.1881" to listOf(
        "炼金页任务当轮核对：XR 的过关类任务一轮内完成（玩个倒水上报后 4.4 秒翻转、森林挪了个箭 24 秒内开宝箱），不跨轮。0.1880 炼金页上报后只记「下轮列表核对」是错的——改成上报后当轮重拉炼金页列表核对，已上报的任务当轮定成败（「已完成#当轮翻转」或「未完成#仍在列表」），与主列表回读校验同款"
    ),
    "0.1880" to listOf(
        "芝麻信用炼金页攒粒任务接执行入口：炼金页 17 个任务（去玩挪了个箭、去玩打个螺丝、玩30秒系列等）以前只同步标题进黑名单候选、从未执行，现在按「芝麻粒|芝麻炼金任务」开关走与主列表同一套 join→反馈→完成流程；游戏类任务上报前先建游戏中心会话（enterGame + 首帧，与农场 0.1879 同款数组体），会话失败不阻断上报。主列表 14 个待完成里 13 个在黑名单里（去玩挪了个箭等），新入口也会跳过它们，测试前需在配置里把这几个游戏任务从黑名单移除"
    ),
    "0.1879" to listOf(
        "农场游戏任务卡点根因修法：挪了个箭厂商上报成功（code=1）但农场一直不记账，是上报前的游戏中心会话（enterGame + 首帧）根本没建立——午夜三轮六次全回“当前网络不可用”（errorNo 3），而 XR 抓到的同款调用全是 success:true。差在请求体：XR 与 mod 内其他调用方都发 [{...}]，只有这里发裸对象 {...}。现在请求体包一层数组，并把会话结果记一行（成功/失败可见）；失败仍不阻断厂商上报。厂商登录/上报体一字不动。下轮看挪了个箭能不能翻转"
    ),
    "0.1878" to listOf(
        "农场游戏任务进度记账修法：上报成功的游戏任务（如挪了个箭）下轮清单里仍是未完成时，不再拉黑，下轮继续上报重试——照 XR 的做法（XR 没有黑名单，游戏任务每轮都报，直到清单翻转）。之前 19:24 轮上报成功（厂商回 code=1）、19:26 轮仍是未完成就被拉黑，是误杀：厂商回传到农场要时间，一轮推迟不够。现在上报成功后只记一行、汇总里计入待定，翻转了才记成功；上报本身失败（登录失败等）仍走原来的拉黑流程"
    ),
    "0.1877" to listOf(
        "修农场游戏上报：aslk2018（gamesapi2）认旧简单体、不认 v3 信封——0.1876 的测试按钮（v3 信封）登录被厂商拒，14:47 的旧简单体登录成功，19:01 脚本测试两次证实。格式改由路由器按表分发：游戏表给每个游戏声明格式（aslk2018=simple，qufang=v3），路由器先按（任务类型，格式）分发，格式未知时跳过、不回落。农场游戏分支（挪了个箭等）现在走 simple 体登录+上报；qufang 仍走 v3，一字不变。测试按钮与脚本桥走同一套分发，成功判据按格式来。另更正热配置/脚本的实际位置：都在 mod 数据目录下的 config/ 子目录（不是 mod 数据目录根），之前写错了"
    ),
    "0.1876" to listOf(
        "脚本测试（学 XR）：功能调试页新增「脚本测试」区，按钮执行下发的 JS 脚本，不用为每个测试编新版。mod 内嵌 QuickJS 引擎，脚本在支付宝进程内跑，通过桥 Sesame 调登录、Mtop、RPC、Xlight、HTTP。hotconfig.json 里加 testButtons 定义按钮（按钮文本 + 脚本文件名），脚本放 mod 数据目录下 config/scripts/ 文件夹，本地推文件，不联网。只在点按钮时跑脚本，生产轮次绝不读脚本、不受影响；附带一个测厂商登录的示例脚本"
    ),
    "0.1875" to listOf(
        "修「测试厂商登录」按钮：0.1874 的按钮直接在界面里调登录，界面进程里取不到授权码，永远报「取不到授权码，跳过」。现在按钮改走受控通道发给支付宝进程内跑（跟取包地址、测 handleTask 链同一个做法），结果写回结果文件，按钮轮询显示；点一下能真正跑通一次登录"
    ),
    "0.1874" to listOf(
        "热配置范围更正：热配置只影响功能调试页里的测试按钮，绝不影响生产页面与生产轮次（0.1873 会改掉生产轮次发出去的包，已改掉；生产一律用编译默认值）。功能调试页新增「功能测试」区：点「测试厂商登录」按热配置对测试游戏跑一次厂商登录（动作是 login_submit 时登录成功后再上报一次），结果显示在按钮下方；只测登录/上报，不跑农场、不碰黑名单。热配置新增 test 段：测哪个游戏、只登录还是登录+上报一次"
    ),
    "0.1873" to listOf(
        "厂商上报热配置：mod 数据目录下的 config/ 文件夹里放一个 hotconfig.json，就能改厂商上报（gamesapi2）的参数，不用重新编译装包；推了新文件下一轮即生效，删掉文件就回到编译默认。能改的：登录 gid 发在哪（顶层/消息里/两处/不发）、登录版本号和 event 地址强制发指定值、上报 gid 发不发、上报签名里版本号空时用 \"undefined\" 还是空串。功能调试页新增「热配置」区，显示当前状态并可重新读取；改了参数的那次上报会在运行日志里记一行"
    ),
    "0.1872" to listOf(
        "农场游戏上报修法：aslk2018 登录/上报补上游戏编号 gid（从游戏表里取，登录外层与消息里都发、上报顶层发；表里没有就不发）。厂商两次登录都明确要求 gid，只省略版本号解决不了；qufang 不变"
    ),
    "0.1871" to listOf(
        "农场游戏上报修法：aslk2018 登录/上报的版本号只取游戏表里的 clientVersion，表里没有就不发（以前默认发 qufang 的版本号，厂商认不出游戏、登录直接被拒）；event 地址同理，表里没有就不发；qufang 不变",
        "黑名单列表修法：黑名单里有、但已知任务列表里没有的任务（如菜鸟），现在也能在黑名单页面里搜到、取消勾选（以前搜不到也去不掉，只能在后台文件里改）",
        "农场每轮汇总修法：没标题的任务不再计入任务数；本轮没进待核对的任务补一条跳过记录并交任务列表核对，不再一直挂在待定里"
    ),
    "0.1870" to listOf(
        "共享完成上报路由器第一步：新建 TaskCompletionRouter（各模块任务列表的统一完成入口，按任务类型分发、不按模块分），农场浏览/跳转任务改走它；行为与原来一字不差（回告成功、失败兜底、拉黑规则全不动），游戏分支下一版再接进路由器。（0.1882 更正：XR 根本没有路由器，路由器已手术式移除，农场改回自己直接分发）"
    ),
    "0.1869" to listOf(
        "农场游戏上报修法：aslk2018 上报改走 XR 的 v3 签名信封（以前无签名的请求厂商收了但不记进度，过关任务总做不成）；通用表上报次数补上除以 every（以前 every 大于 1 的任务会多报）；游戏上报成功后推迟一轮再决定拉不拉黑（防厂商回传慢）；每轮农场结束在农场日志里加一行汇总（任务/成功/拉黑/待定/肥料/抽奖）"
    ),
    "0.1868" to listOf(
        "农场完成上报修法：finishTask 的 source 与 version 对齐 XR 成功请求的值（先在小号上验证）；失败不再调 doFarmTask 冒充成功，跳过记一条农场日志、仍进待核对拉黑",
        "链接里没有 sceneCode 时不再回落到任务字段（以前会误进淘宝生活路）；取 token 时会往嵌套链接里挖，汽水音乐这类藏在深层链接里的 token 也能拿到；小游戏任务改走游戏上报器；每轮重拉一次清单防漏任务；verify 的未完成行同时记到运行日志"
    ),
    "0.1867" to listOf(
        "风控日志补任务归属：以前多模块并发跑时，一个任务收尾会把别的正在跑的任务的归属一起清掉，风控日志里分组/模块/子任务全空、看不出是哪个任务触发的；改成归属按线程隔离（另留全局快照给 UI 线程的异步弹窗兜底），会员任务列表拉取的两处 1009 也显式记上子任务名；只改日志归属，不改任务逻辑、不触发停试"
    ),
    "0.1866" to listOf(
        "农场 handleTask 按 XR 完整分发补齐：取链接补上 taskJumpUrl（顶层 targetUrl → 顶层 taskJumpUrl → taskDisplayConfig.targetUrl → taskDisplayConfig.taskJumpUrl），以前漏读这个字段、浏览任务一次都没走成 handleTask 的问题修好；其余行为不变"
    ),
    "0.1865" to listOf(
        "新图标：桌面启动图标、通知小图标、关于页 logo 换成能量泡泡（三颗交错的绿色能量球，深绿渐变底）"
    ),
    "0.1864" to listOf(
        "农场浏览任务改走 handleTask 链：有链接的任务（美团、快手等）先调 query 取 token 再 notify 回告完成，不再先调 finishTask 伪申报、再拉黑；淘宝生活清单里的走 mtop 淘宝生活上报；失败仍走老路兜底",
        "通知 id 与通道错开：任务通知 99→199、保活通知 1001→1999、奖励通知从 30000 起数，通道改带 .mod 后缀，不再与官方 M、XR 互相顶掉；任务与奖励通知改用 mod 自己的 logo"
    ),
    "0.1863" to listOf(
        "handleTask 调试：美团任务的链接藏在 taskDisplayConfig.targetUrl 里（顶层没有），改从这里读链接再跑淘宝生活上报"
    ),
    "0.1862" to listOf(
        "handleTask 调试加淘宝生活路：美团的 sceneCode 在 XR 淘宝生活清单里，改走 mtop 淘宝生活上报（token/taskType 从链接取，无链接时兜底），再测能不能做成"
    ),
    "0.1861" to listOf(
        "改 release 构建：默认出 release 包（R8 压缩，包从 21.7MB 压到 3.3MB），release 用 debug 签名以便覆盖升级"
    ),
    "0.1859" to listOf(
        "修配对通道：app 与支付宝约定的配对回包名字对不上（少了 .mod），app 永远拿不到令牌，功能调试按钮、手动执行、重启等控制操作都发不出去；改后点按钮可正常下发"
    ),
    "0.1858" to listOf(
        "功能调试新增「测试逛一逛美团」：对美团任务跑 XR 的 handleTask 链（query 取 token → notify 回告完成），验证浏览任务能否不靠伪申报做成，结果记入日志"
    ),
    "0.1857" to listOf(
        "农场新增丰收扩展任务：interaction.create（BABA_FARM_EXPAND_FEEDS）→ finish，每次 1000g、每天 5 次，纯协议不用开页面（开关「丰收扩展」，默认开）"
    ),
    "0.1856" to listOf(
        "配置页模块功能新增「功能调试」入口：点进去可手动测试取游戏包地址（调 queryAppInfoGroup 查 3 款未启动游戏），结果记入日志；为以后批量取 136 个包地址做准备"
    ),
    "0.1855" to listOf(
        "农场新增 1000 肥料任务：SFLBQFDC 家族，每轮最多 50 次、每次 1000g，纯协议不用开页面（开关「1000」，默认开）",
        "1000 任务与 500 任务共用一套 xlight 上报：先拿 playingBizId 再逐卡 finish，失败即停；每轮只打一条汇总日志"
    ),
    "0.1854" to listOf(
        "小游戏上报更像真人玩：上报前先走支付宝进游戏 + 首帧，再报给厂商（失败不阻断）",
        "修这关我很行报不上：登录包体按 XR 的事件体改（不带 authCode），authCode 只在每次提交时新取；成功按 code 0 认",
        "通用表路一次登录多次提交：不用每次提交都重新登录，提交失败清会话重登、跑完剩余次数；提交间隔改 1200ms",
        "小游戏表可自动更新：魔盒新增「小游戏表 | 自动更新快照」开关 + 快照地址，开关开且地址非空时每天最多拉一次新表，校验通过才替换，失败保留旧表",
        "共享入口加 jumpUrl 重载：给跳转链接 + 动作描述就能上报（本版先加入口）"
    ),
    "0.1853" to listOf(
        "游戏中心小游戏过关任务能自动做了：把“通几关”这类任务的进度直接报给游戏厂商（不用真的打开游戏玩），赚现金任务里过关/订单/推图类任务不再跳过",
        "上报器做成各模块共用的能力：芝麻树任务里“去玩打个螺丝”“去玩这关我很行”也能走同一套上报（需另开芝麻树里的开关）",
        "新开关默认都是关的：游戏中心、芝麻树各一个，关时行为与以前完全一致；这类上报比较激进，先在小号上试",
        "注意：个别游戏（如这关我很行）厂商登录目前不稳定，报不上时会记日志跳过，不会硬发"
    ),
    "0.1852" to listOf(
        "修芝麻树任务列表：按真实结构解析（extInfo.taskDetailList.taskDetailList），状态按 taskProcessStatus 认，已领完的不再误判为可领",
        "芝麻树兑换商品改单选：一棵树只换 1 份，点一下选中、再点取消；标题栏显示已选的 1 个商品",
        "芝麻树自动兑换改直连兑换接口（ZHIMA_TREE_PLAY_PRIZE_RECEIVE），树满 8 级、选了商品才换；换成功发通知提醒去卡包兑换并手动购买付款；旧版按任务列表找兑换任务的分支已删",
        "单选字段读旧版多选配置时自动取首个，不会因格式变化丢配置"
    ),
    "0.1851" to listOf(
        "修芝麻树：首页与任务列表改认触发器 success，任务终于能跑起来了（之前一直被拦在门口）",
        "芝麻树自动兑换不再依赖拯救计划开关，一直可见；树满 8 级时才换，一棵树只换 1 份",
        "芝麻树新增兑换商品选择：固定列表带库存标志，有库存排前面；缺货策略三选一；开关开时标题下显示已选商品和策略",
        "芝麻树两个跳转换成直链，分身里点开直接进分身支付宝，不再绕浏览器进主应用",
        "手动执行面板里芝麻信用拆成 8 个子任务，可单独勾选执行",
        "魔盒游戏中心逛一逛任务没 token 时直接跳过，不再白等 15 秒还被服务端拒绝"
    ),
    "0.1850" to listOf(
        "新增芝麻炼金：自动签到、限时补贴、消耗芝麻粒炼金、阶段奖励（XR 6008 + gr 完整接线）",
        "新增芝麻积分宝箱：主页宝箱待领取时自动打开",
        "新增芝麻炼金任务：炼金页任务标题并进芝麻粒任务黑名单候选",
        "金豆夺宝新增芝麻粒换豆剩余下限：剩余不到下限就不换",
        "芝麻分组每项加小字玩法说明，按芝麻粒/芝麻树/芝麻分/芝麻炼金/芝麻积分分块，同块内加分隔线",
        "芝麻分组入口标题改成「芝麻」，半宽卡片不再显示不全",
        "分组页搜索栏改成右上角放大镜，点一下才展开"
    ),
    "0.1849" to listOf(
        "新增「芝麻信用」分组：芝麻粒领取、攒芝麻分进度从会员搬过来",
        "新增芝麻树：自动做任务领奖励，可选自动兑换",
        "新增芝麻粒乐游记：自动游玩领芝麻粒",
        "芝麻信用分组和相关功能行新增跳转图标，点它直达支付宝对应页面"
    ),
    "0.1848" to listOf(
        "新增农场 500 任务：每轮自动拿活动肥料，500g 和 1000g 的卡都领，每轮只汇总一条日志",
        "保活齿轮移到「保活」标题后面，大小和标题文字一致",
        "模块功能卡片统一成标准开关样式",
        "数据统计单账号页标题加上账号昵称",
        "保活卡片新增当前账号一行，点它进对应账号的配置页",
        "基础分组新增跳转图标，点它看当前登录账号的 UID"
    ),
    "0.1847" to listOf(
        "facade 测试改成自动触发：下一轮定时任务时在天天2上自动跑一次，不用手动点（临时测试）"
    ),
    "0.1845" to listOf(
        "临时 facade 手动测试入口：魔盒执行任务面板里选“测试 facade（一次）”触发，仅供验证，不调 finish"
    ),
    "0.1844" to listOf(
        "分组卡片统一高度，内容垂直居中；摘要和标题的行距收紧，卡片更矮一点",
        "入口行开关缩小到和跳转图标一样高，触摸区域不变",
        "跳转图标：查过新村、会员、金豆、神奇物种、绿色金融、AI 这几个分组，暂时没有可用的支付宝入口，这次没补上",
        "「自动处理滑动/拼图验证」「解除登录账号数量限制」从基础搬到配置页模块功能",
        "关于应用里的源码链接改成当前仓库",
        "新增更新日志页"
    ),
    "0.1843" to listOf(
        "分组目录微调：基础不显示轮次摘要",
        "图标和标题一样高、放同一行，标题调大",
        "摘要换行、从图标左边缘起，显示「今日未执行」/「已执行x轮」"
    ),
    "0.1842" to listOf(
        "设置页重构：配置页新增自动切号入口和保活设置入口",
        "分组目录改成两列卡片，带今日轮次；入口行开关改成自定义小开关",
        "目录顶部新增「启用模块」行",
        "搜索可以定位到设置项并高亮",
        "新增风控任务日志"
    ),
    "0.1840" to listOf(
        "新增奖励通知：游戏中心累计任务奖励领取成功会发一条通知",
        "冲鸭每轮结束发一条汇总通知；点通知跳到对应页面"
    ),
    "0.1839" to listOf(
        "冲鸭报名修复：补发 authCode 请求头，报名不再被拒"
    ),
    "0.1836" to listOf(
        "新增冲鸭攒话费自动浏览任务：报名后等一会儿、查状态、核对到账"
    ),
    "0.1832" to listOf(
        "保护分组新增总开关：入口行一个分组开关，关掉后保护和古树都不跑"
    ),
    "0.1830" to listOf(
        "小号模式互斥：开启只收被复活能量时，收球方式和阈值置灰不可点"
    ),
    "0.1829" to listOf(
        "新增小号模式：只收被复活能量；周一 07:00–08:00 森林静默",
        "通知标题改成 smm 大号 / smm 小号"
    ),
    "0.1828" to listOf(
        "保活搬到配置页模块功能区；新增无障碍唤醒和闹钟唤醒"
    ),
    "0.1823" to listOf(
        "分组跳转改成动态解析：农场、海洋点图标时现查现跳"
    ),
    "0.1822" to listOf(
        "游戏中心累计任务奖励自动领取：做满 18/25/30 次领 800/1500/2000 金币"
    )
)
