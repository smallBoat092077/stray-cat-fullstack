package com.straycat.service;

import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.straycat.entity.ExternalCatSource;
import com.straycat.request.ExternalSourceReportRequest;

import java.util.Map;

public interface ExternalCatSourceService {

    /** 导入 AI 整理后的原始 JSON，返回导入/跳过数量 */
    Map<String, Object> importJson(Long userId, String rawJson);

    /** 分页列表 */
    Page<ExternalCatSource> list(Integer status, String category, String keyword,
                                 Integer pageNum, Integer pageSize);

    /** 单条详情 */
    ExternalCatSource detail(Long id);

    /** 审核：1通过 2驳回 3忽略 */
    void review(Long id, Long reviewerId, Integer status, String reviewNote);

    /** 审核通过后手工上报到业务表，返回目标业务 id */
    Long report(Long id, Long operatorId, ExternalSourceReportRequest request);
}
