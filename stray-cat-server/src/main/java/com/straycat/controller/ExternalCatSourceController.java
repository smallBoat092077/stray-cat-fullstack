package com.straycat.controller;

import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.straycat.annotation.RequireRole;
import com.straycat.common.Result;
import com.straycat.entity.AdminOperationLog;
import com.straycat.entity.ExternalCatSource;
import com.straycat.entity.SysUser;
import com.straycat.interceptor.AuthInterceptor;
import com.straycat.mapper.AdminOperationLogMapper;
import com.straycat.mapper.SysUserMapper;
import com.straycat.request.ExternalSourceBackfillRequest;
import com.straycat.request.ExternalSourceImportRequest;
import com.straycat.request.ExternalSourceReportRequest;
import com.straycat.request.ExternalSourceReviewRequest;
import com.straycat.request.ExternalSourceSaveRequest;
import com.straycat.service.ExternalCatSourceService;
import com.straycat.service.GeoService;
import com.straycat.vo.GeoPointVO;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

@Tag(name = "猫咪数据来源（管理员）")
@RestController
@RequestMapping("/admin/cat-source")
@RequiredArgsConstructor
public class ExternalCatSourceController {

    private final ExternalCatSourceService sourceService;
    private final AdminOperationLogMapper operationLogMapper;
    private final SysUserMapper sysUserMapper;
    private final GeoService geoService;

    @Operation(summary = "导入 AI 整理的 JSON 原文")
    @PostMapping("/import")
    @RequireRole(3)
    public Result<Map<String, Object>> importJson(@RequestBody ExternalSourceImportRequest request,
                                                  HttpServletRequest httpRequest) {
        Long userId = requireUserId(httpRequest);
        Map<String, Object> result = sourceService.importJson(userId, request == null ? null : request.getRawJson());
        writeLog(httpRequest, userId, "CAT_SOURCE_IMPORT", null,
                "导入 " + result.get("imported") + " 条，跳过重复 " + result.get("skipped") + " 条");
        return Result.success(result);
    }

    @Operation(summary = "线索分页列表")
    @GetMapping("/list")
    @RequireRole(3)
    public Result<Page<ExternalCatSource>> list(@RequestParam(required = false) Integer status,
                                                @RequestParam(required = false) String category,
                                                @RequestParam(required = false) String keyword,
                                                @RequestParam(defaultValue = "1") Integer pageNum,
                                                @RequestParam(defaultValue = "20") Integer pageSize) {
        return Result.success(sourceService.list(status, category, keyword, pageNum, pageSize));
    }

    @Operation(summary = "线索详情")
    @GetMapping("/{id}")
    @RequireRole(3)
    public Result<ExternalCatSource> detail(@PathVariable Long id) {
        return Result.success(sourceService.detail(id));
    }

    @Operation(summary = "按地点解析经纬度（正向地理编码，结果仅供参考）")
    @GetMapping("/geocode")
    @RequireRole(3)
    public Result<GeoPointVO> geocode(@RequestParam String address) {
        return Result.success(geoService.geocode(address));
    }

    @Operation(summary = "人工审核：1通过 2驳回 3忽略")
    @PostMapping("/{id}/review")
    @RequireRole(3)
    public Result<Void> review(@PathVariable Long id,
                               @RequestBody ExternalSourceReviewRequest request,
                               HttpServletRequest httpRequest) {
        Long userId = requireUserId(httpRequest);
        sourceService.review(id, userId, request == null ? null : request.getStatus(),
                request == null ? null : request.getReviewNote());
        writeLog(httpRequest, userId, "CAT_SOURCE_REVIEW", id,
                "审核结果=" + (request == null ? null : request.getStatus()));
        return Result.success(null);
    }

    @Operation(summary = "审核通过后手工上报到业务表")
    @PostMapping("/{id}/report")
    @RequireRole(3)
    public Result<Long> report(@PathVariable Long id,
                               @RequestBody ExternalSourceReportRequest request,
                               HttpServletRequest httpRequest) {
        Long userId = requireUserId(httpRequest);
        Long targetId = sourceService.report(id, userId, request);
        writeLog(httpRequest, userId, "CAT_SOURCE_REPORT", id,
                "上报目标=" + (request == null ? null : request.getReportType()) + "，业务id=" + targetId);
        return Result.success(targetId);
    }

