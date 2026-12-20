import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import io.github.aw1y2z.sesame.hook.accountswitch.RotationRules;
import io.github.aw1y2z.sesame.hook.accountswitch.SwitchPlanner;

/**
 * 切号轮换规则的边界自测（2026-12-20 定案）。纯 JDK，不用 Android 工具链：
 *
 *   javac -d /tmp/rot app/src/main/java/io/github/aw1y2z/sesame/hook/accountswitch/*.java \
 *         tools/selftest/RotationRulesSelfTest.java && java -cp /tmp/rot RotationRulesSelfTest
 *
 * 覆盖：资格三口径、只剩一个合格号时点按钮、没人可切、等待间隔锚点不被
 * 新一轮任务清零（收能量窗口那个 bug）、没保持账号时回绕收尾。
 */
public final class RotationRulesSelfTest {

    private static int checks;

    private static void check(boolean condition, String name) {
        checks++;
        if (!condition) {
            throw new AssertionError("失败：" + name);
        }
    }

    private static Set<String> set(String... uids) {
        return new HashSet<>(Arrays.asList(uids));
    }

    public static void main(String[] args) {
        // ---- 当前号在不在轮换内：三种不在法同等对待，只差原因 ----
        check(RotationRules.membership(true, true, true)
                == RotationRules.Membership.IN_ROTATION, "三样齐了在轮换内");
        check(RotationRules.membership(false, true, true)
                == RotationRules.Membership.NOT_IN_LIST, "不在名单");
        check(RotationRules.membership(true, false, true)
                == RotationRules.Membership.SWITCH_OFF, "切号开关关");
        check(RotationRules.membership(true, true, false)
                == RotationRules.Membership.MASTER_OFF, "总开关关（读不到配置也走这条）");
        check(RotationRules.membership(true, false, false)
                == RotationRules.Membership.SWITCH_OFF, "两个都关先报切号开关");

        // ---- 合格目标：总开关是硬条件，隔离/没登录记录也不行 ----
        check(RotationRules.eligibleTarget(true, true, true, false), "全齐合格");
        check(!RotationRules.eligibleTarget(true, false, true, false),
                "总开关关不合格（旧版卡死的根源）");
        check(!RotationRules.eligibleTarget(false, true, true, false), "切号开关关不合格");
        check(!RotationRules.eligibleTarget(true, true, false, false), "没登录记录不合格");
        check(!RotationRules.eligibleTarget(true, true, true, true), "隔离中不合格");

        // ---- 点按钮该切谁 ----
        List<String> order = Arrays.asList("a", "b", "c");
        SwitchPlanner.Target t = RotationRules.startTarget(
                SwitchPlanner.effectiveOrder(order, "c"), "x", set("a", "b", "c"), "c", true);
        check(t != null && "a".equals(t.uid), "当前号不在名单，从第一个合格号开始");

        t = RotationRules.startTarget(
                SwitchPlanner.effectiveOrder(order, "c"), "a", set("b", "c"), "c", true);
        check(t != null && "b".equals(t.uid), "当前号总开关关，按顺序切下一个");

        // 只剩一个合格号：规划器要求至少两个账号，按钮不能被这道门挡回去
        t = RotationRules.startTarget(
                SwitchPlanner.effectiveOrder(Collections.singletonList("a"), ""),
                "x", set("a"), "", false);
        check(t != null && "a".equals(t.uid) && !t.roundEnd, "名单只剩一个也切过去停着");

        t = RotationRules.startTarget(
                SwitchPlanner.effectiveOrder(order, "c"), "a", set("c"), "c", true);
        check(t != null && "c".equals(t.uid) && t.arrivingHold, "只剩保持账号合格就切到它");

        check(RotationRules.startTarget(
                SwitchPlanner.effectiveOrder(order, ""), "a", set(), "", false) == null,
                "没人合格回 null，通知如实说");
        check(RotationRules.startTarget(
                SwitchPlanner.effectiveOrder(order, ""), "a", set("a"), "", false) == null,
                "只有当前号自己合格也不切自己");

        // 总开关关的号在顺序里被跳过，不当目标
        t = SwitchPlanner.nextTarget(SwitchPlanner.effectiveOrder(order, ""),
                "a", false, set("a", "c"), "", false);
        check(t != null && "c".equals(t.uid), "轮换跳过不合格的 b");

        // ---- 等待间隔锚点：收能量窗口 5 分钟一跳，等待 10 分钟 ----
        long minute = 60_000L;
        long anchor = 0;
        // 任务在 0 分钟跑完，之后 5、10、15 分钟又各跑完一轮
        anchor = RotationRules.intervalAnchor(anchor, 0 * minute + 1);
        check(!RotationRules.intervalSatisfied(anchor, 5 * minute, 10 * minute),
                "5 分钟还没到");
        anchor = RotationRules.intervalAnchor(anchor, 5 * minute);
        anchor = RotationRules.intervalAnchor(anchor, 9 * minute);
        check(RotationRules.intervalSatisfied(anchor, 10 * minute + 1, 10 * minute),
                "新一轮任务没把计时清零，10 分钟到点能切（旧版永远切不走）");
        check(RotationRules.intervalSatisfied(0, 0, 0), "等待 0 恒到点");
        check(!RotationRules.intervalSatisfied(0, 999 * minute, 10 * minute),
                "任务没跑完过，锚点没定就不切");

        // ---- 没保持账号：一轮以回绕结束，收尾点是第一个合格号 ----
        List<String> effective = SwitchPlanner.effectiveOrder(order, "");
        t = SwitchPlanner.nextTarget(effective, "c", false, set("a", "b", "c"), "", false);
        check(t != null && "a".equals(t.uid) && t.roundEnd && t.wrapped,
                "回绕到 a 算一轮结束（轮次等待据此补上）");
        t = SwitchPlanner.nextTarget(effective, "a", false, set("a", "b", "c"), "", false);
        check(t != null && "b".equals(t.uid) && !t.roundEnd, "收尾点等完间隔接着往下走");

        // 保持账号总开关关 = 不可用，退化成回绕，不切到关着的保持账号
        List<String> withHold = SwitchPlanner.effectiveOrder(order, "c");
        boolean holdUsable = SwitchPlanner.isHoldUsable(withHold, "c", set("a", "b"));
        check(!holdUsable, "保持账号不合格就不可用");
        t = SwitchPlanner.nextTarget(withHold, "b", false, set("a", "b"), "c", holdUsable);
        check(t != null && "a".equals(t.uid) && t.roundEnd, "绕开关着的保持账号回绕收尾");

        System.out.println("RotationRulesSelfTest 通过：" + checks + " 项");
    }
}
