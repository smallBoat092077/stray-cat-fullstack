package com.straycat.request;

import lombok.Data;

/**
 * 猫咪来源详情页手工回填：只更新作者 / 原文地点 / 发布时间。
 * 空字符串表示清空该字段；不改分类、审核状态、上报目标等其他字段。
 */
@Data
public class ExternalSourceBackfillRequest {

    private String author;

    private String sourceLocation;

    /** 格式：yyyy-MM-dd HH:mm:ss */
    private String publishTime;
}
