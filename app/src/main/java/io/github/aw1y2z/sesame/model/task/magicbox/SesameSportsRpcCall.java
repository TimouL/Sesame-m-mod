package io.github.aw1y2z.sesame.model.task.magicbox;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import io.github.aw1y2z.sesame.hook.ApplicationHook;
import io.github.aw1y2z.sesame.mtop.bridge.MtopCaller;
import io.github.aw1y2z.sesame.util.Log;
import io.github.aw1y2z.sesame.util.StringUtil;

/**
 * 体育游乐记（alisports「dog」活动，appId=2018073060792690）MTOP 接口封装。
 * <p>原样移植自 F（Sesame-F）{@code model/task/sesameSports/SesameSportsRpcCall.java}，
 * 任务自动完成（preDone/done）部分取自 Lovesky 1.5.38（与 F 全量 diff 过，只差这两接口与
 * TaskItem 的 subHead/browseTime/autoCompletable）。传输层改走 mod 的 {@code MtopCaller}
 *（乐游记同款，已实测跑通），日志按框架分工（专项结果/运行过程/异常诊断）。
 *
 * <p>参数模板全部对齐真机抓包（F 注释）：
 * <ul>
 *   <li>接口前缀是 {@code mtop.alisports.play.dog.common.*}（上一轮芝麻粒游乐记是
 *       {@code mtop.alisports.play.sesamedog.*}，两者不同，但授权方式一致）；</li>
 *   <li>请求头必须带 {@code alty_ext=version=2} 与 {@code alty_sso_token=<sso token>}；</li>
 *   <li>{@code forward} / {@code refreshPoints} 需要 {@code needWua=true}（wua/asac 由宿主安全 SDK 生成）；</li>
 *   <li>抓包实测这些接口的 data 里**没有** accessToken 字段，鉴权只靠请求头——不要照搬芝麻狗；</li>
 *   <li>接口版本统一 1.0（授权类接口 2.0）。</li>
 * </ul>
 */
public class SesameSportsRpcCall {

    private SesameSportsRpcCall() {
    }

    private static final String TAG = "SesameSportsRpcCall";
    private static final String VERSION = "1.0";

    /** 抓包实测渠道号（请求 extendData.chn）。 */
    public static final String CHN = "alipay.zfbsy.gg";
    /** 抓包实测活动任务中心 id（getTaskModuleInfo 参数）。 */
    public static final String TASK_ACTIVITY_ID = "13278";

    public static final String API_PAGEROUTE = "mtop.alisports.play.common.pageroute";
    public static final String API_PLAY_STATE = "mtop.alisports.play.dog.common.obtainPlayState";
    public static final String API_INDEX = "mtop.alisports.play.dog.common.index";
    public static final String API_FORWARD = "mtop.alisports.play.dog.common.forward";
    public static final String API_REFRESH_POINTS = "mtop.alisports.play.dog.common.refreshPoints";
    public static final String API_LIST_RECORD = "mtop.alisports.play.dog.common.listplayingrecord";
    public static final String API_CHANGE_RECORD = "mtop.alisports.play.dog.common.changeplayingrecord";
    public static final String API_QUERY_AWARD = "mtop.alisports.play.dog.common.queryAward";
    public static final String API_CHOOSE_AWARD = "mtop.alisports.play.dog.common.chooseAwardPlay";
    public static final String API_TASK_MODULE = "mtop.alisports.messi.taskcenter.getTaskModuleInfo";
    /** 任务开始上报：浏览类任务先报 preDone，停留够 browseTime 后再报 done（Lovesky 1.5.38）。 */
    public static final String API_TASK_PRE_DONE = "mtop.alisports.messi.taskcenter.preDone";
    /** 任务完成上报：请求体只有 taskId（Lovesky 1.5.38）。 */
    public static final String API_TASK_DONE = "mtop.alisports.activity.taskcenter.done";

    /** 商品广告列表（2026-12-21 实包）：ITEM_CLICK_TASK 要点的数据来源，无需加载 H5 页面。 */
    public static final String API_GOODS_ADS = "mtop.alisports.club.goodsad.getAds";
    /** 商品点击上报（2026-12-21 实包）：纯主动调即可推进 hasClickItemNum，无需页面。 */
    public static final String API_GOODS_CLICK = "mtop.alisports.club.goodsad.report.click";

    /**
     * 任务奖励（体力/卡币）领取接口。
     *
     * <p>2026-10-21 真机抓包实测（F 注释，点活动页「领取」那一刻）：
     * <ul>
     *   <li>接口名 {@code mtop.alisports.messi.taskcenter.grant}；</li>
     *   <li>请求体只有 {@code {"taskId":"37477"}} —— 没有 taskActivityId，也没有 pitId；</li>
     *   <li>{@code needWua=true}；ret={@code SUCCESS::调用成功}；</li>
     *   <li>返回 {@code data.grantResult.pointNum / kabiNum}（例：300 体力 + 2 卡币；连续任务按档发，
     *       单档 300/500/… 与任务卡上显示的 subAddInfo 总和不是一个数）；</li>
     *   <li>领奖后任务中心该任务 status 由 {@code 1}（已完成待领取）变为 {@code 2}（已领取），
     *       receiveCount=1、leftReceiveCount=0。</li>
     * </ul>
     */
    public static final String API_CLAIM_TASK = "mtop.alisports.messi.taskcenter.grant";
    /** 每日签到领体力（2026-12-15 抓包：extendData={"chn":""}，重复调不重复发）。 */
    public static final String API_SIGN = "mtop.alisports.play.dog.common.sign";
    /** 挖矿页签到（空请求体）：服务端回写把体力任务 MINING_PLAY 翻成待领取，不是任务中心判完成。 */
    public static final String API_MINING_SIGN = "mtop.alisports.play.mining.sign";
    /** 开蚌页签到（空请求体）：同挖矿，回写体力任务 CLAM_PLAY。 */
    public static final String API_CLAM_SIGN = "mtop.alisports.play.clam.sign";
    /** 登录里程碑格子（activityId=signActivityId）：读今日未领格子与 periodId/signCount。 */
    public static final String API_GET_SIGN_PITS = "mtop.alisports.messi.sign.getUserSignPits";
    /** 登录里程碑领取：签到即领奖，回包 grantStatus=DONE + signBenefit.title 实发，没有独立 grant。 */
    public static final String API_MILESTONE_SIGN = "mtop.alisports.messi.sign.sign";
    /** 回首页结算（fromChannel=alipay.zfbsy.gg）：preDone 登记后调它才发体力，回包 taskRewardInfo 是结算表。 */
    public static final String API_MINI_APP_INDEX_VISIT = "mtop.alisports.activity.quest.quest.miniAppIndexVisit";
    /** 前进答题事件提交（answerKey + eventRecordKey，回 answerSuccess/awardPoints）。 */
    public static final String API_EVENT_ANSWER = "mtop.alisports.play.dog.event.answer";
    /** 刮刮乐状态（bizCode=DOG；canScratch/canReceiveReward + scratchLeftTime 秒倒计时）。 */
    public static final String API_SCRATCH_INDEX = "mtop.alisports.play.scratch.index";
    /** 帮遛好友列表/限额/本人邀请码（bizCode=DOG）。 */
    public static final String API_FRIEND_LIST = "mtop.alisports.play.share.friendlistinfo";
    /** 帮遛预览（bizCode=DOG + 对方 shareCode，回 points）。 */
    public static final String API_ASSIST_POP = "mtop.alisports.play.share.assistpopinfo";
    /** 确认帮遛（同预览参数）。 */
    public static final String API_ASSIST_FRIEND = "mtop.alisports.play.share.assistfriend";
    /** 奖励余额查询（分，data.result；版本 1.0，头 x-sso-token）。 */
    public static final String API_BALANCE = "mtop.alisports.trade.balance.person.getUserBanlance";
    /** 奖励余额提现到支付宝余额（totalFee 分，每天限 1 笔；版本 2.0）。 */
    public static final String API_WITHDRAW = "mtop.alisports.trade.balance.person.banlanceWithdraw";

