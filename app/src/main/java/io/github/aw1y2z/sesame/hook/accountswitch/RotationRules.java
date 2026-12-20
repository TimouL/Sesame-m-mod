package io.github.aw1y2z.sesame.hook.accountswitch;

import java.util.List;
import java.util.Set;

/**
 * 轮换资格的纯规则（2026-12-20 用户定案），与 {@link SwitchPlanner} 一样
 * 只依赖 java.util，边界自测能在普通 JDK 上跑。
 *
 * 三个口径别混：
 *   - 「在轮换内」问的是当前号：名单里、切号开关开、总开关开，三样齐了就算。
 *     隔离期和登录记录不算——那是临时状态，当前号被隔离不该弹「不在轮换内」；
 *   - 「合格目标」问的是要切过去的号：上面三样之外，还要有登录记录、没在隔离期；
 *   - 分组全关两个口径都不进：那种号轮次照开、任务表空、约一分钟切走，
 *     不阻塞，只在名单里提示。
 *
 * 当前号不在轮换内时永远不自己切走（用户 2026-12-20 定：都等我点按钮）。
 * 手动切过来的、总开关关的、没参与的，一律同等——差别只在通知里写的原因。
 */
public final class RotationRules {

    public enum Membership {
        IN_ROTATION,
        NOT_IN_LIST,
        SWITCH_OFF,
        MASTER_OFF
    }

    private RotationRules() {
    }

    /** 当前号在不在轮换内；masterOn 由调用方按「读不到配置按关」给 */
    public static Membership membership(boolean inList, boolean switchOn, boolean masterOn) {
        if (!inList) {
            return Membership.NOT_IN_LIST;
        }
        if (!switchOn) {
            return Membership.SWITCH_OFF;
        }
        if (!masterOn) {
            return Membership.MASTER_OFF;
        }
        return Membership.IN_ROTATION;
    }

    /** 能不能当切过去的目标 */
    public static boolean eligibleTarget(boolean switchOn, boolean masterOn,
                                         boolean hasLoginRecord, boolean quarantined) {
        return switchOn && masterOn && hasLoginRecord && !quarantined;
    }

    /**
     * 点按钮时该切的账号：优先按正常规划（顺序、保持账号都算数），
     * 规划不出来时——典型是名单里只剩一个合格号，规划器要求至少两个账号——
     * 就切到生效顺序里第一个合格号。用户点了按钮，合格号有一个就该切过去停着，
     * 不能拿「不足两个」把明确的确认挡回去；一个都没有才回 null。
     */
    public static SwitchPlanner.Target startTarget(List<String> effective, String currentUid,
                                                    Set<String> eligible, String holdUid,
                                                    boolean holdUsable) {
        SwitchPlanner.Target planned = SwitchPlanner.nextTarget(
                effective, currentUid, false, eligible, holdUid, holdUsable);
        if (planned != null) {
            return planned;
        }
        if (effective == null || eligible == null) {
            return null;
        }
        for (int i = 0; i < effective.size(); i++) {
            String candidate = effective.get(i);
            if (candidate == null || candidate.isEmpty() || candidate.equals(currentUid)) {
                continue;
            }
            if (eligible.contains(candidate)) {
                boolean arrivingHold = holdUsable && candidate.equals(holdUid);
                return new SwitchPlanner.Target(candidate, i, arrivingHold, false, false);
            }
        }
        return null;
    }

    /**
     * 切号等待间隔的锚点：任务第一次跑完那一刻定下来，之后这个号
     * 再跑几轮都不挪。
     *
     * 旧写法每轮任务开始就把 idleSince 清零，等待间隔比执行间隔长时
     * 计时永远攒不够——默认等待 0 看不出来，收能量窗口把下一跳压到
     * 5 分钟以后，等待超过 5 分钟的那半小时就切不走。锚点只在换号、
     * 或真切走以后才清。
     */
    public static long intervalAnchor(long existingAnchor, long tasksFinishedAt) {
        return existingAnchor > 0 ? existingAnchor : tasksFinishedAt;
    }

    /** 等待间隔到没到；间隔 0 恒到，锚点还没定（任务没跑完过）恒没到 */
    public static boolean intervalSatisfied(long anchor, long now, long intervalMillis) {
        if (intervalMillis <= 0) {
            return true;
        }
        return anchor > 0 && now - anchor >= intervalMillis;
    }
}
