package com.straycat.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 上门喂养接单权限申请。
 *
 * <p>与 {@link VolunteerApplication} 是两道独立的门：先成为志愿者，再申请接单权限。
 * 不合并的原因见《上门喂养-权限申请流程设计-20261209.md》第二节。
 *
 * <p>pending_flag 是数据库生成列，由 MySQL 按 status 自动维护，不映射到实体，
 * 避免插入/更新时误写导致唯一索引误判。
 */
@Data
@TableName("home_feeding_permission_apply")
public class HomeFeedingPermissionApply {

    /** 0 待审核 */
    public static final int STATUS_PENDING = 0;
    /** 1 已通过 */
    public static final int STATUS_APPROVED = 1;
    /** 2 已拒绝 */
    public static final int STATUS_REJECTED = 2;
    /** 3 申请人撤回 */
    public static final int STATUS_WITHDRAWN = 3;
    /** 4 管理员撤销权限（把最近一条已通过记录置为该状态，用于追溯权限来源） */
    public static final int STATUS_REVOKED = 4;
    /** 5 超时关闭（P1 读时判定，P0 只留状态位） */
    public static final int STATUS_EXPIRED = 5;

    @TableId(type = IdType.AUTO)
    private Long id;

    /** 申请人，必须是 role>=1 的志愿者 */
    private Long applicantId;

    private String serviceRegions;

    private String serviceTime;

    private String catExperience;

    private String visitExperience;

    private String transport;

    private String emergencyPlan;

    /** 1 已勾选三项承诺 */
    private Integer promiseAccepted;

    private Integer status;

    private Long reviewerId;

    private String reviewComment;

    private LocalDateTime reviewedAt;

    private LocalDateTime createdAt;

    private LocalDateTime updatedAt;
}