    /** 需要 token 的调用。 */
    public interface TokenCall {
        Result run(String token);
    }

    // ═══════════════════════════ 结果对象 ═══════════════════════════

    /**
     * 一次 MTOP 调用的结果（业务 + 排障信息）。
     * <p>mod 的 {@code MtopCaller} 只回原始响应字符串，这里按 F 的 {@code MtopSender.Result}
     * 语义包一层：ok 看回包是否含 {@code SUCCESS::}（{@code HandleTaskCall} 同款判定），
     * {@code body()} 照 F 的规则解 {@code data}。
     */
    public static final class Result {

        public final boolean ok;
        public final String api;
        public final String retCode;
        public final String retMsg;
        public final String retText;
        public final JSONObject data;
        public final String failReason;
        public final String note;
        /** 本次调用耗时（毫秒），诊断材料用；-1 未知。 */
        public long elapsedMs = -1L;
        /** 第几次尝试（token 作废重试后为 2），诊断材料用。 */
        public int attempt = 1;

        Result(boolean ok, String api, String retCode, String retMsg, String retText, JSONObject data,
               String failReason, String note) {
            this.ok = ok;
            this.api = api;
            this.retCode = retCode == null ? "" : retCode;
            this.retMsg = retMsg == null ? "" : retMsg;
            this.retText = retText == null ? "" : retText;
            this.data = data;
            this.failReason = failReason == null ? "" : failReason;
            this.note = note == null ? "" : note;
        }

        /** 业务数据体：兼容 data 为字符串（未走 originaljson）时再解一层。 */
        public JSONObject body() {
            if (data == null) {
                return null;
            }
            Object inner = data.opt("data");
            if (inner instanceof JSONObject) {
                return (JSONObject) inner;
            }
            if (inner instanceof String) {
                String s = ((String) inner).trim();
                if (s.startsWith("{")) {
                    try {
                        return new JSONObject(s);
                    } catch (Throwable ignore) {
                    }
                }
            }
            return data;
        }

        /**
         * 当日上限。前端认的是 DAILY_FORWARD_LIMIT，体育抓包里一次没见过、无实包；
         * 旧判断认通用 DAILY_LIMIT 子串（芝麻粒游乐记带过来的），能命中它但也会
         * 误伤别的上限。两个都认，第一次撞到由调用方把原始返回进诊断显形真码。
         * 处理口径在调用方：只停这座城，绝不标走完。
         */
        public boolean isDailyLimit() {
            String s = retText + " " + failReason;
            return s.contains("DAILY_FORWARD_LIMIT") || s.contains("DAILY_LIMIT");
        }

        /** 这座城已经不能走了（前端码，无实包；NON_PLAYING_NODE_REJECT_FROWARD 的拼写就是这样）。 */
        public boolean isPlayingClosed() {
            String s = retText + " " + failReason;
            return s.contains("PLAYING_CLOSED") || s.contains("NON_PLAYING_NODE_REJECT_FROWARD");
        }

        /** 活动积分/余额不足（前进被拒，再刷也无意义）。 */
        public boolean isPointsNotEnough() {
            String s = (retText + " " + retCode + " " + failReason).toUpperCase(Locale.ROOT);
            return s.contains("USER_POINT_INSUFFICIENT") || s.contains("INSUFFICIENT") || s.contains("NOT_ENOUGH") || s.contains("NOTENOUGH")
                    || s.contains("POINTS_LIMIT") || s.contains("BALANCE_LIMIT")
                    || s.contains("积分不足") || s.contains("余额不足");
        }

        /** 鉴权失效（需要刷 token 后重试）。 */
        public boolean isAuthExpired() {
            String s = (retText + " " + retCode + " " + failReason).toUpperCase(Locale.ROOT);
            return s.contains("TOKEN") || s.contains("NOT_LOGIN") || s.contains("SESSION_EXPIRED")
                    || s.contains("AUTH_EXPIRED") || s.contains("INVALID_SESSION");
        }

        public String brief() {
            if (ok) {
                return "OK";
            }
            return StringUtil.isEmpty(failReason) ? "失败" : failReason;
        }

        @Override
        public String toString() {
            return api + " " + brief();
        }
    }

    /** 经 MtopCaller 调一次 mtop，包成 Result。version 如 1.0；headersJson 可为 null。 */
    public static Result send(String apiName, String version, String dataText, boolean needWua,
                              String headersJson) {
        long startAt = System.currentTimeMillis();
        String resp = MtopCaller.call(ApplicationHook.getClassLoader(), apiName, dataText,
                headersJson, false, needWua, 15000, version);
        Result r = toResult(apiName, resp);
        r.elapsedMs = Math.max(0L, System.currentTimeMillis() - startAt);
        return r;
    }

