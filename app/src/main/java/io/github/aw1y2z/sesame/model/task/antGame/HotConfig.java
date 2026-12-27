package io.github.aw1y2z.sesame.model.task.antGame;

import io.github.aw1y2z.sesame.util.FileUtil;

import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.util.ArrayList;
import java.util.List;

/**
 * 0.1873：厂商上报（gamesapi2）热配置。本地文件，不联网、不远端拉取。
 * <p>文件：{@code <mod 数据目录>/config/hotconfig.json}，即
 * {@link FileUtil#CONFIG_DIRECTORY_FILE}（= {@code <mod 数据目录>/config/}）下的
 * hotconfig.json——在 config/ 子目录里，不在 mod 数据目录根，也不在 log/ 下。
 * 0.1876 的 spec 与示例文件曾写成「mod 数据目录下的 hotconfig.json」，0.1877
 * 已更正。脚本与结果文件也在同一目录下：脚本
 * {@code <mod 数据目录>/config/scripts/<名>.js}，结果
 * {@code <mod 数据目录>/config/test-login-result.txt} /
 * {@code <mod 数据目录>/config/test-script-result.txt}。文件可选。
 * 不存在、解析失败、键值不在允许范围时，该键按编译默认值处理（行为与 0.1872
 * 一字相同），只记一行警告，不崩、不拦任务。
 * <p>0.1874 范围更正（用户 2026-12-02 18:02 定）：热配置只影响功能调试页
 * 里的测试按钮，绝不影响生产页面与生产轮次。生产路径（农场、森林、游戏中心
 * 及一切模块任务）一律传 {@link #defaults()}（编译默认值），不读文件；
 * 只有功能调试页的「测试厂商登录」按钮显式调 {@link #load()} 现读文件。
 * 0.1873 把 HotConfig.load() 放在 gamesapi2LoginBody/gamesapi2SubmitBody
 * 里是错的——推一个热配置文件会改掉生产轮次发出去的包。0.1874 已改掉。
 * <p>0.1885：热配置的 v3 专属键（login.gid / login.versionApp / login.eventHost /
 * submit.gid / submit.versionAppForSignature）只对走 v3 体的路径生效——login.* 只影响
 * qufang 的 v3 登录（buildV3LoginEnvelope），submit.* 只影响 gamesapi2（aslk2018）
 * 的 v3 上报；aslk2018 的简单体登录不用这些参数，改了也无影响。
 * <p>背景：0.1872 的 gid 补位（登录外层与 message 内两处都发）是推测——厂商
 * 要求 gid 是实证（16:10、17:32 两次登录被拒，14:47 含 gid 的旧简单体登录
 * 成功），但 gid 在 v3 登录体里的具体位置没有抓到的 XR 包可核对。以后这类
 * 参数假设改推这个文件、在调试页点按钮测，不再为每个假设编译一个版本。
 */
public class HotConfig {

    public static final String FILE_NAME = "hotconfig.json";

    /** 解析后的生效值（热配置覆盖 + 编译默认值）。 */
    public static class Effective {
        /** 文件存在且解析成功。 */
        public boolean filePresent;
        /** 文件里的 version，缺省 0。 */
        public int version;
        /** 文件里的 note，缺省 ""。 */
        public String note = "";
        /** 登录 gid 位置：top | message | both | omit。编译默认 both（0.1872）。 */
        public String loginGid = "both";
        /**
         * 登录 versionApp：null = 按编译默认（取表词条的 clientVersion，无则不发）；
         * 非空字面值 = 强制发该值（忽略表）。"omit" 等价于按编译默认。
         */
        public String loginVersionApp = null;
        /**
         * 登录 eventHost：null = 按编译默认（取表词条的 eventHost，无则不发）；
         * 非空字面值 = 强制发该值（忽略表）。"omit" 等价于按编译默认。
         */
        public String loginEventHost = null;
        /** 上报 gid 位置：top | omit。编译默认 top（0.1872）。 */
        public String submitGid = "top";
        /**
         * 上报签名输入里 versionApp 为空时的取值："undefined"（编译默认，0.1872，
         * 按 fn147 字面语义）或 ""（空串）。这是 0.1871 spec §1.3 遗留的未证实点。
         */
        public String submitVersionAppForSign = "undefined";
        /** 本次被热配置改写、且与编译默认值不同的参数（形如 "login.gid=top"），供日志审计。 */
        public List<String> overridden = new ArrayList<>();
        /**
         * 0.1874：测试按钮测哪个游戏（appId 字串）。编译默认 "2021006113622705"
         * （挪了个箭）。只影响功能调试页的测试按钮，不影响生产。
         */
        public String testAppId = "2021006113622705";
        /**
         * 0.1874：测试按钮做什么。"login"（只登录，编译默认）或 "login_submit"
         * （登录成功后再上报一次）。其它值按 "login" 处理并记警告。
         */
        public String testAction = "login";
        /**
         * 0.1876：脚本测试按钮（学 XR：按钮执行下发的 JS 脚本）。hotconfig.json
         * 里的 testButtons 数组定义，缺省为空。只影响功能调试页，不影响生产。
         */
        public List<TestButton> testButtons = new ArrayList<>();
    }

