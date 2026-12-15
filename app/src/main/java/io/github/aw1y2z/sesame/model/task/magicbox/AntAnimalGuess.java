package io.github.aw1y2z.sesame.model.task.magicbox;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;

import io.github.aw1y2z.sesame.hook.AuthCodeHelper;
import io.github.aw1y2z.sesame.util.Log;
import io.github.aw1y2z.sesame.util.Status;
import io.github.aw1y2z.sesame.util.TimeUtil;

/**
 * 动物竞猜：原样移植 Sesame-F AntAnimalGuess（2026-12-13）。
 * 两项目动态登录（授权码换 accessToken）→ 签到 → 查竞猜局。
 * 与 F 的一处差异：F 源码里写死了两个手动 token（疑似作者本人账号），
 * 本移植不带入，只走动态登录；动态登录失败即本轮跳过。
 */
public class AntAnimalGuess {
    private static final String DISPLAY_NAME = "动物竞猜";
    private static final String P1_APP_ID = "2021006128683670";
    private static final String P1_HOST = "https://qumaoxianapi.dongwuyouxi.com";
    private static final String P2_APP_ID = "2021006114686014";
    private static final String P2_HOST = "https://quchongciapi.dongwuyouxi.com";

    private final boolean checkIn;

    public AntAnimalGuess(boolean checkIn) {
        this.checkIn = checkIn;
    }

    public void run() {
        try {
            if (!checkIn) {
                return;
            }
            String p1 = initToken(P1_APP_ID, P1_HOST);
            if (p1 != null) {
                doCheckin(P1_HOST, p1);
                TimeUtil.sleep(600);
                reportRace(P1_HOST, p1);
            }
            String p2 = initToken(P2_APP_ID, P2_HOST);
            if (p2 != null) {
                doCheckin(P2_HOST, p2);
                TimeUtil.sleep(600);
                reportRace(P2_HOST, p2);
            }
        } catch (Throwable t) {
            Log.printStackTrace(t);
        }
    }

    private String initToken(String appId, String host) {
        String token = dynamicLogin(appId, host);
        if (token == null) {
            return null;
        }
        JSONObject res = requestApi(host, "/app-api/member/user/get", "GET", null, token);
        if (res != null && res.optInt("code") == 0 && res.optJSONObject("data") != null) {
            JSONObject data = res.optJSONObject("data");
            Log.magicBox(DISPLAY_NAME + "登录态有效: " + data.optString("nickname", "")
                    + "，当前积分: " + data.optInt("point"));
            return token;
        }
        Log.magicBox(DISPLAY_NAME + "动态登录校验失败");
        return null;
    }

    private String dynamicLogin(String appId, String host) {
        String loginCode = AuthCodeHelper.getAuthCode(appId);
        if (loginCode == null || loginCode.isEmpty()) {
            Log.magicBox(DISPLAY_NAME + "获取授权码失败");
            return null;
        }
        try {
            JSONObject body = new JSONObject();
            body.put("loginCode", loginCode);
            body.put("state", 1);
            String resStr = requestRaw(host, "/app-api/member/auth/zfb-mini-app-login", "POST", body.toString(), null);
            if (resStr == null) {
                return null;
            }
            JSONObject res = new JSONObject(resStr);
            if (res.optInt("code") == 0 && res.optJSONObject("data") != null
                    && res.optJSONObject("data").has("accessToken")) {
                Log.magicBox(DISPLAY_NAME + "动态登录成功(当前账号自动适配)");
                return res.optJSONObject("data").optString("accessToken");
            }
            Log.magicBox(DISPLAY_NAME + "动态登录失败: " + res.optString("msg", "未知错误"));
            return null;
        } catch (Throwable t) {
            Log.printStackTrace(t);
            return null;
        }
    }