    private static Result toResult(String api, String resp) {
        if (resp == null || resp.isEmpty()) {
            return new Result(false, api, "", "", "", null, "无响应", "");
        }
        boolean ok = resp.contains("SUCCESS::");
        JSONObject data = null;
        String retText = "";
        String retCode = "";
        String retMsg = "";
        try {
            JSONObject jo = new JSONObject(resp);
            data = jo;
            JSONArray ret = jo.optJSONArray("ret");
            if (ret != null && ret.length() > 0) {
                retText = ret.optString(0, "");
            } else {
                retText = jo.optString("ret", "");
            }
            int sep = retText.indexOf("::");
            if (sep >= 0) {
                retCode = retText.substring(0, sep);
                retMsg = retText.substring(sep + 2);
            } else {
                retCode = retText;
            }
        } catch (Throwable t) {
            // 解析失败时仍按字符串判定 ok，failReason 记原文片段
            retText = resp.length() > 200 ? resp.substring(0, 200) : resp;
        }
        return new Result(ok, api, retCode, retMsg, retText, data, ok ? "" : retText, "");
    }

    // ═══════════════════════════ 链路接口 ═══════════════════════════

    /** 进入活动页（判定 routeRedirectType，兼作活动可用性探测）。 */
    public static Result pageroute() {
        try {
            JSONObject extra = new JSONObject();
            extra.put("chn", CHN);
            extra.put("version", VERSION);
            extra.put("entranceFlag", true);
            JSONObject data = new JSONObject();
            data.put("extraData", extra.toString());
            // 抓包里 pageroute 也带 alty_ext/alty_sso_token；拿不到 token 也不阻断（该接口本身不校验）
            String token = SportsAuth.peekToken();
            return send(API_PAGEROUTE, VERSION, data.toString(), false,
                    StringUtil.isEmpty(token) ? null : SportsAuth.ssoHeaders(token));
        } catch (Throwable t) {
            Log.err(TAG, "pageroute err:", t);
            return null;
        }
    }

    /**
     * 活动状态：返回 PLAYING 才能前进（体育游乐记特有前置）。
     * 抓包：data 直接是字符串 {@code "PLAYING"}。
     */
    public static Result playState() {
        // 必须真取 token，不能只 peek 缓存：分档是每轮和设置页刷新第一步，
        // token 过期/没缓存时不带头调它，状态读不到整轮就停了（第三批自审抓到）。
        // 取 token 是授权接口，不建档；建档的只有 index。
        return withToken(new TokenCall() {
            @Override
            public Result run(String token) {
                try {
                    return send(API_PLAY_STATE, VERSION, "{}", false, SportsAuth.ssoHeaders(token));
                } catch (Throwable t) {
                    Log.err(TAG, "playState err:", t);
                    return null;
                }
            }
        });
    }

    /** 活动首页：当前城市/记录/节点状态，体力余额（points）与单次消耗（singleConsumePoints）。 */
    public static Result index() {
        return withToken(new TokenCall() {
            @Override
            public Result run(String token) {
                try {
                    JSONObject extend = new JSONObject();
                    extend.put("exposureNum", 0);
                    extend.put("chn", CHN);
                    extend.put("dogVersion", "3.0");
                    JSONObject data = new JSONObject();
                    data.put("extendData", extend.toString());
                    return send(API_INDEX, VERSION, data.toString(), false, SportsAuth.ssoHeaders(token));
                } catch (Throwable t) {
                    Log.err(TAG, "index err:", t);
                    return null;
                }
            }
        });
    }

    /**
     * 刷新/结算体力（抓包实测的「领体力」入口：活动页点体力条会打这个接口）。
     * needWua=true；返回平铺的 {@code points}（结算后余额）与 {@code singleConsumePoints}，
     * 没有 index 那层 userPointsInfo（2026-12-20 实包，旧解析只认嵌套一直读不到）。
     */
    public static Result refreshPoints() {
        return withToken(new TokenCall() {
            @Override
            public Result run(String token) {
                try {
                    return send(API_REFRESH_POINTS, VERSION, "{}", true, SportsAuth.ssoHeaders(token));
                } catch (Throwable t) {
                    Log.err(TAG, "refreshPoints err:", t);
                    return null;
                }
            }
        });
    }

    /** 前进一次（消耗 singleConsumePoints 体力，涨站点进度）。 */
    public static Result forward(final String playingKey) {
        return withToken(new TokenCall() {
            @Override
            public Result run(String token) {
                try {
                    JSONObject extend = new JSONObject();
                    extend.put("chn", CHN);
                    extend.put("dogVersion", "3.1");
                    extend.put("exposureNum", JSONObject.NULL);
                    JSONObject data = new JSONObject();
                    data.put("extendData", extend.toString());
                    data.put("playingKey", playingKey == null ? "" : playingKey);
                    return send(API_FORWARD, VERSION, data.toString(), true, SportsAuth.ssoHeaders(token));
                } catch (Throwable t) {
                    Log.err(TAG, "forward err:", t);
                    return null;
                }
            }
        });
    }

    /** 我参与过的城市游玩记录（含 progress / usedPoints / siteConfig）。 */
    public static Result listRecords() {
        return withToken(new TokenCall() {
            @Override
            public Result run(String token) {
                try {
                    return send(API_LIST_RECORD, VERSION, "{}", false, SportsAuth.ssoHeaders(token));
                } catch (Throwable t) {
                    Log.err(TAG, "listRecords err:", t);
                    return null;
                }
            }
        });
    }

    /** 切换当前游玩记录（城市），参数名是 playingRecordId（抓包为数值型）。 */
    public static Result changeRecord(final String playingRecordId) {
        return withToken(new TokenCall() {
            @Override
            public Result run(String token) {
                try {
                    JSONObject data = new JSONObject();
                    data.put("playingRecordId", recordIdValue(playingRecordId));
                    return send(API_CHANGE_RECORD, VERSION, data.toString(), false, SportsAuth.ssoHeaders(token));
                } catch (Throwable t) {
                    Log.err(TAG, "changeRecord err:", t);
                    return null;
                }
            }
        });
    }

    /** 可领奖城市列表（切换城市前的选奖页）：cityList 全部可选城 + currentCity 那座的奖品。 */
    public static Result queryAward() {
        return queryAward(null);
    }

