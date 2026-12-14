package com.straycat.controller;

import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.straycat.annotation.RequireRole;
import com.straycat.common.Result;
import com.straycat.common.ResultCode;
import com.straycat.exception.BusinessException;
import com.straycat.interceptor.AuthInterceptor;
import com.straycat.request.HomeFeedingApplyRequest;
import com.straycat.request.HomeFeedingDecideRequest;
import com.straycat.request.HomeFeedingOrderRequest;
import com.straycat.request.HomeFeedingPermissionApplyRequest;
import com.straycat.request.HomeFeedingPermissionRequest;
import com.straycat.request.HomeFeedingReviewRequest;
import com.straycat.request.ServiceReviewAuditRequest;
import com.straycat.request.ServiceReviewRequest;
import com.straycat.service.ContentSecurityService;
import com.straycat.service.HomeFeedingPermissionService;
import com.straycat.service.HomeFeedingService;
import com.straycat.vo.HomeFeedingApplicationVO;
import com.straycat.vo.HomeFeedingContactVO;
import com.straycat.vo.HomeFeedingOrderVO;
import com.straycat.vo.HomeFeedingPermissionApplyVO;
import com.straycat.vo.HomeFeedingVolunteerAdminVO;
import com.straycat.vo.MyPermissionVO;
import com.straycat.vo.ServiceReviewAdminVO;
import com.straycat.vo.VolunteerProfileVO;
import com.straycat.vo.VolunteerServiceReviewVO;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.io.File;
import java.nio.file.Files;
import java.util.List;

/**
 * 上门喂养。隐私接口（联系方式）只在这里开一个出口，服务层做鉴权与审计。
 *
 * UGC 合规：猫主发布的猫咪照片与文字、志愿者的申请留言都过微信内容安全。
 */
@Slf4j
@Tag(name = "上门喂养")
@RestController
@RequestMapping("/home-feeding")
@RequiredArgsConstructor
public class HomeFeedingController {

    private final HomeFeedingService homeFeedingService;
    private final HomeFeedingPermissionService permissionService;
    private final ContentSecurityService contentSecurityService;

    @Value("${file.upload-path:./uploads}")
    private String uploadPath;

    // ==================== 猫主 ====================

    @PostMapping("/order")
    @Operation(summary = "发布上门喂养订单")
    public Result<Long> publish(@RequestBody HomeFeedingOrderRequest req, HttpServletRequest request) {
        Long userId = uid(request);
        // 文字内容安全：命中违规直接拒绝
        contentSecurityService.check(userId, ContentSecurityService.SCENE_SOCIAL,
                req.getCatName(), req.getPersonality(), req.getHealthNote());
        // 图片内容安全：逐张校验，fail-open 与现有拍照入口策略一致
        checkPhotos(req.getCatPhotos());
        return Result.success(homeFeedingService.publish(userId, req));
    }

    @GetMapping("/orders/mine")
    @Operation(summary = "我的上门喂养订单")
    public Result<Page<HomeFeedingOrderVO>> myOrders(@RequestParam(defaultValue = "1") Integer pageNum,
                                                     @RequestParam(defaultValue = "10") Integer pageSize,
                                                     @RequestParam(required = false) Integer status,
                                                     HttpServletRequest request) {
        return Result.success(homeFeedingService.myOrders(uid(request), status, pageNum, pageSize));
    }

    @GetMapping("/order/{id}")
    @Operation(summary = "订单详情")
    public Result<HomeFeedingOrderVO> detail(@PathVariable Long id, HttpServletRequest request) {
        return Result.success(homeFeedingService.detail(id, uid(request)));
    }

    @GetMapping("/order/{id}/applications")
    @Operation(summary = "订单的接单申请列表（猫主）")
    public Result<List<HomeFeedingApplicationVO>> applications(@PathVariable Long id, HttpServletRequest request) {
        return Result.success(homeFeedingService.applicationsOfOrder(id, uid(request)));
    }

