package io.github.aw1y2z.sesame.data.task;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.After;
import org.junit.Test;

import java.util.Collections;

public class ExecContextTest {
    @After public void tearDown() { ExecContext.clear(); }

    @Test public void timedRoundSelectsAll() {
        ExecContext.clear();
        assertTrue(ExecContext.isUnitSelected("anything"));
        assertFalse(ExecContext.forceBypassesDone("anything"));
    }

    @Test public void popupSelectionIsolatesUnits() {
        ExecContext.set(Collections.singleton("addEnable"), false);
        assertTrue(ExecContext.isUnitSelected("addEnable"));
        assertFalse(ExecContext.isUnitSelected("cleanupEnable"));
        assertFalse(ExecContext.isUnlistedAllowed());
    }

    @Test public void forceBypassesOnlySelectedBypassUnit() {
        ExecContext.set(Collections.singleton("zhuanGongFen"), true);
        assertTrue(ExecContext.forceBypasses("zhuanGongFen", ExecUnitType.FORCE_BYPASS));
        assertFalse(ExecContext.forceBypasses("zhuanGongFen", ExecUnitType.REQUIRE_SWITCH));
        assertFalse(ExecContext.forceBypasses("other", ExecUnitType.FORCE_BYPASS));
    }
}
