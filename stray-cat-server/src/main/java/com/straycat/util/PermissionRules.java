package com.straycat.util;

import java.time.LocalDateTime;

/**
 * 上门接单权限申请的规则常量与冷却计算。
 *
 * <p>抽出来单独放，是为了让接口与单元测试用同一套口径：
 * 冷却阶梯一旦写错，志愿者会在「以为可以重申」的时候被拒绝，很难排查。
 */
public final class PermissionRules {

    /** 信用分门槛：低于此值不允许申请 */
    public static final int CREDIT_MIN = 80;

    /** 拒绝原因/审核意见长度 */
    public static final int COMMENT_MIN = 5;
    public static final int COMMENT_MAX = 300;

    private PermissionRules() {
    }

    /**
     * 连续被拒次数对应的冷却天数：1 次 7 天、2 次 15 天、3 次及以上 30 天。
     * 未明确告知用户「连续」是重点，避免无限次每 7 天骚扰审核。
     */
    public static int cooldownDays(int consecutiveRejects) {
        if (consecutiveRejects <= 0) {
            return 0;
        }
        if (consecutiveRejects == 1) {
            return 7;
        }
        if (consecutiveRejects == 2) {
            return 15;
        }
        return 30;
    }

    /**
     * 冷却截止时间。base 取最近一次拒绝的审核时间，没有则退回提交时间。
     * 返回 null 表示无冷却。
     */
    public static LocalDateTime cooldownUntil(LocalDateTime base, int consecutiveRejects) {
        int days = cooldownDays(consecutiveRejects);
        if (days == 0 || base == null) {
            return null;
        }
        return base.plusDays(days);
    }

    /** 冷却是否仍在生效 */
    public static boolean inCooldown(LocalDateTime until, LocalDateTime now) {
        return until != null && now != null && until.isAfter(now);
    }
}
