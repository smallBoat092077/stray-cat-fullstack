package com.straycat.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 志愿者服务评价。文字内容先审后发，status 0 待审 / 1 通过 / 2 隐藏。
 */
@Data
@TableName("volunteer_service_review")
public class VolunteerServiceReview {

    public static final int STATUS_PENDING = 0;
    public static final int STATUS_APPROVED = 1;
    public static final int STATUS_HIDDEN = 2;

    @TableId(type = IdType.AUTO)
    private Long id;

    private Long orderId;

    private Long applicationId;

    private Long ownerId;

    private Long volunteerId;

    private Integer rating;

    private String tags;

    private String content;

    private Integer status;

    /** 审核管理员 */
    private Long reviewerId;

    private LocalDateTime reviewedAt;

    /** 审核意见，隐藏时说明原因 */
    private String reviewComment;

    private LocalDateTime createdAt;
}