    /** 0.1876：一个脚本测试按钮的定义（hotconfig.json 的 testButtons 元素）。 */
    public static class TestButton {
        /** 按钮上显示的文本。 */
        public String label = "";
        /** 要执行的脚本文件名（scripts/ 目录下，不含路径）。 */
        public String script = "";

        public TestButton(String label, String script) {
            this.label = label;
            this.script = script;
        }
    }

    /**
     * 0.1874：编译默认值（0.1872 行为）。生产路径一律用这个，不读文件；
     * 热配置文件不存在/解析失败时 load() 返回的也是这个。
     */
    public static Effective defaults() {
        return new Effective();
    }

    /** 热配置文件：mod 数据目录下 config/ 子目录里的 hotconfig.json。主号与分身各用自己的目录。 */
    public static File getFile() {
        return new File(FileUtil.CONFIG_DIRECTORY_FILE, FILE_NAME);
    }

    /**
     * 0.1875：测试厂商登录的结果回传文件。支付宝进程内的测试把结果（时间戳+结果
     * 文本）写到这里，调试页轮询读取显示；每次测试覆盖写。调试页与支付宝进程
     * 都用同一个 CONFIG_DIRECTORY_FILE，与 hotconfig.json 同目录。
     */
    public static final String TEST_RESULT_FILE_NAME = "test-login-result.txt";

    /** 测试厂商登录的结果文件：mod 数据目录下 config/ 子目录里的 test-login-result.txt。 */
    public static File getTestResultFile() {
        return new File(FileUtil.CONFIG_DIRECTORY_FILE, TEST_RESULT_FILE_NAME);
    }

    /**
     * 0.1875：把测试结果写进结果文件。先写临时文件再改名，避免调试页读到一半；
     * 改名失败时直接写目标文件兜底。写失败只记一行，不抛异常。
     */
    public static void writeTestResult(String content) {
        writeResultFile(TEST_RESULT_FILE_NAME, content);
    }

    /**
     * 0.1876：脚本测试的结果回传文件。支付宝进程内跑完脚本后把结果（时间戳+
     * 结果文本）写到这里，调试页轮询读取显示；每次测试覆盖写。与
     * test-login-result.txt 同目录、同写法。
     */
    public static final String SCRIPT_RESULT_FILE_NAME = "test-script-result.txt";

    /** 脚本测试的结果文件：mod 数据目录下 config/ 子目录里的 test-script-result.txt。 */
    public static File getScriptResultFile() {
        return new File(FileUtil.CONFIG_DIRECTORY_FILE, SCRIPT_RESULT_FILE_NAME);
    }

    /** 0.1876：把脚本测试结果写进结果文件（与 writeTestResult 同写法）。 */
    public static void writeScriptResult(String content) {
        writeResultFile(SCRIPT_RESULT_FILE_NAME, content);
    }

    private static void writeResultFile(String fileName, String content) {
        try {
            File dir = FileUtil.CONFIG_DIRECTORY_FILE;
            File tmp = new File(dir, fileName + ".tmp");
            File target = new File(dir, fileName);
            try (java.io.FileOutputStream out = new java.io.FileOutputStream(tmp)) {
                out.write(content.getBytes(java.nio.charset.StandardCharsets.UTF_8));
            }
            target.delete();
            if (!tmp.renameTo(target)) {
                try (java.io.FileOutputStream out = new java.io.FileOutputStream(target)) {
                    out.write(content.getBytes(java.nio.charset.StandardCharsets.UTF_8));
                }
            }
        } catch (Throwable th) {
            AntGameLog.runtime("热配置 测试结果写文件失败: " + th);
        }
    }

    /**
     * 0.1876：脚本目录名。脚本文件放 mod 数据目录下 config/scripts/ 文件夹（与
     * hotconfig.json 同级），只接受本地推文件，不联网拉取。
     */
    public static final String SCRIPTS_DIR_NAME = "scripts";

