package com.gameneko.aigame.rulesets.ap;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** 校验战术提示和已有档位的消耗、解锁条件一致，不调用模型。 */
class ApManeuverPromptTests {
    /** 同时覆盖零行动点、刚好可支付及已观察但行动点不足的情况。 */
    @Test
    void listsAffordableUnlockedMoves() {
        assertTrue(ApManeuver.instruction(true, 0).contains("不足"));
        String quick = ApManeuver.instruction(true, 1);
        assertTrue(quick.contains("巧击 1 AP"));
        assertFalse(quick.contains("险攻"));
        assertFalse(quick.contains("强袭"));
        assertFalse(ApManeuver.instruction(false, 4).contains("险攻"));
        assertTrue(ApManeuver.instruction(true, 3).contains("险攻 3 AP"));
        assertFalse(ApManeuver.instruction(true, 3).contains("决胜 4 AP"));
        assertTrue(ApManeuver.instruction(true, 4).contains("决胜 4 AP"));
    }
}