    /**
     * 带 cityKey 查指定城市的奖品。
     * <p>未证实：cityKey 只有前端代码（fetchAwardsList 传 {cityKey: cityId}），没实包——
     * 12-15 手动开五城走的是开一座、列表自然变下一座，没跳着选过。缺的证据就是一次
     * 带 cityKey 的只读回包，第二批设置页刷新先在正常号上验。调用方必须核对回包
     * currentCity/奖品 cityId 是不是要的那座，对不上按失败处理并把原始返回进诊断，
     * 不许拿错城的奖品开城，也不许静默空列表。
     * <p>pageSize=20 却回来 24/25 件，服务端不按它截，前端也没翻页调用，原样保留。
     */
    public static Result queryAward(final String cityKey) {
        return withToken(new TokenCall() {
            @Override
            public Result run(String token) {
                try {
                    JSONObject extend = new JSONObject();
                    extend.put("channelSource", "multiPlaying");
                    JSONObject data = new JSONObject();
                    data.put("extendData", extend.toString());
                    data.put("pageSize", 20);
                    if (!StringUtil.isEmpty(cityKey)) {
                        data.put("cityKey", cityKey);
                    }
                    return send(API_QUERY_AWARD, VERSION, data.toString(), false, SportsAuth.ssoHeaders(token));
                } catch (Throwable t) {
                    Log.err(TAG, "queryAward err:", t);
                    return null;
                }
            }
        });
    }

    /** 选定某城市的奖励（切城市流程里的最后一步）。 */
    public static Result chooseAwardPlay(final String awardKey) {
        return withToken(new TokenCall() {
            @Override
            public Result run(String token) {
                try {
                    JSONObject extend = new JSONObject();
                    // 2026-12-15 抓包：选目标奖励开新城的 chn 为空串，不是渠道常量
                    extend.put("chn", "");
                    JSONObject data = new JSONObject();
                    data.put("awardKey", awardKey == null ? "" : awardKey);
                    data.put("extendData", extend.toString());
                    return send(API_CHOOSE_AWARD, VERSION, data.toString(), false, SportsAuth.ssoHeaders(token));
                } catch (Throwable t) {
                    Log.err(TAG, "chooseAwardPlay err:", t);
                    return null;
                }
            }
        });
    }

    /** 活动任务中心：任务清单与完成/领取状态（奖励体力 DOG_POINT）。 */
    public static Result taskModuleInfo() {
        return taskModuleInfo(TASK_ACTIVITY_ID);
    }

    public static Result taskModuleInfo(final String activityId) {
        return taskModuleInfo(activityId, null);
    }

    /** 外部浏览结算：刷新列表时带 backwardTaskId 才翻状态（2026-12-20 实包）。 */
    public static Result taskModuleInfo(final String activityId, final String backwardTaskId) {
        return withToken(new TokenCall() {
            @Override
            public Result run(String token) {
                try {
                    JSONObject data = new JSONObject();
                    data.put("taskActivityId", activityId == null ? "" : activityId);
                    if (!StringUtil.isEmpty(backwardTaskId)) {
                        JSONObject extend = new JSONObject();
                        extend.put("backwardTaskId", backwardTaskId);
                        data.put("extendParams", extend.toString());
                    }
                    return send(API_TASK_MODULE, VERSION, data.toString(), false, SportsAuth.ssoHeaders(token));
                } catch (Throwable t) {
                    Log.err(TAG, "taskModuleInfo err:", t);
                    return null;
                }
            }
        });
    }

    /**
     * 上报「开始做任务」。浏览类任务必须与 {@link #doneTask(String)} 配对，
     * 两次调用间隔要达到任务要求的浏览秒数（Lovesky 1.5.38）。
     */
    public static Result preDoneTask(final String taskId) {
        return preDoneTask(taskId, CHN);
    }

    /** preDone 带 extendParams（抓包：签到弹窗任务 chn 为空，任务中心/事件任务 chn=渠道常量）。 */
    public static Result preDoneTask(final String taskId, final String chn) {
        return withToken(new TokenCall() {
            @Override
            public Result run(String token) {
                try {
                    JSONObject extend = new JSONObject();
                    extend.put("chn", chn == null ? "" : chn);
                    extend.put("dis-point", StringUtil.isEmpty(chn) ? "" : "a21bke.alipay_zfbsy_gg.0.0");
                    JSONObject data = new JSONObject();
                    data.put("extendParams", extend.toString());
                    data.put("taskId", taskId == null ? "" : taskId);
                    return send(API_TASK_PRE_DONE, VERSION, data.toString(), true, SportsAuth.ssoHeaders(token));
                } catch (Throwable t) {
                    Log.err(TAG, "preDoneTask err:", t);
                    return null;
                }
            }
        });
    }

    /**
     * 商品广告列表（2026-12-21 实包）。ITEM_CLICK_TASK 要点的数据来源，
     * 纯 Mtop 主动调、无需 token/WUA、无需加载淘宝/支付宝 H5 页面。
     * 必需参数：moduleId/pageNo/pageSize/spm（缺 spm 或 pageSize 会被服务端拒）。
     * 返回的每条商品要连 reportExt 一起用——report.click 的 9 个埋点字段全从它透传。
     */
    public static Result goodsAds(final int pageNo, final int pageSize) {
        try {
            JSONObject data = new JSONObject();
            data.put("apiVersion", "1.0");
            data.put("deviceOs", "android");
            data.put("moduleId", 505);
            data.put("pageNo", pageNo);
            data.put("pageSize", pageSize);
            data.put("spm", "a21i0.47045326");
            data.put("tabId", "");
            return send(API_GOODS_ADS, VERSION, data.toString(), false, null);
        } catch (Throwable t) {
            Log.err(TAG, "goodsAds err:", t);
            return null;
        }
    }

    /**
     * 一条商品广告 + 它所在回包的公共埋点上下文。
     * 逐商品的 9 字段来自 item.reportExt；moduleId/tabId/module_id/tab_id/nowTime
     * 来自 getAds 回包 data 层——这些不写死，跟着服务端的回包走。
     */
    public static final class ItemAd {
        public final String strItemId;
        public final String reportExtJson;
        public final String moduleId;
        public final String tabId;
        public final String moduleIdText;
        public final String tabIdText;
        public final long nowTime;

        ItemAd(String strItemId, String reportExtJson, String moduleId, String tabId,
               String moduleIdText, String tabIdText, long nowTime) {
            this.strItemId = strItemId;
            this.reportExtJson = reportExtJson;
            this.moduleId = moduleId;
            this.tabId = tabId;
            this.moduleIdText = moduleIdText;
            this.tabIdText = tabIdText;
            this.nowTime = nowTime;
        }
    }

