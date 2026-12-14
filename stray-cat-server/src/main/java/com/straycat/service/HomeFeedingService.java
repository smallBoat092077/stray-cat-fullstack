package com.straycat.service;

import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.straycat.request.HomeFeedingApplyRequest;
import com.straycat.request.HomeFeedingDecideRequest;
import com.straycat.request.HomeFeedingOrderRequest;
import com.straycat.request.HomeFeedingReviewRequest;
import com.straycat.request.ServiceReviewAuditRequest;
import com.straycat.request.ServiceReviewRequest;
import com.straycat.vo.HomeFeedingApplicationVO;
import com.straycat.vo.HomeFeedingContactVO;
import com.straycat.vo.HomeFeedingOrderVO;
import com.straycat.vo.HomeFeedingVolunteerAdminVO;
import com.straycat.vo.ServiceReviewAdminVO;
import com.straycat.vo.VolunteerProfileVO;
import com.straycat.vo.VolunteerServiceReviewVO;

import java.util.List;

/**
 * 上门喂养。P0 核心闭环。
 *
 * 隐私：联系方式只在 viewContact 这一个出口解密返回，且必须通过鉴权 + 写审计。
 */
public interface HomeFeedingService {

    /** 猫主发布订单，冻结猫粮 */
    Long publish(Long ownerId, HomeFeedingOrderRequest req);

    /** 我的订单（猫主视角） */
    Page<HomeFeedingOrderVO> myOrders(Long ownerId, Integer status, int pageNum, int pageSize);

    /** 可接单列表（志愿者视角，已排除被拉黑的猫主） */
    /**
     * 可接单列表。
     *
     * <p>区域条件为空串/null 视为不过滤；只传 cityCode 即「全市」，传 districtCode 即「某区」。
     * 区域来自订单发布时的省市区编码，因此与前端 region-picker 的口径完全一致。
     */
    Page<HomeFeedingOrderVO> availableOrders(Long volunteerId, int pageNum, int pageSize,
                                             String provinceCode, String cityCode, String districtCode);

    /** 我申请过的单（志愿者视角） */
    Page<HomeFeedingOrderVO> myApplied(Long volunteerId, int pageNum, int pageSize);

    /** 订单详情，按查看者身份裁剪字段 */
    HomeFeedingOrderVO detail(Long orderId, Long viewerId);

    /** 某订单的申请列表，仅猫主与管理员可看 */
    List<HomeFeedingApplicationVO> applicationsOfOrder(Long orderId, Long viewerId);

    /** 志愿者申请接单 */
    Long apply(Long orderId, Long volunteerId, HomeFeedingApplyRequest req);

    /** 猫主同意/拒绝某条申请 */
    void decide(Long applicationId, Long ownerId, HomeFeedingDecideRequest req);

    /** 管理员审核申请 */
    void reviewApplication(Long applicationId, Long reviewerId, HomeFeedingReviewRequest req);

    /** 获取完整联系方式（唯一出口，写审计） */
    HomeFeedingContactVO viewContact(Long orderId, Long viewerId, String ip);

    /** 志愿者完成上门，订单转待评价 */
    void complete(Long orderId, Long volunteerId);

    /** 猫主确认完成 */
    void finish(Long orderId, Long ownerId);

    /** 猫主取消订单，必要时返还猫粮 */
    void cancel(Long orderId, Long ownerId);

    /** 管理员直接授予/撤销上门接单权限；同时写一条申请留痕，保证权限来源可追溯 */
    void grantPermission(Long userId, boolean enabled, Long operatorId, String reason);

    /** 管理员：待审核申请列表 */
    Page<HomeFeedingApplicationVO> adminPendingApplications(int pageNum, int pageSize);

    /** 管理员：全部订单 */
    Page<HomeFeedingOrderVO> adminOrders(int pageNum, int pageSize, Integer status);

    /**
     * 管理员：志愿者上门喂养权限审核列表。
     *
     * @param keyword     昵称/账号模糊搜索
     * @param onlyGranted true 只看已授权，false 只看未授权，null 全部
     */
    Page<HomeFeedingVolunteerAdminVO> adminVolunteers(String keyword, Boolean onlyGranted, int pageNum, int pageSize);

    // ==================== P1 服务评价 ====================

    /**
     * 猫主评价本次服务。每单仅一次、不可修改，进入待评价后 7 天内有效。
     * 文字先落 status=0 待审，不即时公开。
     */
    void submitServiceReview(Long orderId, Long ownerId, ServiceReviewRequest req);

    /** 猫主查看自己在某订单下提交的评价（含审核状态），无则返回 null */
    VolunteerServiceReviewVO myReviewOfOrder(Long orderId, Long ownerId);

    /** 志愿者公开服务档案：次数、信用、评分与已通过审核的评价分页 */
    VolunteerProfileVO volunteerProfile(Long volunteerId, int pageNum, int pageSize);

    /** 管理员：待审核评价列表（status=0） */
    Page<ServiceReviewAdminVO> adminPendingReviews(int pageNum, int pageSize);

    /** 管理员：通过或隐藏一条评价 */
    void auditServiceReview(Long reviewId, Long reviewerId, ServiceReviewAuditRequest req);
}