    @PostMapping("/application/{id}/decide")
    @Operation(summary = "猫主同意/拒绝接单申请")
    public Result<?> decide(@PathVariable Long id,
                            @RequestBody HomeFeedingDecideRequest req,
                            HttpServletRequest request) {
        homeFeedingService.decide(id, uid(request), req);
        return Result.success();
    }

    @PostMapping("/order/{id}/finish")
    @Operation(summary = "猫主确认完成")
    public Result<?> finish(@PathVariable Long id, HttpServletRequest request) {
        homeFeedingService.finish(id, uid(request));
        return Result.success();
    }

    @PostMapping("/order/{id}/cancel")
    @Operation(summary = "猫主取消订单")
    public Result<?> cancel(@PathVariable Long id, HttpServletRequest request) {
        homeFeedingService.cancel(id, uid(request));
        return Result.success();
    }

    // ==================== 志愿者 ====================

    @GetMapping("/orders/available")
    @Operation(summary = "可接单列表（需上门喂养权限，支持省/市/区筛选）")
    public Result<Page<HomeFeedingOrderVO>> available(@RequestParam(defaultValue = "1") Integer pageNum,
                                                      @RequestParam(defaultValue = "10") Integer pageSize,
                                                      @RequestParam(required = false) String provinceCode,
                                                      @RequestParam(required = false) String cityCode,
                                                      @RequestParam(required = false) String districtCode,
                                                      HttpServletRequest request) {
        return Result.success(homeFeedingService.availableOrders(
                uid(request), pageNum, pageSize, provinceCode, cityCode, districtCode));
    }

    @GetMapping("/orders/applied")
    @Operation(summary = "我申请过的订单")
    public Result<Page<HomeFeedingOrderVO>> applied(@RequestParam(defaultValue = "1") Integer pageNum,
                                                    @RequestParam(defaultValue = "10") Integer pageSize,
                                                    HttpServletRequest request) {
        return Result.success(homeFeedingService.myApplied(uid(request), pageNum, pageSize));
    }

    @PostMapping("/order/{id}/apply")
    @Operation(summary = "志愿者申请接单（需上门喂养权限）")
    public Result<Long> apply(@PathVariable Long id,
                              @RequestBody(required = false) HomeFeedingApplyRequest req,
                              HttpServletRequest request) {
        Long userId = uid(request);
        if (req != null && req.getMessage() != null && !req.getMessage().trim().isEmpty()) {
            contentSecurityService.check(userId, ContentSecurityService.SCENE_SOCIAL, req.getMessage());
        }
        return Result.success(homeFeedingService.apply(id, userId, req));
    }

    @PostMapping("/order/{id}/complete")
    @Operation(summary = "接单志愿者完成上门")
    public Result<?> complete(@PathVariable Long id, HttpServletRequest request) {
        homeFeedingService.complete(id, uid(request));
        return Result.success();
    }

    /**
     * 唯一联系方式出口：鉴权 + 审计在服务层完成。
     */
    @GetMapping("/order/{id}/contact")
    @Operation(summary = "获取完整联系方式（审核通过后）")
    public Result<HomeFeedingContactVO> contact(@PathVariable Long id, HttpServletRequest request) {
        return Result.success(homeFeedingService.viewContact(id, uid(request), clientIp(request)));
    }

    // ==================== 管理员 ====================

    @GetMapping("/admin/applications")
    @Operation(summary = "待审核接单申请列表")
    @RequireRole(3)
    public Result<Page<HomeFeedingApplicationVO>> adminApplications(
            @RequestParam(defaultValue = "1") Integer pageNum,
            @RequestParam(defaultValue = "10") Integer pageSize) {
        return Result.success(homeFeedingService.adminPendingApplications(pageNum, pageSize));
    }

    @PostMapping("/admin/application/{id}/review")
    @Operation(summary = "审核接单申请")
    @RequireRole(3)
    public Result<?> adminReview(@PathVariable Long id,
                                 @RequestBody HomeFeedingReviewRequest req,
                                 HttpServletRequest request) {
        homeFeedingService.reviewApplication(id, uid(request), req);
        return Result.success();
    }

