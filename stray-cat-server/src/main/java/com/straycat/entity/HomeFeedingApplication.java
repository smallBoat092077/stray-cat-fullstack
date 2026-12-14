package com.straycat.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 上门喂养接单申请。状态机见 HomeFeedingService。
 */
@Data
@TableName("home_feeding_application")
public class HomeFeedingApplication {

    /** 0 待猫主处理 */
    public static final int STATUS_PENDING = 0;
    /** 1 猫主已同意，待平台审核 */
    public static final int STATUS_OWNER_AGREED = 1;
    /** 2 平台审核通过 */
    public static final int STATUS_APPROVED = 2;
    /** 3 猫主拒绝（同时写拉黑） */
    public static final int STATUS_OWNER_REJECTED = 3;
    /** 4 平台拒绝 */
    public static final int STATUS_REVIEW_REJECTED = 4;
    /** 5 志愿者撤回 */
    public static final int STATUS_WITHDRAWN = 5;
    /** 6 落选（猫主选了别人，自动失效，不拉黑） */
    public static final int STATUS_LOST = 6;

    @TableId(type = IdType.AUTO)
    private Long id;

    private Long orderId;

    private Long volunteerId;

    private Integer status;

    private String message;

    private LocalDateTime decidedAt;

    private Long reviewerId;

    private String reviewComment;

    private LocalDateTime reviewedAt;

    private LocalDateTime createdAt;

    private LocalDateTime updatedAt;
}