    /** 脚本目录：mod 数据目录下 config/scripts/。 */
    public static File getScriptsDir() {
        return new File(FileUtil.CONFIG_DIRECTORY_FILE, SCRIPTS_DIR_NAME);
    }

    /**
     * 0.1876：按文件名取脚本文件。只接受纯文件名（不含 /、\、..），越界一律
     * 返回 null，防止脚本名带路径读到别处。文件不存在时返回一个不存在的 File
     * 对象（调用方用 exists() 判断），名字非法时返回 null。
     */
    public static File getScriptFile(String name) {
        if (name == null || name.isEmpty()) {
            return null;
        }
        if (name.contains("/") || name.contains("\\") || name.contains("..")) {
            AntGameLog.runtime("热配置 脚本文件名非法（只接受纯文件名）: " + name);
            return null;
        }
        return new File(getScriptsDir(), name);
    }

    /**
     * 现读现解析，返回生效值。文件不存在、读失败、JSON 解析失败时返回全编译
     * 默认的 Effective（filePresent=false），调用方按 0.1872 行为继续。
     * 单个键值非法时只忽略该键（记一行警告），不影响其它键。
     */
    public static Effective load() {
        Effective eff = new Effective();
        File f = getFile();
        if (f == null || !f.exists() || !f.isFile()) {
            return eff;
        }
        try {
            String text = readFile(f);
            JSONObject root = new JSONObject(text);
            eff.filePresent = true;
            eff.version = root.optInt("version", 0);
            eff.note = root.optString("note", "");
            JSONObject g2 = root.optJSONObject("gamesapi2");
            // gamesapi2 缺失只跳过厂商段，顶层 testButtons 照常解析
            JSONObject login = g2 == null ? null : g2.optJSONObject("login");
            if (login != null) {
                if (login.has("gid")) {
                    String v = login.optString("gid", "");
                    if ("top".equals(v) || "message".equals(v)
                            || "both".equals(v) || "omit".equals(v)) {
                        eff.loginGid = v;
                        if (!"both".equals(v)) {
                            eff.overridden.add("login.gid=" + v);
                        }
                    } else {
                        AntGameLog.runtime("热配置 gamesapi2.login.gid 不在允许范围（top/message/both/omit），已忽略");
                    }
                }
                if (login.has("versionApp")) {
                    String v = login.optString("versionApp", "");
                    if (!"omit".equals(v) && !v.isEmpty()) {
                        eff.loginVersionApp = v;
                        eff.overridden.add("login.versionApp=" + v);
                    }
                    // "omit" 或空串 = 按编译默认，不算改写。
                }
                if (login.has("eventHost")) {
                    String v = login.optString("eventHost", "");
                    if (!"omit".equals(v) && !v.isEmpty()) {
                        eff.loginEventHost = v;
                        eff.overridden.add("login.eventHost=" + v);
                    }
                }
            }
            JSONObject submit = g2 == null ? null : g2.optJSONObject("submit");
            if (submit != null) {
                if (submit.has("gid")) {
                    String v = submit.optString("gid", "");
                    if ("top".equals(v) || "omit".equals(v)) {
                        eff.submitGid = v;
                        if (!"top".equals(v)) {
                            eff.overridden.add("submit.gid=" + v);
                        }
                    } else {
                        AntGameLog.runtime("热配置 gamesapi2.submit.gid 不在允许范围（top/omit），已忽略");
                    }
                }
                if (submit.has("versionAppForSignature")) {
                    String v = submit.optString("versionAppForSignature", "");
                    if ("undefined".equals(v) || "".equals(v)) {
                        eff.submitVersionAppForSign = v;
                        if (!"undefined".equals(v)) {
                            eff.overridden.add("submit.versionAppForSignature=\"\"");
                        }
                    } else {
                        AntGameLog.runtime("热配置 gamesapi2.submit.versionAppForSignature 不在允许范围（\"undefined\"/\"\"），已忽略");
                    }
                }
            }
            // 0.1874：测试按钮的行为（只影响功能调试页，不影响生产）。
            JSONObject test = g2 == null ? null : g2.optJSONObject("test");
            if (test != null) {
                if (test.has("appId")) {
                    String v = test.optString("appId", "");
                    if (!v.isEmpty()) {
                        eff.testAppId = v;
                        if (!"2021006113622705".equals(v)) {
                            eff.overridden.add("test.appId=" + v);
                        }
                    }
                }
                if (test.has("action")) {
                    String v = test.optString("action", "");
                    if ("login".equals(v) || "login_submit".equals(v)) {
                        eff.testAction = v;
                        if (!"login".equals(v)) {
                            eff.overridden.add("test.action=" + v);
                        }
                    } else {
                        AntGameLog.runtime("热配置 gamesapi2.test.action 不在允许范围（login/login_submit），已按 login 处理");
                    }
                }
            }
            // 0.1876：脚本测试按钮（学 XR：按钮执行下发的 JS 脚本）。顶层
            // testButtons 数组，每项 {"label":"按钮文本","script":"xxx.js"}。
            // 只影响功能调试页，不影响生产；非法项跳过并记警告。
            org.json.JSONArray buttons = root.optJSONArray("testButtons");
            if (buttons != null) {
                for (int i = 0; i < buttons.length(); i++) {
                    JSONObject b = buttons.optJSONObject(i);
                    if (b == null) {
                        continue;
                    }
                    String label = b.optString("label", "");
                    String script = b.optString("script", "");
                    if (label.isEmpty() || script.isEmpty()) {
                        AntGameLog.runtime("热配置 testButtons 第 " + (i + 1) + " 项缺 label 或 script，已忽略");
                        continue;
                    }
                    if (script.contains("/") || script.contains("\\") || script.contains("..")) {
                        AntGameLog.runtime("热配置 testButtons 第 " + (i + 1) + " 项 script 含路径，已忽略: " + script);
                        continue;
                    }
                    eff.testButtons.add(new TestButton(label, script));
                }
            }
        } catch (Throwable t) {
            // 文件损坏/格式错误：整体回落到编译默认，不拦任务。
            AntGameLog.runtime("热配置 hotconfig.json 解析失败，已按编译默认处理: " + t);
            Effective fallback = new Effective();
            fallback.filePresent = false;
            return fallback;
        }
        return eff;
    }

