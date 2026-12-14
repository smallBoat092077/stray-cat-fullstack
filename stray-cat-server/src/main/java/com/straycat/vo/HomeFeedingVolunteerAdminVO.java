package com.straycat.vo;

import lombok.Data;

import java.time.LocalDateTime;

/**
 * 管理端「上门喂养权限」审核视图。
 *
 * <p>权限不是所有志愿者默认具备，由管理员按资质授予。审核时需要判断依据，
 * 所以这里把上门完成次数、信用分、服务评分、评价条数一并下发，
 * 让管理员看得到「这个人做过几次、口碑如何」再决定是否授予。
 *
 * <p>不含手机号、openid 等身份凭证字段。
 */
@Data
public class HomeFeedingVolunteerAdminVO {

    private Long userId;

    private String nickname;

    private String avatar;

    /** 角色: 1志愿者 3管理员 */
    private Integer role;

    private Integer creditScore;

    /** 志愿者等级 1~6 */
    private Integer volunteerLevel;

    /** 累计上门完成次数（含历史投喂任务） */
    private Integer doneCount;

    /** 已通过审核的评价均分，无评价为 null */
    private Double ratingAvg;

    /** 已通过审核的评价条数 */
    private Integer reviewCount;

    /** 是否已具备上门喂养接单权限 */
    private Boolean canHomeFeeding;

    /** 账号状态: 0禁用 1正常 */
    private Integer status;

    private LocalDateTime createdAt;
}
