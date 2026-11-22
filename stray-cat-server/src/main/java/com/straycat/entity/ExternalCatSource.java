package com.straycat.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 外部猫咪线索。AI 只产出结构化建议，是否上报完全由后台人工决定。
 * status: 0待审核 1审核通过(待上报) 2驳回 3忽略 4已上报。
 */
@Data
@TableName("external_cat_source")
public class ExternalCatSource {

    @TableId(type = IdType.AUTO)
    private Long id;

    /** 来源平台，如「小红书」 */
    private String platform;

    /** 平台内帖子 id */
    private String sourcePostId;

    /** 原始链接 */
    private String sourceUrl;

    /** 原作者昵称，仅后台可见 */
    private String author;

    private String title;

    /** 原文正文；样例中多数为空 */
    private String content;

    /** 原文地点文本 */
    private String sourceLocation;

    private LocalDateTime publishTime;

    /** 单条原始 JSON，保留所有字段便于复查 */
    private String rawJson;

    /** AI 分类建议：adoption / lost_cat / found_stray / rescue_appeal / other */
    private String categoryAi;

    /** 人工修正后的最终分类 */
    private String categoryFinal;

    /** AI 结构化建议 JSON */
    private String aiSuggestion;

    /** AI 综合置信度 0~1 */
    private Double confidence;

    /** 去重键：platform + sourcePostId */
    private String dupKey;

    /** 重复风险分 0~100 */
    private Integer dupScore;

    private Integer status;

    private String reviewNote;

    private Long reviewerId;

    private LocalDateTime reviewedAt;

    /** 上报目标：1寻猫启事 2爱猫搬家 3流浪猫上报 */
    private Integer reportType;

    /** 上报后生成的业务记录 id */
    private Long targetId;

    private Long createdBy;

    private LocalDateTime createdAt;

    private LocalDateTime updatedAt;
}