    /** 供功能调试页显示的状态文本（多行）。 */
    public static String statusText() {
        Effective eff = load();
        StringBuilder sb = new StringBuilder();
        sb.append("文件：").append(getFile().getAbsolutePath()).append('\n');
        if (!eff.filePresent) {
            sb.append("状态：无文件，按编译默认（0.1872）运行");
            return sb.toString();
        }
        sb.append("状态：已加载，version=").append(eff.version);
        if (eff.note != null && !eff.note.isEmpty()) {
            sb.append("，备注：").append(eff.note);
        }
        sb.append('\n');
        sb.append("登录 gid：").append(eff.loginGid);
        sb.append("；登录 versionApp：")
                .append(eff.loginVersionApp == null ? "按表（编译默认）" : eff.loginVersionApp);
        sb.append("；登录 eventHost：")
                .append(eff.loginEventHost == null ? "按表（编译默认）" : eff.loginEventHost);
        sb.append('\n');
        sb.append("上报 gid：").append(eff.submitGid);
        sb.append("；上报签名 versionApp：\"").append(eff.submitVersionAppForSign).append('"');
        sb.append('\n');
        sb.append("测试游戏：").append(eff.testAppId);
        sb.append("；测试动作：").append(eff.testAction);
        if (!eff.overridden.isEmpty()) {
            sb.append("\n已改写：").append(join(eff.overridden));
        } else {
            sb.append("\n已改写：无（全部按编译默认）");
        }
        // 0.1876：脚本测试按钮。
        if (eff.testButtons.isEmpty()) {
            sb.append("\n脚本按钮：无（hotconfig.json 里加 testButtons 定义，脚本放 scripts/ 文件夹）");
        } else {
            sb.append("\n脚本按钮（").append(eff.testButtons.size()).append("）：");
            for (int i = 0; i < eff.testButtons.size(); i++) {
                TestButton b = eff.testButtons.get(i);
                if (i > 0) {
                    sb.append("、");
                }
                sb.append(b.label).append("→").append(b.script);
            }
        }
        return sb.toString();
    }

    private static String join(List<String> list) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < list.size(); i++) {
            if (i > 0) {
                sb.append("、");
            }
            sb.append(list.get(i));
        }
        return sb.toString();
    }

    private static String readFile(File f) throws Exception {
        FileInputStream in = new FileInputStream(f);
        try {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buf = new byte[4096];
            int n;
            while ((n = in.read(buf)) >= 0) {
                out.write(buf, 0, n);
            }
            return new String(out.toByteArray(), "UTF-8");
        } finally {
            try {
                in.close();
            } catch (Throwable ignored) {
            }
        }
    }

    /** 0.1876：读一个文本文件（UTF-8），供 debugRunScript 读脚本文件用。 */
    public static String readTextFile(File f) throws Exception {
        return readFile(f);
    }
}