    @GetMapping("/admin/orders")
    @Operation(summary = "全部上门喂养订单")
    @RequireRole(3)
    public Result<Page<HomeFeedingOrderVO>> adminOrders(
            @RequestParam(defaultValue = "1") Integer pageNum,
            @RequestParam(defaultValue = "10") Integer pageSize,
            @RequestParam(required = false) Integer status) {
        return Result.success(homeFeedingService.adminOrders(pageNum, pageSize, status));
    }

    @PostMapping("/admin/permission")
    @Operation(summary = "直接授予/撤销上门喂养接单权限（自动写留痕记录）")
    @RequireRole(3)
    public Result<?> adminPermission(@RequestBody HomeFeedingPermissionRequest req, HttpServletRequest request) {
        homeFeedingService.grantPermission(req.getUserId(), Boolean.TRUE.equals(req.getEnabled()),
                uid(request), req.getReason());
        return Result.success();
    }

    // ==================== 接单权限申请 ====================

    @GetMapping("/permission/my")
    @Operation(summary = "我的接单权限状态：是否开通、能否申请、冷却截止、最近一条申请")
    public Result<MyPermissionVO> myPermission(HttpServletRequest request) {
        return Result.success(permissionService.my(uid(request)));
    }

    @PostMapping("/permission/apply")
    @Operation(summary = "提交上门接单权限申请（须为志愿者，信用分≥80）")
    public Result<Long> applyPermission(@RequestBody HomeFeedingPermissionApplyRequest req,
                                        HttpServletRequest request) {
        return Result.success(permissionService.apply(uid(request), req));
    }

    @PostMapping("/permission/withdraw")
    @Operation(summary = "撤回待审核的接单权限申请")
    public Result<?> withdrawPermission(HttpServletRequest request) {
        permissionService.withdraw(uid(request));
        return Result.success();
    }

    @GetMapping("/admin/permission-applies")
    @Operation(summary = "管理端：接单权限申请列表（含申请人画像）")
    @RequireRole(3)
    public Result<Page<HomeFeedingPermissionApplyVO>> adminPermissionApplies(
            @RequestParam(required = false) Integer status,
            @RequestParam(defaultValue = "1") Integer pageNum,
            @RequestParam(defaultValue = "10") Integer pageSize) {
        return Result.success(permissionService.adminList(pageNum, pageSize, status));
    }

    @PostMapping("/admin/permission-apply/{id}/review")
    @Operation(summary = "管理端：通过/拒绝接单权限申请")
    @RequireRole(3)
    public Result<?> adminReviewPermissionApply(@PathVariable Long id,
                                                @RequestBody HomeFeedingReviewRequest req,
                                                HttpServletRequest request) {
        permissionService.review(id, uid(request), Boolean.TRUE.equals(req.getApprove()), req.getComment());
        return Result.success();
    }

    @GetMapping("/admin/permission-applies/counts")
    @Operation(summary = "管理端：接单权限申请各状态计数")
    @RequireRole(3)
    public Result<java.util.Map<String, Long>> adminPermissionApplyCounts() {
        return Result.success(permissionService.counts());
    }

    @GetMapping("/admin/volunteers")
    @Operation(summary = "志愿者上门喂养权限审核列表（含上门次数、信用、评分）")
    @RequireRole(3)
    public Result<Page<HomeFeedingVolunteerAdminVO>> adminVolunteers(
            @RequestParam(required = false) String keyword,
            @RequestParam(required = false) Boolean onlyGranted,
            @RequestParam(defaultValue = "1") Integer pageNum,
            @RequestParam(defaultValue = "10") Integer pageSize) {
        return Result.success(homeFeedingService.adminVolunteers(keyword, onlyGranted, pageNum, pageSize));
    }

    // ==================== P1 服务评价 ====================

    @PostMapping("/order/{id}/review")
    @Operation(summary = "猫主评价本次服务（每单一次，服务完成后 7 天内）")
    public Result<?> submitReview(@PathVariable Long id,
                                  @RequestBody ServiceReviewRequest req,
                                  HttpServletRequest request) {
        homeFeedingService.submitServiceReview(id, uid(request), req);
        return Result.success();
    }