    @Operation(summary = "手工新增或编辑线索（id为空新增，非空编辑）")
    @PostMapping("/save")
    @RequireRole(3)
    public Result<Long> save(@RequestBody ExternalSourceSaveRequest request,
                             HttpServletRequest httpRequest) {
        Long userId = requireUserId(httpRequest);
        Long id = sourceService.save(userId, request);
        boolean isNew = request == null || request.getId() == null;
        writeLog(httpRequest, userId, isNew ? "CAT_SOURCE_CREATE" : "CAT_SOURCE_UPDATE", id,
                (isNew ? "新增线索" : "编辑线索") + " id=" + id);
        return Result.success(id);
    }

    @Operation(summary = "详情页手工回填来源字段（作者 / 原文地点 / 发布时间）")
    @PostMapping("/{id}/backfill")
    @RequireRole(3)
    public Result<Void> backfill(@PathVariable Long id,
                                 @RequestBody ExternalSourceBackfillRequest request,
                                 HttpServletRequest httpRequest) {
        Long userId = requireUserId(httpRequest);
        sourceService.backfillSourceFields(id, request);
        ExternalSourceBackfillRequest req = request == null ? new ExternalSourceBackfillRequest() : request;
        writeLog(httpRequest, userId, "CAT_SOURCE_BACKFILL", id,
                "回填来源信息：作者=" + (isFilled(req.getAuthor()) ? "有" : "空")
                        + "，原文地点=" + (isFilled(req.getSourceLocation()) ? "有" : "空")
                        + "，发布时间=" + (isFilled(req.getPublishTime()) ? "有" : "空"));
        return Result.success(null);
    }

    @Operation(summary = "单条删除线索（已上报的禁止删除）")
    @DeleteMapping("/{id}")
    @RequireRole(3)
    public Result<Void> delete(@PathVariable Long id, HttpServletRequest httpRequest) {
        Long userId = requireUserId(httpRequest);
        sourceService.delete(id);
        writeLog(httpRequest, userId, "CAT_SOURCE_DELETE", id, "删除线索 id=" + id);
        return Result.success(null);
    }

    @Operation(summary = "批量删除线索（已上报的自动跳过）")
    @DeleteMapping("/batch")
    @RequireRole(3)
    public Result<Integer> batchDelete(@RequestBody List<Long> ids, HttpServletRequest httpRequest) {
        Long userId = requireUserId(httpRequest);
        int deleted = sourceService.batchDelete(ids);
        writeLog(httpRequest, userId, "CAT_SOURCE_BATCH_DELETE", null,
                "批量删除线索 " + deleted + " 条，勾选 " + (ids == null ? 0 : ids.size()) + " 条");
        return Result.success(deleted);
    }

    private boolean isFilled(String value) {
        return value != null && !value.trim().isEmpty();
    }

    private Long requireUserId(HttpServletRequest request) {
        Long userId = (Long) request.getAttribute(AuthInterceptor.USER_ID_ATTR);
        if (userId == null) {
            throw new com.straycat.exception.BusinessException(com.straycat.common.ResultCode.UNAUTHORIZED);
        }
        return userId;
    }

    private void writeLog(HttpServletRequest request, Long operatorId, String action,
                          Long targetId, String detail) {
        try {
            AdminOperationLog logEntity = new AdminOperationLog();
            SysUser operator = sysUserMapper.selectById(operatorId);
            logEntity.setOperatorId(operatorId);
            logEntity.setOperatorName(operator == null ? null : operator.getUsername());
            logEntity.setAction(action);
            logEntity.setTargetUserId(targetId);
            logEntity.setDetail(detail);
            logEntity.setIp(request.getRemoteAddr());
            logEntity.setCreatedAt(LocalDateTime.now());
            operationLogMapper.insert(logEntity);
        } catch (Exception e) {
            // 审计日志失败不阻断主流程
            org.slf4j.LoggerFactory.getLogger(ExternalCatSourceController.class)
                    .warn("猫咪数据来源操作日志写入失败: action={}, err={}", action, e.getMessage());
        }
    }
}
