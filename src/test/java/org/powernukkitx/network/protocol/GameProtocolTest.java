package org.powernukkitx.network.protocol;

import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

class GameProtocolTest {

    @Test
    void acceptsTheNativeVersionAlways() {
        Assertions.assertEquals(GameProtocol.V1_26_70, GameProtocol.accepted(2259, false));
        Assertions.assertEquals(GameProtocol.V1_26_70, GameProtocol.accepted(2259, true));
    }

    @Test
    void acceptsTheOlderVersionOnlyWhenEnabled() {
        Assertions.assertNull(GameProtocol.accepted(2225, false));
        Assertions.assertEquals(GameProtocol.V1_26_60, GameProtocol.accepted(2225, true));
    }

    @Test
    void refusesEveryOtherVersion() {
        for (int version : new int[]{0, 2193, 2207, 2226, 2258, 9999, -1}) {
            Assertions.assertNull(GameProtocol.accepted(version, true), String.valueOf(version));
        }
    }
}
