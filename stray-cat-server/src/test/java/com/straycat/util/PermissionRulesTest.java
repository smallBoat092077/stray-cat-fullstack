package com.straycat.util;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 接单权限申请规则单测：冷却阶梯与信用门槛。
 * 冷却写错的后果是志愿者「以为可以重申却被拒」，且很难从日志看出原因，所以单独锁住。
 */
class PermissionRulesTest {

    private static final LocalDateTime BASE = LocalDateTime.of(2026, 12, 1, 10, 0);

    @Test
    @DisplayName("冷却阶梯：1 次 7 天、2 次 15 天、3 次及以上 30 天")
    void cooldownDays_ladder() {
        assertEquals(0, PermissionRules.cooldownDays(0));
        assertEquals(7, PermissionRules.cooldownDays(1));
        assertEquals(15, PermissionRules.cooldownDays(2));
        assertEquals(30, PermissionRules.cooldownDays(3));
        assertEquals(30, PermissionRules.cooldownDays(9));
    }

    @Test
    @DisplayName("首次被拒：截止时间 = 审核时间 + 7 天")
    void cooldownUntil_firstReject() {
        assertEquals(BASE.plusDays(7), PermissionRules.cooldownUntil(BASE, 1));
    }

    @Test
    @DisplayName("连续两次被拒：截止时间 = 最近一次审核时间 + 15 天")
    void cooldownUntil_secondReject() {
        assertEquals(BASE.plusDays(15), PermissionRules.cooldownUntil(BASE, 2));
    }

    @Test
    @DisplayName("无拒绝记录或无基准时间时不产生冷却")
    void cooldownUntil_noCooldown() {
        assertNull(PermissionRules.cooldownUntil(BASE, 0));
        assertNull(PermissionRules.cooldownUntil(null, 2));
    }

    @Test
    @DisplayName("冷却判定：未来时间在冷却中，过去时间已解除")
    void inCooldown_boundary() {
        LocalDateTime now = BASE;
        assertTrue(PermissionRules.inCooldown(BASE.plusDays(1), now));
        assertFalse(PermissionRules.inCooldown(BASE.minusSeconds(1), now));
        // 恰好等于当前时刻视为已到期，允许重申
        assertFalse(PermissionRules.inCooldown(BASE, now));
        assertFalse(PermissionRules.inCooldown(null, now));
    }

    @Test
    @DisplayName("信用门槛固定为 80")
    void creditThreshold() {
        assertEquals(80, PermissionRules.CREDIT_MIN);
    }
}
