package com.straycat.controller;

import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.straycat.annotation.RequireRole;
import com.straycat.common.Result;
import com.straycat.entity.AdminOperationLog;
import com.straycat.entity.CatSourceLink;
import com.straycat.entity.SysUser;
import com.straycat.interceptor.AuthInterceptor;
import com.straycat.mapper.AdminOperationLogMapper;
import com.straycat.mapper.SysUserMapper;
import com.straycat.request.CatLinkBackfillRequest;
import com.straycat.request.CatLinkImportRequest;
import com.straycat.request.CatLinkSaveRequest;
import com.straycat.service.CatSourceLinkService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

@Tag(name = "链接采集管理工作台（管理员）")
@RestController
@RequestMapping("/admin/cat-source-link")
@RequiredArgsConstructor
public class CatSourceLinkController {

    private final CatSourceLinkService linkService;
    private final AdminOperationLogMapper operationLogMapper;
    private final SysUserMapper sysUserMapper;

    @Operation(summary = "批量导入链接（自动识别 JSON / CSV / 纯文本）")
    @PostMapping("/import")
    @RequireRole(3)
    public Result<Map<String, Object>> importLinks(@RequestBody CatLinkImportRequest request,
                                                   HttpServletRequest httpRequest) {
        Long userId = requireUserId(httpRequest);
        Map<String, Object> result = linkService.importLinks(userId, request);
        writeLog(httpRequest, userId, "CAT_LINK_IMPORT", null,
                "导入 " + result.get("imported") + " 条，更新 " + result.get("updated")
                        + " 条，跳过 " + result.get("skipped") + " 条");
        return Result.success(result);
    }

    @Operation(summary = "链接分页列表")
    @GetMapping("/list")
    @RequireRole(3)
    public Result<Page<CatSourceLink>> list(@RequestParam(required = false) Integer status,
                                            @RequestParam(required = false) Integer hasToken,
                                            @RequestParam(required = false) String keyword,
                                            @RequestParam(defaultValue = "1") Integer pageNum,
                                            @RequestParam(defaultValue = "20") Integer pageSize) {
        return Result.success(linkService.list(status, hasToken, keyword, pageNum, pageSize));
    }

    @Operation(summary = "统计概览")
    @GetMapping("/stats")
    @RequireRole(3)
    public Result<Map<String, Object>> stats() {
        return Result.success(linkService.stats());
    }

    @Operation(summary = "链接详情")
    @GetMapping("/{id}")
    @RequireRole(3)
    public Result<CatSourceLink> detail(@PathVariable Long id) {
        return Result.success(linkService.detail(id));
    }

    @Operation(summary = "重新检测单条链接状态")
    @PostMapping("/{id}/check")
    @RequireRole(3)
    public Result<CatSourceLink> check(@PathVariable Long id, HttpServletRequest httpRequest) {
        Long userId = requireUserId(httpRequest);
        return Result.success(linkService.check(id));
    }

    @Operation(summary = "批量检测链接状态")
    @PostMapping("/check-batch")
    @RequireRole(3)
    public Result<Integer> checkBatch(@RequestBody List<Long> ids, HttpServletRequest httpRequest) {
        Long userId = requireUserId(httpRequest);
        int n = linkService.checkBatch(ids);
        writeLog(httpRequest, userId, "CAT_LINK_CHECK", null, "批量检测 " + n + " 条链接");
        return Result.success(n);
    }

    @Operation(summary = "手工新增或编辑链接（id 空新增，非空编辑）")
    @PostMapping("/save")
    @RequireRole(3)
    public Result<Long> save(@RequestBody CatLinkSaveRequest request, HttpServletRequest httpRequest) {
        Long userId = requireUserId(httpRequest);
        Long id = linkService.save(userId, request);
        boolean isNew = request == null || request.getId() == null;
        writeLog(httpRequest, userId, isNew ? "CAT_LINK_CREATE" : "CAT_LINK_UPDATE", id,
                (isNew ? "新增链接" : "编辑链接") + " id=" + id);
        return Result.success(id);
    }

    @Operation(summary = "回填链接到线索 sourceUrl")
    @PostMapping("/backfill")
    @RequireRole(3)
    public Result<Map<String, Object>> backfill(@RequestBody CatLinkBackfillRequest request,
                                                HttpServletRequest httpRequest) {
        Long userId = requireUserId(httpRequest);
        Map<String, Object> result = linkService.backfill(userId, request);
        writeLog(httpRequest, userId, "CAT_LINK_BACKFILL", null,
                "回填成功 " + result.get("updated") + " 条，跳过 " + result.get("skipped") + " 条");
        return Result.success(result);
    }

    @Operation(summary = "导出待采集清单（CSV）")
    @GetMapping("/export")
    @RequireRole(3)
    public Result<String> export(@RequestParam(required = false) String platform) {
        return Result.success(linkService.exportPending(platform));
    }

    @Operation(summary = "单条删除链接")
    @DeleteMapping("/{id}")
    @RequireRole(3)
    public Result<Void> delete(@PathVariable Long id, HttpServletRequest httpRequest) {
        Long userId = requireUserId(httpRequest);
        linkService.delete(id);
        writeLog(httpRequest, userId, "CAT_LINK_DELETE", id, "删除链接 id=" + id);
        return Result.success(null);
    }

    @Operation(summary = "批量删除链接")
    @DeleteMapping("/batch")
    @RequireRole(3)
    public Result<Integer> batchDelete(@RequestBody List<Long> ids, HttpServletRequest httpRequest) {
        Long userId = requireUserId(httpRequest);
        int deleted = linkService.batchDelete(ids);
        writeLog(httpRequest, userId, "CAT_LINK_BATCH_DELETE", null,
                "批量删除链接 " + deleted + " 条，勾选 " + (ids == null ? 0 : ids.size()) + " 条");
        return Result.success(deleted);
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
            org.slf4j.LoggerFactory.getLogger(CatSourceLinkController.class)
                    .warn("链接采集操作日志写入失败: action={}, err={}", action, e.getMessage());
        }
    }
}