    /** 从 goodsAds 回包解析商品列表；只留有 strItemId 的条目。公共字段一次取好挂每条上。 */
    public static List<ItemAd> parseGoodsAds(Result result) {
        List<ItemAd> list = new ArrayList<>();
        if (result == null || !result.ok) {
            return list;
        }
        JSONObject body = result.body();
        JSONArray items = body == null ? null : body.optJSONArray("goodsAdItems");
        if (items == null) {
            return list;
        }
        String moduleId = StringUtil.isEmpty(body.optString("moduleId"))
                ? "505" : body.optString("moduleId");
        String tabId = "";
        JSONArray tabList = body.optJSONArray("tabList");
        if (tabList != null && tabList.length() > 0) {
            JSONObject firstTab = tabList.optJSONObject(0);
            if (firstTab != null) {
                tabId = firstTab.optString("tabId");
            }
        }
        String moduleIdText = "M_" + moduleId;
        String tabIdText = StringUtil.isEmpty(tabId) ? "" : "T_" + tabId;
        JSONObject dataReportExt = body.optJSONObject("reportExt");
        if (dataReportExt != null) {
            if (!StringUtil.isEmpty(dataReportExt.optString("module_id"))) {
                moduleIdText = dataReportExt.optString("module_id");
            }
            if (!StringUtil.isEmpty(dataReportExt.optString("tab_id"))) {
                tabIdText = dataReportExt.optString("tab_id");
            }
        }
        long nowTime = System.currentTimeMillis();
        try {
            String nt = body.optString("nowTime");
            if (!StringUtil.isEmpty(nt)) {
                nowTime = Long.parseLong(nt);
            }
        } catch (Throwable ignore) {
        }
        for (int i = 0; i < items.length(); i++) {
            JSONObject item = items.optJSONObject(i);
            if (item == null) {
                continue;
            }
            String id = item.optString("strItemId");
            if (StringUtil.isEmpty(id)) {
                continue;
            }
            JSONObject re = item.optJSONObject("reportExt");
            list.add(new ItemAd(id, re == null ? "{}" : re.toString(),
                    moduleId, tabId, moduleIdText, tabIdText, nowTime));
        }
        return list;
    }

    /**
     * 商品点击上报（2026-12-21 实包验证：纯主动调、cna 传空串、
     * sig 用 getAds 的 reportExt 原值，服务端回 SUCCESS 且 hasClickItemNum 从 0
     * 翻到 1、cartClickedItems 记下该 id）。
     * moduleId/tabId/module_id/tab_id/nowTime 全部跟着 getAds 回包走，不写死。
     * 剩下 version/spmId/spm前缀/type/cna/taskType 是 report.click 自身的固定埋点协议，
     * getAds 不回、H5 也不从 getAds 传，只能按协议常量填。needWua=false、无需 token。
     */
    public static Result reportItemClick(final ItemAd ad, final String taskId) {
        try {
            JSONObject re = StringUtil.isEmpty(ad.reportExtJson)
                    ? new JSONObject() : new JSONObject(ad.reportExtJson);
            JSONObject ext = new JSONObject();
            ext.put("catid", re.optString("catid"));
            ext.put("p_dp", re.optString("p_dp"));
            ext.put("p_ir", re.optString("p_ir"));
            ext.put("p_mp", re.optString("p_mp"));
            ext.put("p_tp", re.optString("p_tp"));
            ext.put("p_up", re.optString("p_up"));
            ext.put("pict", re.optString("pict"));
            ext.put("pid", re.optString("pid"));
            ext.put("sig", re.optString("sig"));
            ext.put("module_id", ad.moduleIdText);
            ext.put("tab_id", ad.tabIdText);
            ext.put("version", "0.1.23");
            ext.put("req_session_id", ad.nowTime);
            ext.put("tab_session_id", ad.nowTime);
            ext.put("taskId", taskId == null ? "" : taskId);
            ext.put("taskType", "ITEM_CLICK_TASK");
            ext.put("kw_input_type", "");
            ext.put("keyword", "");
            ext.put("auto_clk_hide", true);
            ext.put("type", "CPS");
            ext.put("cna", "");
            ext.put("spm", "a21i0.28763914.tasklist." + (taskId == null ? "" : taskId));
            JSONObject data = new JSONObject();
            data.put("ext", ext);
            data.put("moduleId", toInt(ad.moduleId, 505));
            data.put("spmId", "a21i0.47045326.goods-fall.0");
            data.put("strItemId", ad.strItemId);
            data.put("tabId", ad.tabId);
            return send(API_GOODS_CLICK, VERSION, data.toString(), false, null);
        } catch (Throwable t) {
            Log.err(TAG, "reportItemClick err:", t);
            return null;
        }
    }

    /** 上报「任务完成」（Lovesky 1.5.38）。 */
    public static Result doneTask(final String taskId) {
        return taskStateCall(API_TASK_DONE, taskId);
    }

    private static Result taskStateCall(final String api, final String taskId) {
        return withToken(new TokenCall() {
            @Override
            public Result run(String token) {
                try {
                    JSONObject data = new JSONObject();
                    data.put("taskId", taskId == null ? "" : taskId);
                    return send(api, VERSION, data.toString(), true, SportsAuth.ssoHeaders(token));
                } catch (Throwable t) {
                    Log.err(TAG, "taskStateCall err: " + api, t);
                    return null;
                }
            }
        });
    }

    /**
     * 领取某个已完成任务的奖励。抓包实测：请求体只有 taskId，且必须带 wua 签名。
     * token 失效时会自动作废缓存重试一次。
     */
    public static Result claimTaskReward(final String taskId) {
        return withToken(new TokenCall() {
            @Override
            public Result run(String token) {
                try {
                    JSONObject data = new JSONObject();
                    data.put("taskId", taskId == null ? "" : taskId);
                    return send(API_CLAIM_TASK, VERSION, data.toString(), true, SportsAuth.ssoHeaders(token));
                } catch (Throwable t) {
                    Log.err(TAG, "claimTaskReward err:", t);
                    return null;
                }
            }
        });
    }

    /** 每日签到领体力；响应含 signStatus/taskDTO（首页弹窗任务）/todayTotalPoints。 */
    public static Result sign() {
        return withToken(new TokenCall() {
            @Override
            public Result run(String token) {
                try {
                    JSONObject extend = new JSONObject();
                    extend.put("chn", "");
                    JSONObject data = new JSONObject();
                    data.put("extendData", extend.toString());
                    return send(API_SIGN, VERSION, data.toString(), false, SportsAuth.ssoHeaders(token));
                } catch (Throwable t) {
                    Log.err(TAG, "sign err:", t);
                    return null;
                }
            }
        });
    }

    /**
     * 挖矿页签到：空请求体，服务端回写把 MINING_PLAY 任务翻成待领取。
     * needWua=false 照脚本桥实测（裸调即可 SUCCESS），与上面的每日 sign 一致。
     */
    public static Result miningSign() {
        return playSign(API_MINING_SIGN);
    }