    private void doCheckin(String host, String token) {
        try {
            JSONObject cfgRes = requestApi(host, "/app-api/member/sign-in/config/list", "GET", null, token);
            JSONArray cfgList = cfgRes != null ? cfgRes.optJSONArray("data") : null;
            if (cfgList == null || cfgList.length() == 0) {
                Log.magicBox(DISPLAY_NAME + "未获取到签到配置");
                return;
            }
            int progress = 0;
            JSONObject todayCfg = null;
            for (int i = 0; i < cfgList.length(); i++) {
                JSONObject cfg = cfgList.optJSONObject(i);
                if (cfg == null) {
                    continue;
                }
                if (cfg.optInt("status") == 0 && todayCfg == null) {
                    todayCfg = cfg;
                } else if (cfg.optInt("status") == 1) {
                    progress++;
                }
            }
            if (todayCfg == null) {
                Log.magicBox(DISPLAY_NAME + "今天已签到，跳过");
                return;
            }
            Log.magicBox(DISPLAY_NAME + "本周签到进度: 已签" + progress + "/7天，今天可领 "
                    + todayCfg.optString("point") + " 积分");
            JSONObject signRes = requestApi(host, "/app-api/member/sign-in/record/create", "POST", new JSONObject(), token);
            if (signRes != null && signRes.optInt("code") == 0) {
                Log.magicBox(DISPLAY_NAME + "签到成功");
            } else {
                Log.magicBox(DISPLAY_NAME + "签到结果: " + (signRes != null ? signRes.optString("msg", "未知") : "未知"));
            }
            JSONObject userRes = requestApi(host, "/app-api/member/user/get", "GET", null, token);
            if (userRes != null && userRes.optInt("code") == 0 && userRes.optJSONObject("data") != null) {
                Log.magicBox(DISPLAY_NAME + "当前账户积分: " + userRes.optJSONObject("data").optInt("point"));
            }
        } catch (Throwable t) {
            Log.printStackTrace(t);
        }
    }

    private void reportRace(String host, String token) {
        try {
            JSONObject raceRes = requestApi(host, "/app-api/member/guess-race/get", "GET", null, token);
            JSONObject raceData = raceRes != null ? raceRes.optJSONObject("data") : null;
            if (raceData != null) {
                Log.magicBox(DISPLAY_NAME + "当前竞猜局: " + raceData.optString("raceNumber")
                        + "，赛程 " + raceData.optString("startTime") + " ~ " + raceData.optString("endTime"));
                // 竞猜无题目/正确答案概念：只把竞猜局标识落题库记来源，不臆造答案、不改签到查局行为
                io.github.aw1y2z.sesame.model.normal.answerAI.AnswerAI.recordSourceOnly(
                        "动物竞猜局 " + raceData.optString("raceNumber") + " "
                                + raceData.optString("startTime") + "~" + raceData.optString("endTime"),
                        "动物竞猜");
            }
        } catch (Throwable t) {
            Log.printStackTrace(t);
        }
    }

    private JSONObject requestApi(String host, String path, String method, JSONObject data, String token) {
        String resStr = requestRaw(host, path, method, data != null ? data.toString() : "", token);
        if (resStr == null) {
            return null;
        }
        try {
            return new JSONObject(resStr);
        } catch (Throwable t) {
            Log.printStackTrace(t);
            return null;
        }
    }

    private String requestRaw(String host, String path, String method, String body, String token) {
        try {
            URL url = new URL(host + path);
            HttpURLConnection conn = (HttpURLConnection) url.openConnection();
            conn.setRequestMethod(method.toUpperCase());
            conn.setConnectTimeout(4000);
            conn.setReadTimeout(8000);
            conn.setRequestProperty("content-type", "application/json");
            conn.setRequestProperty("x-release-type", "ONLINE");
            conn.setRequestProperty("Accept-Charset", "UTF-8");
            if (token != null && !token.isEmpty()) {
                conn.setRequestProperty("authorization", "Bearer " + token);
            }
            if ("POST".equalsIgnoreCase(method)) {
                conn.setDoOutput(true);
                try (OutputStreamWriter writer = new OutputStreamWriter(conn.getOutputStream(), StandardCharsets.UTF_8)) {
                    writer.write(body == null ? "" : body);
                }
            }
            int respCode = conn.getResponseCode();
            StringBuilder sb = new StringBuilder();
            try (BufferedReader reader = new BufferedReader(new InputStreamReader(
                    respCode >= 200 && respCode <= 299 ? conn.getInputStream() : conn.getErrorStream(),
                    StandardCharsets.UTF_8))) {
                String line;
                while ((line = reader.readLine()) != null) {
                    sb.append(line);
                }
            } finally {
                conn.disconnect();
            }
            return sb.toString();
        } catch (java.net.SocketTimeoutException e) {
            logNetErrorOnce(host, path, "连接超时");
            return null;
        } catch (IOException e) {
            logNetErrorOnce(host, path, e.getClass().getSimpleName());
            return null;
        } catch (Throwable t) {
            Log.printStackTrace(t);
            return null;
        }
    }

    private void logNetErrorOnce(String host, String path, String reason) {
        String flag = "antAnimalGuess::netErr::" + host + path;
        if (Status.hasFlagToday(flag)) {
            return;
        }
        Status.flagToday(flag);
        Log.magicBox(DISPLAY_NAME + " 请求网络异常(" + host + path + ")：" + reason + "，今日同类不再提示");
    }
}
