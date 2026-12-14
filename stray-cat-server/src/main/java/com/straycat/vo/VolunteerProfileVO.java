package com.straycat.vo;

import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import lombok.Data;

/**
 * 志愿者服务档案，给猫主决策「是否同意接单」时看。
 * 只含公开信息：次数、信用、评分与已通过审核的评价，不含任何联系方式。
 */
@Data
public class VolunteerProfileVO {

    private Long userId;

    private String nickname;

    private String avatar;

    /** 累计上门完成次数（含历史投喂任务） */
    private Integer doneCount;

    private Integer creditScore;

    /** 平均分，无评价为 null */
    private Double ratingAvg;

    /** 已通过审核的评价条数 */
    private Integer reviewCount;

    /** 是否已开通上门喂养权限 */
    private Boolean canHomeFeeding;

    /** 可服务区域（来自最近一次通过的接单权限申请，自由文本） */
    private String serviceRegions;

    /** 可服务时段（同上） */
    private String serviceTime;

    private Page<VolunteerServiceReviewVO> reviews;
}