    /** 开蚌页签到：同挖矿，回写 CLAM_PLAY 任务。 */
    public static Result clamSign() {
        return playSign(API_CLAM_SIGN);
    }

    private static Result playSign(final String api) {
        return withToken(new TokenCall() {
            @Override
            public Result run(String token) {
                try {
                    return send(api, VERSION, "{}", false, SportsAuth.ssoHeaders(token));
                } catch (Throwable t) {
                    Log.err(TAG, api + " err:", t);
                    return null;
                }
            }
        });
    }

    /** 登录里程碑格子：读 signActivityId 下的 periodId、signCount 和今日未领格子。 */
    public static Result getUserSignPits(final String activityId) {
        return withToken(new TokenCall() {
            @Override
            public Result run(String token) {
                try {
                    JSONObject data = new JSONObject();
                    data.put("activityId", activityId);
                    return send(API_GET_SIGN_PITS, VERSION, data.toString(), false, SportsAuth.ssoHeaders(token));
                } catch (Throwable t) {
                    Log.err(TAG, "getUserSignPits err:", t);
                    return null;
                }
            }
        });
    }

    /** 登录里程碑领取：activityId/periodId 用数字，签到即领奖，无独立 grant。 */
    public static Result milestoneSign(final String activityId, final int periodId) {
        return withToken(new TokenCall() {
            @Override
            public Result run(String token) {
                try {
                    JSONObject data = new JSONObject();
                    data.put("activityId", toInt(activityId, 0));
                    data.put("periodId", periodId);
                    return send(API_MILESTONE_SIGN, VERSION, data.toString(), false, SportsAuth.ssoHeaders(token));
                } catch (Throwable t) {
                    Log.err(TAG, "milestoneSign err:", t);
                    return null;
                }
            }
        });
    }

    public static Result miniAppIndexVisit() {
        return withToken(new TokenCall() {
            @Override
            public Result run(String token) {
                try {
                    JSONObject extend = new JSONObject();
                    extend.put("fromChannel", "alipay.zfbsy.gg");
                    JSONObject data = new JSONObject();
                    data.put("extendParams", extend.toString());
                    return send(API_MINI_APP_INDEX_VISIT, VERSION, data.toString(), false, SportsAuth.ssoHeaders(token));
                } catch (Throwable t) {
                    Log.err(TAG, "miniAppIndexVisit err:", t);
                    return null;
                }
            }
        });
    }

    /** 前进答题事件提交。 */
    public static Result eventAnswer(final String answerKey, final String eventRecordKey) {
        return withToken(new TokenCall() {
            @Override
            public Result run(String token) {
                try {
                    JSONObject data = new JSONObject();
                    data.put("answerKey", answerKey == null ? "" : answerKey);
                    data.put("eventRecordKey", eventRecordKey == null ? "" : eventRecordKey);
                    return send(API_EVENT_ANSWER, VERSION, data.toString(), false, SportsAuth.ssoHeaders(token));
                } catch (Throwable t) {
                    Log.err(TAG, "eventAnswer err:", t);
                    return null;
                }
            }
        });
    }

    /** 刮刮乐状态盘点（只查不刮，刮奖接口未抓到不猜）。 */
    public static Result scratchIndex() {
        return bizCodeCall(API_SCRATCH_INDEX, null);
    }

    /** 帮遛限额与本人邀请码。 */
    public static Result friendListInfo() {
        return withToken(new TokenCall() {
            @Override
            public Result run(String token) {
                try {
                    JSONObject data = new JSONObject();
                    data.put("bizCode", "DOG");
                    data.put("currentPage", 1);
                    data.put("pageSize", 12);
                    return send(API_FRIEND_LIST, VERSION, data.toString(), false, SportsAuth.ssoHeaders(token));
                } catch (Throwable t) {
                    Log.err(TAG, "friendListInfo err:", t);
                    return null;
                }
            }
        });
    }

    /** 帮遛预览：回 points（本次帮遛体力，以返回为准不写死）。 */
    public static Result assistPopInfo(final String shareCode) {
        return bizCodeCall(API_ASSIST_POP, shareCode);
    }

    /** 确认帮遛。 */
    public static Result assistFriend(final String shareCode) {
        return bizCodeCall(API_ASSIST_FRIEND, shareCode);
    }

    private static Result bizCodeCall(final String api, final String shareCode) {
        return withToken(new TokenCall() {
            @Override
            public Result run(String token) {
                try {
                    JSONObject data = new JSONObject();
                    data.put("bizCode", "DOG");
                    if (shareCode != null) {
                        data.put("shareCode", shareCode);
                    }
                    return send(api, VERSION, data.toString(), false, SportsAuth.ssoHeaders(token));
                } catch (Throwable t) {
                    Log.err(TAG, "bizCodeCall err: " + api, t);
                    return null;
                }
            }
        });
    }

    /** 奖励余额（分）；抓包头为 x-sso-token，版本 1.0。 */
    public static Result userBalance() {
        return withToken(new TokenCall() {
            @Override
            public Result run(String token) {
                try {
                    return send(API_BALANCE, VERSION, "{}", false, SportsAuth.balanceHeaders(token));
                } catch (Throwable t) {
                    Log.err(TAG, "userBalance err:", t);
                    return null;
                }
            }
        });
    }

    /** 提现奖励余额到支付宝余额（分）；每天限 1 笔，版本 2.0。 */
    public static Result withdrawBalance(final int totalFeeFen) {
        return withToken(new TokenCall() {
            @Override
            public Result run(String token) {
                try {
                    JSONObject data = new JSONObject();
                    data.put("isSpanPlatformGetAlipayID", false);
                    data.put("totalFee", totalFeeFen);
                    return send(API_WITHDRAW, "2.0", data.toString(), false, SportsAuth.balanceHeaders(token));
                } catch (Throwable t) {
                    Log.err(TAG, "withdrawBalance err:", t);
                    return null;
                }
            }
        });
    }

    /** 领奖返回里实际到手的体力（grantResult.pointNum），解析不到返回 -1。 */
    public static int claimedPoints(Result result) {
        JSONObject grant = grantResultOf(result);
        return grant == null ? -1 : toInt(grant.optString("pointNum"), -1);
    }

    /** 领奖返回里实际到手的卡币（grantResult.kabiNum，部分任务没有），解析不到返回 -1。 */
    public static int claimedKabi(Result result) {
        JSONObject grant = grantResultOf(result);
        return grant == null ? -1 : toInt(grant.optString("kabiNum"), -1);
    }

