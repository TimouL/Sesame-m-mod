package io.github.aw1y2z.sesame.data;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class AccountConfigProbeTest {
    @Test public void friendGroupCountsAsGroupOn() {
        String json = "{\"modelFieldsMap\":{\"BaseModel\":{\"enable\":{\"value\":true}},"
                + "\"FriendModel\":{\"enable\":{\"value\":true}}}}";
        AccountConfigProbe.Result r = AccountConfigProbe.parse(json);
        assertTrue(r.configReadable);
        assertTrue(r.masterEnabled);
        assertFalse(r.allGroupsOff);
    }

    @Test public void unreadableConfigIsMasterOff() {
        AccountConfigProbe.Result r = AccountConfigProbe.parse("not json");
        assertFalse(r.configReadable);
        assertFalse(r.masterEnabled);
        assertTrue(r.allGroupsOff);
    }
}
