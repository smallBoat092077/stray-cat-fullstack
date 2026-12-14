package com.straycat.vo;

import lombok.Data;

import java.time.LocalDateTime;

/**
 * 「我的接单权限」状态。前端按 reason 决定展示哪一屏：
 * NOT_VOLUNTEER 先成为志愿者 / PENDING 审核中 / GRANTED 已有权限 /
 * COOLDOWN 冷却中 / OK 可申请。
 */
@Data
public class MyPermissionVO {

    private Boolean canHomeFeeding;

    private Boolean canApply;

    /** NOT_VOLUNTEER / PENDING / GRANTED / COOLDOWN / OK */
    private String reason;

    private String reasonText;

    /** 冷却截止时间，仅 reason=COOLDOWN 时有值 */
    private LocalDateTime cooldownUntil;

    /** 最近一条申请，从未申请过为 null */
    private LatestApply latestApply;

    @Data
    public static class LatestApply {

        private Long id;

        private Integer status;

        private String statusText;

        private String reviewComment;

        private LocalDateTime createdAt;
    }

    public static String statusText(Integer status) {
        if (status == null) {
            return "";
        }
        switch (status) {
            case 0:
                return "审核中";
            case 1:
                return "已通过";
            case 2:
                return "未通过";
            case 3:
                return "已撤回";
            case 4:
                return "已撤销";
            case 5:
                return "已过期";
            default:
                return "未知";
        }
    }
}
