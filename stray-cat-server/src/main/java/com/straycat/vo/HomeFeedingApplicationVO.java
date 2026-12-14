package com.straycat.vo;

import lombok.Data;

import java.time.LocalDateTime;

/**
 * 接单申请展示对象，带志愿者画像供猫主决策。
 */
@Data
public class HomeFeedingApplicationVO {

    private Long id;

    private Long orderId;

    private Long volunteerId;

    private String volunteerNickname;

    private String volunteerAvatar;

    /** 累计上门完成次数（含历史投喂任务） */
    private Integer volunteerDoneCount;

    /** 信用积分 */
    private Integer volunteerCreditScore;

    /** 服务评价平均分，无评价时为 null */
    private Double volunteerRatingAvg;

    /** 已通过审核的评价条数（猫主判断样本量是否足够） */
    private Integer volunteerReviewCount;

    /** 可服务区域（猫主审核时看是否覆盖自己所在区） */
    private String volunteerServiceRegions;

    /** 可服务时段 */
    private String volunteerServiceTime;

    private Integer status;

    private String statusText;

    private String message;

    private String reviewComment;

    private LocalDateTime createdAt;

    private LocalDateTime decidedAt;
}