    @GetMapping("/order/{id}/my-review")
    @Operation(summary = "猫主查看本单已提交的评价（含审核状态）")
    public Result<VolunteerServiceReviewVO> myReview(@PathVariable Long id, HttpServletRequest request) {
        return Result.success(homeFeedingService.myReviewOfOrder(id, uid(request)));
    }

    @GetMapping("/volunteer/{id}/profile")
    @Operation(summary = "志愿者公开服务档案（次数/信用/评分/已通过评价）")
    public Result<VolunteerProfileVO> volunteerProfile(@PathVariable Long id,
                                                       @RequestParam(defaultValue = "1") Integer pageNum,
                                                       @RequestParam(defaultValue = "10") Integer pageSize) {
        return Result.success(homeFeedingService.volunteerProfile(id, pageNum, pageSize));
    }

    @GetMapping("/admin/reviews")
    @Operation(summary = "待审核的服务评价")
    @RequireRole(3)
    public Result<Page<ServiceReviewAdminVO>> adminReviews(@RequestParam(defaultValue = "1") Integer pageNum,
                                                           @RequestParam(defaultValue = "10") Integer pageSize) {
        return Result.success(homeFeedingService.adminPendingReviews(pageNum, pageSize));
    }

    @PostMapping("/admin/review/{id}/audit")
    @Operation(summary = "审核服务评价：通过展示或隐藏")
    @RequireRole(3)
    public Result<?> auditReview(@PathVariable Long id,
                                 @RequestBody ServiceReviewAuditRequest req,
                                 HttpServletRequest request) {
        homeFeedingService.auditServiceReview(id, uid(request), req);
        return Result.success();
    }

    // ==================== 工具 ====================

    /**
     * 逐张校验已上传的猫咪照片。路径不是 /uploads 开头或文件缺失时跳过，
     * 微信接口异常按 fail-open 放行（与现有拍照入口一致），命中违规必须拒绝。
     */
    private void checkPhotos(List<String> photos) {
        if (photos == null || photos.isEmpty()) {
            return;
        }
        File root = new File(uploadPath).getAbsoluteFile();
        for (String url : photos) {
            if (url == null || !url.startsWith("/uploads/")) {
                continue;
            }
            File file = new File(root, url.substring("/uploads/".length()));
            if (!file.exists() || !file.isFile()) {
                continue;
            }
            try {
                byte[] bytes = Files.readAllBytes(file.toPath());
                // 微信 img_sec_check 上限 2M，超限跳过由前端压缩兜底
                if (bytes.length > 2 * 1024 * 1024) {
                    continue;
                }
                if (!contentSecurityService.checkImage(bytes)) {
                    throw new BusinessException(ResultCode.CONTENT_RISKY.getCode(),
                            "照片未通过内容安全检查，请更换后重试");
                }
            } catch (BusinessException be) {
                throw be;
            } catch (Exception e) {
                log.warn("上门喂养照片安全检查异常，放行并记录: {}", e.getMessage());
            }
        }
    }

    private Long uid(HttpServletRequest request) {
        Long userId = (Long) request.getAttribute(AuthInterceptor.USER_ID_ATTR);
        if (userId == null) {
            throw new BusinessException(ResultCode.UNAUTHORIZED);
        }
        return userId;
    }

    private String clientIp(HttpServletRequest request) {
        String ip = request.getHeader("X-Forwarded-For");
        if (ip != null && !ip.isEmpty() && !"unknown".equalsIgnoreCase(ip)) {
            int comma = ip.indexOf(',');
            return comma > 0 ? ip.substring(0, comma).trim() : ip.trim();
        }
        ip = request.getHeader("X-Real-IP");
        if (ip != null && !ip.isEmpty() && !"unknown".equalsIgnoreCase(ip)) {
            return ip.trim();
        }
        return request.getRemoteAddr();
    }
}