    private static JSONObject grantResultOf(Result result) {
        if (result == null || !result.ok) {
            return null;
        }
        JSONObject body = result.body();
        return body == null ? null : body.optJSONObject("grantResult");
    }

    /** 失败的返回其实是「该任务已领过」——属于可忽略的幂等结果，不该当报错记。 */
    public static boolean isAlreadyClaimed(Result result) {
        if (result == null || result.ok) {
            return false;
        }
        String s = (result.retText + " " + result.retCode + " " + result.failReason).toUpperCase(Locale.ROOT);
        return s.contains("已领取") || s.contains("HAVE_RECEIVE") || s.contains("HAS_RECEIVE")
                || s.contains("HASRECEIVE") || s.contains("ALREADY_RECEIVE") || s.contains("REPEAT");
    }

    // ═══════════════════════════ 任务中心解析 ═══════════════════════════

    /** 任务中心任务：奖励体力值从 subAddInfo（"1000体力"）里取。 */
    public static final class TaskItem {

        public final String taskId;
        public final String pitId;
        public final String type;
        public final String title;
        public final String subHead;
        public final String status;
        public final int reward;
        public final int finishCount;
        public final int goalFinishCount;
        public final int browseTime;
        public final boolean online;
        /** ITEM_CLICK_TASK：已点商品数 / 点满所需数（taskData 里的字符串字段）。 */
        public final int hasClickItemNum;
        public final int needClickItemNum;
        /** ITEM_CLICK_TASK：服务端已计入的商品 id（cartClickedItems），点击时跳过避免重复点击不计数。 */
        public final List<String> clickedItemIds;

        TaskItem(String taskId, String pitId, String type, String title, String subHead, String status, int reward,
                 int finishCount, int goalFinishCount, int browseTime, boolean online,
                 int hasClickItemNum, int needClickItemNum, List<String> clickedItemIds) {
            this.taskId = taskId;
            this.pitId = pitId;
            this.type = type;
            this.title = title;
            this.subHead = subHead;
            this.status = status;
            this.reward = reward;
            this.finishCount = finishCount;
            this.goalFinishCount = goalFinishCount;
            this.browseTime = browseTime;
            this.online = online;
            this.hasClickItemNum = hasClickItemNum;
            this.needClickItemNum = needClickItemNum;
            this.clickedItemIds = clickedItemIds;
        }

        /** 任务目标是否已达（regardless of 领取）。 */
        public boolean done() {
            return goalFinishCount > 0 && finishCount >= goalFinishCount;
        }

        /** 抓包实测：status=2 表示已完成并已领取。 */
        public boolean claimed() {
            return "2".equals(status);
        }

        /** 已完成但还没领：需要去活动页点「领取」的那类。 */
        public boolean claimable() {
            return done() && !claimed() && online;
        }

        /**
         * 能不能自动做。四类的打法不一样，别再按 Lovesky 的旧说法一锅烩
         * （2026-12-20 天天3实包推翻了一半）：
         *
         * <ul>
         *   <li>BROWSE_PAGE：preDone → 等浏览秒数 → done，只有它需要 done；</li>
         *   <li>LINK_CLICK：只 preDone。实包里六个点击任务 preDone 后就已经
         *       status 1，调 done 全回 {@code NOT_SUPPORT_CURRENT_REQUEST}，
         *       完成看刷新后的状态和 grant；</li>
         *   <li>MINI_APP_INDEX_VISIT：preDone 登记、紧接着 miniAppIndexVisit
         *       结算才发体力，完成只看结算表里有没有这个键。</li>
         *   <li>BROWSE_EXTERNAL_PAGE：preDone 登记、等够秒数，刷新列表时带
         *       backwardTaskId 结算，没有 done 接口（2026-12-20 三组实包）。</li>
         * </ul>
         * 其余类型本版没接，但别写成「做不了」：ITEM_CLICK_TASK / ITEM_CLICK 这类
         * 点商品/购物车的还没验证自动打法。跳过时日志里的人话原因见
         * {@code SesameSports.skipReason}，别在两处各写一套说法。
         */
        public boolean autoCompletable() {
            if (!online || done() || claimed()) {
                return false;
            }
            switch (type) {
                case "BROWSE_PAGE":
                case "LINK_CLICK":
                case "MINI_APP_INDEX_VISIT":
                case "BROWSE_EXTERNAL_PAGE":
                case "MINING_PLAY":
                case "CLAM_PLAY":
                case "ITEM_CLICK_TASK":
                    return true;
                default:
                    return false;
            }
        }

        /** 回首页类：preDone 只登记，miniAppIndexVisit 结算才发体力（2026-12-20 实包）。 */
        public boolean backHome() {
            return "MINI_APP_INDEX_VISIT".equals(type);
        }

        /** 点击类：只 preDone，调 done 只会吃 NOT_SUPPORT_CURRENT_REQUEST（2026-12-20 实包）。 */
        public boolean linkClick() {
            return "LINK_CLICK".equals(type);
        }

        /** 商品点击类：preDone 登记 → getAds 拿列表 → 逐条 report.click（2026-12-21 实包）。 */
        public boolean itemClick() {
            return "ITEM_CLICK_TASK".equals(type);
        }

        /** 外部浏览类：preDone 登记后带 backwardTaskId 刷新结算，没有 done 接口。 */
        public boolean browseExternal() {
            return "BROWSE_EXTERNAL_PAGE".equals(type);
        }

        /** 玩玩法类：进玩法页签到由服务端回写任务，preDone/done 都不翻它。 */
        public boolean playSign() {
            return miningPlay() || clamPlay();
        }

        public boolean miningPlay() {
            return "MINING_PLAY".equals(type);
        }

        public boolean clamPlay() {
            return "CLAM_PLAY".equals(type);
        }

        /** preDone 到 done 之间需要停留的毫秒数。 */
        public long browseWaitMs() {
            int seconds = browseTime > 0 ? browseTime : 3;
            return seconds * 1000L + 800L;
        }

        /** 外部浏览的等待：实包 4s/4.5s 才翻，通用 browseWaitMs 留白不够，多留 700ms。 */
        public long browseExternalWaitMs() {
            return browseWaitMs() + 700L;
        }

        @Override
        public String toString() {
            return title + "[" + type + ", " + reward + "体力, 完成 " + finishCount + "/" + goalFinishCount
                    + ", status=" + status + ", 浏览=" + browseTime + "s]";
        }
    }

