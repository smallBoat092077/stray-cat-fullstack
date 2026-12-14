package com.straycat.vo;

import lombok.Data;

import java.time.LocalDateTime;

/**
 * 管理端接单权限申请视图。带申请人画像，供放行前判断资质。
 * 不含手机号与 openid。
 */
@Data
public class HomeFeedingPermissionApplyVO {

    private Long id;

    private Long applicantId;

    private String applicantNickname;

    private String applicantAvatar;

    /** 志愿者等级 1~6 */
    private Integer volunteerLevel;

    /** 已完成的上门喂养次数 */
    private Integer doneCount;

    private Integer creditScore;

    /** 服务评分均值，无评价为 null */
    private Double ratingAvg;

    private Long reviewCount;

    private String serviceRegions;

    private String serviceTime;

    private String catExperience;

    private String visitExperience;

    private String transport;

    private String emergencyPlan;

    private Boolean promiseAccepted;

    private Integer status;

    private String statusText;

    private String reviewComment;

    private LocalDateTime reviewedAt;

    private LocalDateTime createdAt;
}