    /**
     * 解析任务中心返回的任务列表（失败返回空表）。丢了什么要在运行日志留一行
     * （2026-12-20 体育审计）：旧法结构不对、任务没 taskId 都静默 continue，
     * 日志里「任务中心共 8 个」和服务端真下发几个对不上时，一点线索都没有。
     * 只进运行、不进专项——这是解析过程，不是任务结果。
     */
    public static List<TaskItem> parseTasks(Result result) {
        List<TaskItem> list = new ArrayList<>();
        if (result == null || !result.ok) {
            // 调用方都先判过 ok，走到这里是防御分支，留一行说明按空表处理了
            parseRuntime("体育乐游记: 任务中心回包没法解析（"
                    + (result == null ? "无响应" : result.brief()) + "），按空列表处理");
            return list;
        }
        JSONObject body = result.body();
        JSONArray groups = body == null ? null : body.optJSONArray("groups");
        if (groups == null) {
            parseRuntime("体育乐游记: 任务中心回包结构不对，没有 groups 数组（body 键名 "
                    + (body == null ? "无" : String.valueOf(body.names())) + "），按空列表处理");
            return list;
        }
        int badGroups = 0;
        int dropped = 0;
        StringBuilder droppedNames = new StringBuilder();
        for (int i = 0; i < groups.length(); i++) {
            JSONObject group = groups.optJSONObject(i);
            JSONArray tasks = group == null ? null : group.optJSONArray("tasks");
            if (tasks == null) {
                badGroups++;
                continue;
            }
            for (int j = 0; j < tasks.length(); j++) {
                JSONObject task = tasks.optJSONObject(j);
                if (task == null) {
                    dropped++;
                    continue;
                }
                String id = task.optString("taskId");
                if (StringUtil.isEmpty(id)) {
                    dropped++;
                    String title = task.optString("taskMainHead");
                    if (!StringUtil.isEmpty(title)) {
                        if (droppedNames.length() > 0) {
                            droppedNames.append("、");
                        }
                        droppedNames.append("「").append(title).append("」（")
                                .append(task.optString("taskType")).append("）");
                    }
                    continue;
                }
                String sub = task.optString("subAddInfo");
                JSONObject taskData = task.optJSONObject("taskData");
                int browseTime = taskData == null ? 0 : toInt(taskData.optString("browseTime"), 0);
                int hasClick = taskData == null ? 0 : toInt(taskData.optString("hasClickItemNum"), 0);
                int needClick = taskData == null ? 0 : toInt(taskData.optString("onceDoneTaskNeedClickItemNum"), 0);
                List<String> clickedIds = new ArrayList<String>();
                if (taskData != null) {
                    JSONArray clicked = taskData.optJSONArray("cartClickedItems");
                    if (clicked != null) {
                        for (int c = 0; c < clicked.length(); c++) {
                            String cid = clicked.optString(c);
                            if (!cid.isEmpty() && !clickedIds.contains(cid)) {
                                clickedIds.add(cid);
                            }
                        }
                    }
                }
                list.add(new TaskItem(id, task.optString("pitId"), task.optString("taskType"),
                        task.optString("taskMainHead"), task.optString("taskSubHead"), task.optString("status"),
                        rewardOf(sub), toInt(task.optString("finishCount"), 0),
                        toInt(task.optString("goalFinishCount"), 0), browseTime,
                        "1".equals(task.optString("taskOnlineStatus")), hasClick, needClick, clickedIds));
            }
        }
        if (badGroups > 0 || dropped > 0) {
            parseRuntime("体育乐游记: 任务中心解析丢了东西："
                    + (badGroups > 0 ? badGroups + " 个分组没有 tasks 数组" : "")
                    + (badGroups > 0 && dropped > 0 ? "；" : "")
                    + (dropped > 0 ? dropped + " 条任务没 taskId 或不是对象"
                            + (droppedNames.length() == 0 ? "" : "（" + droppedNames + "）") : "")
                    + "，剩下 " + list.size() + " 个接着跑");
        }
        return list;
    }

    /** 过程/重试行只进运行日志，带完整面包屑（日志规范第 7 条）。 */
    private static void runtime(String text) {
        String crumb = Log.breadcrumb();
        Log.record((crumb.isEmpty() ? "" : crumb + " › ") + text);
    }

    /** 解析过程行只进运行日志，带完整面包屑（日志规范第 7 条）。 */
    private static void parseRuntime(String text) {
        String crumb = Log.breadcrumb();
        Log.record((crumb.isEmpty() ? "" : crumb + " › ") + text);
    }

    /** 今日已完成的任务数（任务中心字段 taskFinishedCountToday）。 */
    public static int finishedToday(Result result) {
        if (result == null || !result.ok) {
            return -1;
        }
        JSONObject body = result.body();
        return body == null ? -1 : toInt(body.optString("taskFinishedCountToday"), -1);
    }

    /** 从 "3000体力" 这类文案里抠出体力数。 */
    private static int rewardOf(String subAddInfo) {
        if (StringUtil.isEmpty(subAddInfo)) {
            return 0;
        }
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < subAddInfo.length(); i++) {
            char c = subAddInfo.charAt(i);
            if (c >= '0' && c <= '9') {
                sb.append(c);
            } else if (sb.length() > 0) {
                break;
            }
        }
        return toInt(sb.toString(), 0);
    }

    private static int toInt(String text, int def) {
        if (StringUtil.isEmpty(text)) {
            return def;
        }
        try {
            return Integer.parseInt(text.trim());
        } catch (Throwable ignore) {
            return def;
        }
    }

    // ═══════════════════════════ 公共 ═══════════════════════════

    /** playingRecordId 抓包是数值，能转数值就按数值发，避免服务端类型校验失败。 */
    private static Object recordIdValue(String id) {
        if (StringUtil.isEmpty(id)) {
            return "";
        }
        try {
            return Long.parseLong(id.trim());
        } catch (Throwable ignore) {
            return id;
        }
    }

    /**
     * 取 token 调接口；若是 token 失效类失败，作废缓存后强刷一次再试。
     * 返回 null 表示无法执行（没有任何可用 token）。
     */
    private static Result withToken(TokenCall call) {
        Result last = null;
        for (int attempt = 0; attempt < 2; attempt++) {
            String token = SportsAuth.ensureToken(attempt > 0);
            if (StringUtil.isEmpty(token)) {
                return last;
            }
            last = call.run(token);
            if (last != null) {
                last.attempt = attempt + 1;
            }
            if (last == null || last.ok || !last.isAuthExpired()) {
                return last;
            }
            runtime("接口返回 " + last.brief() + "，作废 token 后重试一次");
            SportsAuth.invalidate();
        }
        return last;
    }
}
