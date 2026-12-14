package com.straycat.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.straycat.common.ResultCode;
import com.straycat.entity.FeedingTask;
import com.straycat.entity.HomeFeedingApplication;
import com.straycat.entity.HomeFeedingContactAudit;
import com.straycat.entity.HomeFeedingOrder;
import com.straycat.entity.HomeFeedingPermissionApply;
import com.straycat.entity.SysUser;
import com.straycat.entity.UserBlockVolunteer;
import com.straycat.entity.VolunteerServiceReview;
import com.straycat.exception.BusinessException;
import com.straycat.mapper.FeedingTaskMapper;
import com.straycat.mapper.HomeFeedingApplicationMapper;
import com.straycat.mapper.HomeFeedingContactAuditMapper;
import com.straycat.mapper.HomeFeedingOrderMapper;
import com.straycat.mapper.HomeFeedingPermissionApplyMapper;
import com.straycat.mapper.SysUserMapper;
import com.straycat.mapper.UserBlockVolunteerMapper;
import com.straycat.mapper.VolunteerServiceReviewMapper;
import com.straycat.request.HomeFeedingApplyRequest;
import com.straycat.request.HomeFeedingDecideRequest;
import com.straycat.request.HomeFeedingOrderRequest;
import com.straycat.request.HomeFeedingReviewRequest;
import com.straycat.request.ServiceReviewAuditRequest;
import com.straycat.request.ServiceReviewRequest;
import com.straycat.service.CoinService;
import com.straycat.service.ContentSecurityService;
import com.straycat.service.HomeFeedingPermissionService;
import com.straycat.service.HomeFeedingService;
import com.straycat.service.RegionNameResolver;
import com.straycat.util.ContactCipher;
import com.straycat.util.RegionMatcher;
import com.straycat.util.ReviewRules;
import com.straycat.vo.HomeFeedingApplicationVO;
import com.straycat.vo.HomeFeedingContactVO;
import com.straycat.vo.HomeFeedingOrderVO;
import com.straycat.vo.HomeFeedingVolunteerAdminVO;
import com.straycat.vo.ServiceReviewAdminVO;
import com.straycat.vo.VolunteerProfileVO;
import com.straycat.vo.VolunteerServiceReviewVO;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.stream.Collectors;

@Slf4j
@Service
@RequiredArgsConstructor
public class HomeFeedingServiceImpl implements HomeFeedingService {

    private static final int ROLE_ADMIN = 3;
    private static final int ROLE_VOLUNTEER = 1;

    private final HomeFeedingOrderMapper orderMapper;
    private final HomeFeedingApplicationMapper applicationMapper;
    private final HomeFeedingPermissionApplyMapper permissionApplyMapper;
    private final HomeFeedingContactAuditMapper auditMapper;
    private final VolunteerServiceReviewMapper reviewMapper;
    private final UserBlockVolunteerMapper blockMapper;
    private final SysUserMapper sysUserMapper;
    private final FeedingTaskMapper feedingTaskMapper;
    private final CoinService coinService;
    private final ContactCipher contactCipher;
    private final HomeFeedingPermissionService permissionService;
    private final ContentSecurityService contentSecurityService;
    private final RegionNameResolver regionNameResolver;
    private final JdbcTemplate jdbcTemplate;

    private static final String IDEM_PUBLISH = "PUBLISH";
    private static final String IDEM_REVIEW = "REVIEW";

    @Value("${home-feeding.publish-coin:100}")
    private int publishCoin;

    @Value("${home-feeding.max-active-orders:3}")
    private int maxActiveOrders;

    // ==================== 写操作幂等 ====================

    /**
     * 尝试占用幂等键。返回占位结果：
     * claimed=true 且 resultRef=null → 首次请求，拿到锁，继续执行业务；
     * claimed=false 且 resultRef!=null → 之前已成功，直接返回该结果（重放，不再执行业务）；
     * 若 key 为空则视为不启用幂等，永远放行。
     *
     * 并发/重试时唯一键冲突：对方事务提交后本方法能读到 resultRef；
     * 若对方尚未提交（resultRef 仍空），短暂重试等待其落定。
     */
    private IdemResult tryClaim(String key, Long userId, String bizType) {
        if (key == null || key.trim().isEmpty()) {
            return IdemResult.first(); // 未传幂等键：保持旧行为，照常执行
        }
        key = key.trim();
        for (int attempt = 0; attempt < 20; attempt++) {
            try {
                jdbcTemplate.update(
                        "INSERT INTO home_feeding_idempotency (idempotency_key, user_id, biz_type) VALUES (?, ?, ?)",
                        key, userId, bizType);
                return IdemResult.first(); // 拿到锁，本次执行业务
            } catch (DuplicateKeyException e) {
                // 键已存在：若对方已回填结果，直接重放；否则短暂等待其提交
                String ref = jdbcTemplate.query(
                        "SELECT result_ref FROM home_feeding_idempotency WHERE idempotency_key = ?",
                        rs -> rs.next() ? rs.getString(1) : null, key);
                if (ref != null) {
                    return IdemResult.replay(ref);
                }
                try {
                    Thread.sleep(80);
                } catch (InterruptedException ie) {
                    Thread.currentThread().interrupt();
                    break;
                }
            }
        }
        throw new BusinessException(ResultCode.SYSTEM_ERROR.getCode(), "请求正在处理中，请稍后重试");
    }

    /** 回填幂等键的业务结果，供后续重放直接返回。 */
    private void markIdempotentDone(String key, String resultRef) {
        if (key == null || key.trim().isEmpty()) {
            return;
        }
        jdbcTemplate.update(
                "UPDATE home_feeding_idempotency SET result_ref = ? WHERE idempotency_key = ?",
                resultRef, key);
    }

    static final class IdemResult {
        final boolean first;
        final String resultRef;

        IdemResult(boolean first, String resultRef) {
            this.first = first;
            this.resultRef = resultRef;
        }

        static IdemResult first() {
            return new IdemResult(true, null);
        }

        static IdemResult replay(String resultRef) {
            return new IdemResult(false, resultRef);
        }
    }

    // ==================== 猫主侧 ====================

    @Override
    @Transactional(rollbackFor = Exception.class)
    public Long publish(Long ownerId, HomeFeedingOrderRequest req) {
        if (req == null) {
            throw param("参数缺失");
        }
        if (isBlank(req.getCatName())) {
            throw param("请填写猫咪名称");
        }
        if (isBlank(req.getAddressHint())) {
            throw param("请填写喂养地址");
        }
        if (isBlank(req.getContactValue())) {
            throw param("请填写微信号或手机号");
        }
        if (req.getContactType() == null || (req.getContactType() != 1 && req.getContactType() != 2)) {
            throw param("联系方式类型不合法");
        }
        if (req.getContactType() == 2 && !ContactCipher.isPhone(req.getContactValue())) {
            throw param("手机号格式不正确");
        }
        // 描述里不许夹带联系方式：既防绕过，也符合"联系方式只在审核后披露"的约定
        assertNoContactLeak(req.getPersonality());
        assertNoContactLeak(req.getHealthNote());
        if (!contactCipher.available()) {
            // 宁可不发布，也不能明文落库
            throw new BusinessException(ResultCode.SYSTEM_ERROR.getCode(), "联系方式加密未配置，暂时无法发布，请联系管理员");
        }

        // 幂等：重试/并发时撞占位键则直接返回上次结果，绝不重复扣粮
        IdemResult claim = tryClaim(req.getIdempotencyKey(), ownerId, IDEM_PUBLISH);
        if (!claim.first) {
            try {
                return Long.valueOf(claim.resultRef);
            } catch (NumberFormatException ex) {
                throw new BusinessException(ResultCode.SYSTEM_ERROR.getCode(), "请求正在处理中，请稍后重试");
            }
        }

        long active = orderMapper.selectCount(new LambdaQueryWrapper<HomeFeedingOrder>()
                .eq(HomeFeedingOrder::getOwnerId, ownerId)
                .in(HomeFeedingOrder::getStatus,
                        HomeFeedingOrder.STATUS_OPEN,
                        HomeFeedingOrder.STATUS_PENDING_OWNER,
                        HomeFeedingOrder.STATUS_PENDING_REVIEW,
                        HomeFeedingOrder.STATUS_SERVING));
        if (active >= maxActiveOrders) {
            throw param("你还有 " + active + " 个进行中的订单，请先完成或取消后再发布");
        }

        HomeFeedingOrder order = new HomeFeedingOrder();
        order.setOwnerId(ownerId);
        order.setCatName(req.getCatName().trim());
        order.setCatPhotos(joinPhotos(req.getCatPhotos()));
        order.setVaccinated(req.getVaccinated() == null ? 2 : req.getVaccinated());
        order.setCatAgeMonths(req.getCatAgeMonths());
        order.setPersonality(req.getPersonality());
        order.setFedBefore(req.getFedBefore() == null ? 0 : req.getFedBefore());
        order.setHealthNote(req.getHealthNote());
        // 区域编码：新版小程序直接传；老版本或手输地址则由地址文本反推。
        // 不补这一步，订单的 province/city/district 为空，「可接单」按城市/区域筛选永远查不到这单。
        String provinceCode = trimToNull(req.getProvinceCode());
        String cityCode = trimToNull(req.getCityCode());
        String districtCode = trimToNull(req.getDistrictCode());
        if (provinceCode == null && cityCode == null && districtCode == null) {
            RegionMatcher.Codes codes = regionNameResolver.resolve(addressTextOf(req));
            if (codes != null) {
                provinceCode = codes.provinceCode;
                cityCode = codes.cityCode;
                districtCode = codes.districtCode;
            }
        }
        order.setProvinceCode(provinceCode);
        order.setCityCode(cityCode);
        order.setDistrictCode(districtCode);
        order.setAddressHint(req.getAddressHint().trim());
        if (!isBlank(req.getAddressDetail())) {
            order.setAddressDetailEnc(contactCipher.encrypt(req.getAddressDetail().trim()));
        }
        order.setLatitude(req.getLatitude());
        order.setLongitude(req.getLongitude());
        order.setContactType(req.getContactType());
        order.setContactEnc(contactCipher.encrypt(req.getContactValue().trim()));
        order.setContactMasked(ContactCipher.mask(req.getContactValue()));
        order.setServiceStart(req.getServiceStart());
        order.setServiceEnd(req.getServiceEnd());
        order.setFeedTimesPerDay(req.getFeedTimesPerDay() == null ? 1 : Math.max(1, req.getFeedTimesPerDay()));
        order.setReferencePrice(req.getReferencePrice());
        order.setCoinFrozen(publishCoin);
        order.setStatus(HomeFeedingOrder.STATUS_OPEN);
        order.setCreatedAt(LocalDateTime.now());
        order.setUpdatedAt(LocalDateTime.now());
        orderMapper.insert(order);

        // 冻结猫粮：余额不足会抛异常并回滚上面的插入（幂等占位也一并回滚，允许重试）
        coinService.spend(ownerId, publishCoin, CoinService.BIZ_HOME_FEED_PUBLISH,
                order.getId(), "发布上门喂养订单");
        markIdempotentDone(req.getIdempotencyKey(), String.valueOf(order.getId()));
        return order.getId();
    }

    @Override
    public Page<HomeFeedingOrderVO> myOrders(Long ownerId, Integer status, int pageNum, int pageSize) {
        LambdaQueryWrapper<HomeFeedingOrder> wrapper = new LambdaQueryWrapper<HomeFeedingOrder>()
                .eq(HomeFeedingOrder::getOwnerId, ownerId)
                .orderByDesc(HomeFeedingOrder::getCreatedAt);
        if (status != null) {
            wrapper.eq(HomeFeedingOrder::getStatus, status);
        }
        Page<HomeFeedingOrder> page = orderMapper.selectPage(new Page<>(pageNum, pageSize), wrapper);
        return convertOrders(page, ownerId, 0);
    }

    @Override
    public HomeFeedingOrderVO detail(Long orderId, Long viewerId) {
        HomeFeedingOrder order = requireOrder(orderId);
        // 超时未评价的订单在读时收口，避免永远停在「待评价」
        settleIfReviewExpired(order);
        SysUser viewer = viewerId == null ? null : sysUserMapper.selectById(viewerId);
        int role = roleOf(viewer);
        HomeFeedingOrderVO vo = toVO(order, viewerId, role, true);
        boolean isOwner = viewerId != null && viewerId.equals(order.getOwnerId());
        if (isOwner) {
            fillReviewInfo(vo, order);
        }
        if (isOwner || role >= ROLE_ADMIN) {
            vo.setApplications(toApplicationVOs(applicationMapper.selectList(
                    new LambdaQueryWrapper<HomeFeedingApplication>()
                            .eq(HomeFeedingApplication::getOrderId, orderId)
                            .orderByDesc(HomeFeedingApplication::getCreatedAt)), orderId));
        } else if (viewerId != null) {
            // 志愿者只看自己的那条申请，用于展示申请状态；不暴露其他申请者
            vo.setApplications(toApplicationVOs(applicationMapper.selectList(
                    new LambdaQueryWrapper<HomeFeedingApplication>()
                            .eq(HomeFeedingApplication::getOrderId, orderId)
                            .eq(HomeFeedingApplication::getVolunteerId, viewerId)), orderId));
        }
        return vo;
    }

    @Override
    public void cancel(Long orderId, Long ownerId) {
        HomeFeedingOrder order = requireOrder(orderId);
        if (!order.getOwnerId().equals(ownerId)) {
            throw forbidden("无权操作该订单");
        }
        if (order.getStatus() != HomeFeedingOrder.STATUS_OPEN
                && order.getStatus() != HomeFeedingOrder.STATUS_PENDING_OWNER
                && order.getStatus() != HomeFeedingOrder.STATUS_PENDING_REVIEW) {
            throw param("订单已进入服务，取消请联系管理员");
        }
        order.setStatus(HomeFeedingOrder.STATUS_CANCELED);
        order.setUpdatedAt(LocalDateTime.now());
        orderMapper.updateById(order);
        refundIfNeeded(order);
    }

    @Override
    public void finish(Long orderId, Long ownerId) {
        HomeFeedingOrder order = requireOrder(orderId);
        if (!order.getOwnerId().equals(ownerId)) {
            throw forbidden("无权操作该订单");
        }
        if (order.getStatus() != HomeFeedingOrder.STATUS_TO_REVIEW) {
            throw param("当前状态不能确认完成");
        }
        order.setStatus(HomeFeedingOrder.STATUS_DONE);
        if (order.getFinishedAt() == null) {
            order.setFinishedAt(LocalDateTime.now());
        }
        order.setUpdatedAt(LocalDateTime.now());
        orderMapper.updateById(order);
    }

    // ==================== 志愿者侧 ====================

    @Override
    public Page<HomeFeedingOrderVO> availableOrders(Long volunteerId, int pageNum, int pageSize,
                                                    String provinceCode, String cityCode, String districtCode) {
        SysUser volunteer = requireUser(volunteerId);
        if (roleOf(volunteer) < ROLE_VOLUNTEER) {
            throw forbidden("仅志愿者可查看可接单列表");
        }
        if (volunteer.getCanHomeFeeding() == null || volunteer.getCanHomeFeeding() != 1) {
            throw forbidden("尚未开通上门喂养权限");
        }
        List<Long> blockedOwners = blockMapper.selectList(new LambdaQueryWrapper<UserBlockVolunteer>()
                        .eq(UserBlockVolunteer::getVolunteerId, volunteerId))
                .stream().map(UserBlockVolunteer::getOwnerId).collect(Collectors.toList());

        String province = trimToNull(provinceCode);
        String city = trimToNull(cityCode);
        String district = trimToNull(districtCode);

        LambdaQueryWrapper<HomeFeedingOrder> wrapper = new LambdaQueryWrapper<HomeFeedingOrder>()
                .in(HomeFeedingOrder::getStatus,
                        HomeFeedingOrder.STATUS_OPEN, HomeFeedingOrder.STATUS_PENDING_OWNER)
                .ne(HomeFeedingOrder::getOwnerId, volunteerId)
                // 区域筛选：区 > 市 > 省，逐级收窄；旧订单没有编码时不会命中筛选，属预期
                .eq(district != null, HomeFeedingOrder::getDistrictCode, district)
                .eq(city != null, HomeFeedingOrder::getCityCode, city)
                .eq(province != null, HomeFeedingOrder::getProvinceCode, province)
                .orderByDesc(HomeFeedingOrder::getCreatedAt);
        if (!blockedOwners.isEmpty()) {
            wrapper.notIn(HomeFeedingOrder::getOwnerId, blockedOwners);
        }
        Page<HomeFeedingOrder> page = orderMapper.selectPage(new Page<>(pageNum, pageSize), wrapper);
        // 列表统一脱敏
        return convertOrders(page, volunteerId, roleOf(volunteer));
    }

    /** 拼出用于解析行政区的地址文本：选点完整地址 + 小区名（后者常含区名，可提高命中率） */
    private String addressTextOf(HomeFeedingOrderRequest req) {
        String full = trimToNull(req.getAddressText());
        String hint = trimToNull(req.getAddressHint());
        if (full == null) {
            return hint;
        }
        if (hint == null) {
            return full;
        }
        return full + " " + hint;
    }

    private String trimToNull(String value) {
        if (value == null) {
            return null;
        }
        String v = value.trim();
        return v.isEmpty() ? null : v;
    }

    @Override
    public Page<HomeFeedingOrderVO> myApplied(Long volunteerId, int pageNum, int pageSize) {
        Page<HomeFeedingApplication> appPage = applicationMapper.selectPage(
                new Page<>(pageNum, pageSize),
                new LambdaQueryWrapper<HomeFeedingApplication>()
                        .eq(HomeFeedingApplication::getVolunteerId, volunteerId)
                        .orderByDesc(HomeFeedingApplication::getCreatedAt));
        List<HomeFeedingOrderVO> list = new ArrayList<>();
        for (HomeFeedingApplication app : appPage.getRecords()) {
            HomeFeedingOrder order = orderMapper.selectById(app.getOrderId());
            if (order == null) {
                continue;
            }
            HomeFeedingOrderVO vo = toVO(order, volunteerId, roleOf(requireUser(volunteerId)), false);
            vo.setAppliedByMe(true);
            list.add(vo);
        }
        Page<HomeFeedingOrderVO> result = new Page<>(appPage.getCurrent(), appPage.getSize(), appPage.getTotal());
        result.setRecords(list);
        return result;
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public Long apply(Long orderId, Long volunteerId, HomeFeedingApplyRequest req) {
        SysUser volunteer = requireUser(volunteerId);
        if (roleOf(volunteer) < ROLE_VOLUNTEER) {
            throw forbidden("仅志愿者可申请接单");
        }
        if (volunteer.getCanHomeFeeding() == null || volunteer.getCanHomeFeeding() != 1) {
            throw forbidden("尚未开通上门喂养权限，请联系管理员");
        }
        HomeFeedingOrder order = requireOrder(orderId);
        if (order.getOwnerId().equals(volunteerId)) {
            throw param("不能申请自己发布的订单");
        }
        if (order.getStatus() != HomeFeedingOrder.STATUS_OPEN
                && order.getStatus() != HomeFeedingOrder.STATUS_PENDING_OWNER) {
            throw param("该订单当前不接受申请");
        }
        long blocked = blockMapper.selectCount(new LambdaQueryWrapper<UserBlockVolunteer>()
                .eq(UserBlockVolunteer::getOwnerId, order.getOwnerId())
                .eq(UserBlockVolunteer::getVolunteerId, volunteerId));
        if (blocked > 0) {
            throw forbidden("该用户已拒绝过你的申请，无法再次申请");
        }

        HomeFeedingApplication app = new HomeFeedingApplication();
        app.setOrderId(orderId);
        app.setVolunteerId(volunteerId);
        app.setStatus(HomeFeedingApplication.STATUS_PENDING);
        app.setMessage(req == null ? null : req.getMessage());
        app.setCreatedAt(LocalDateTime.now());
        app.setUpdatedAt(LocalDateTime.now());
        try {
            applicationMapper.insert(app);
        } catch (DuplicateKeyException e) {
            throw param("你已申请过该订单，请勿重复提交");
        }

        if (order.getStatus() == HomeFeedingOrder.STATUS_OPEN) {
            order.setStatus(HomeFeedingOrder.STATUS_PENDING_OWNER);
            order.setUpdatedAt(LocalDateTime.now());
            orderMapper.updateById(order);
        }
        return app.getId();
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void complete(Long orderId, Long volunteerId) {
        HomeFeedingOrder order = requireOrder(orderId);
        if (order.getAssignedVolunteerId() == null || !order.getAssignedVolunteerId().equals(volunteerId)) {
            throw forbidden("只有接单志愿者可以完成打卡");
        }
        if (order.getStatus() != HomeFeedingOrder.STATUS_SERVING) {
            throw param("当前状态不能完成");
        }
        order.setStatus(HomeFeedingOrder.STATUS_TO_REVIEW);
        // 进入待评价即开始计算 7 天评价时限
        order.setFinishedAt(LocalDateTime.now());
        order.setUpdatedAt(LocalDateTime.now());
        orderMapper.updateById(order);
    }

    // ==================== 猫主决策 ====================

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void decide(Long applicationId, Long ownerId, HomeFeedingDecideRequest req) {
        HomeFeedingApplication app = requireApplication(applicationId);
        HomeFeedingOrder order = requireOrder(app.getOrderId());
        if (!order.getOwnerId().equals(ownerId)) {
            throw forbidden("无权操作该申请");
        }
        if (app.getStatus() != HomeFeedingApplication.STATUS_PENDING) {
            throw param("该申请已处理，请刷新");
        }
        if (order.getStatus() != HomeFeedingOrder.STATUS_PENDING_OWNER
                && order.getStatus() != HomeFeedingOrder.STATUS_OPEN) {
            throw param("订单状态已变化，请刷新");
        }

        boolean approve = req != null && Boolean.TRUE.equals(req.getApprove());
        app.setDecidedAt(LocalDateTime.now());
        app.setUpdatedAt(LocalDateTime.now());

        if (approve) {
            app.setStatus(HomeFeedingApplication.STATUS_OWNER_AGREED);
            applicationMapper.updateById(app);
            order.setStatus(HomeFeedingOrder.STATUS_PENDING_REVIEW);
            order.setApplicationId(app.getId());
            order.setUpdatedAt(LocalDateTime.now());
            orderMapper.updateById(order);
            // 同一订单其余待处理申请落选（不拉黑）
            HomeFeedingApplication lost = new HomeFeedingApplication();
            lost.setStatus(HomeFeedingApplication.STATUS_LOST);
            lost.setUpdatedAt(LocalDateTime.now());
            applicationMapper.update(lost, new LambdaUpdateWrapper<HomeFeedingApplication>()
                    .eq(HomeFeedingApplication::getOrderId, order.getId())
                    .eq(HomeFeedingApplication::getStatus, HomeFeedingApplication.STATUS_PENDING)
                    .ne(HomeFeedingApplication::getId, app.getId()));
        } else {
            app.setStatus(HomeFeedingApplication.STATUS_OWNER_REJECTED);
            applicationMapper.updateById(app);
            // 写拉黑：该猫主之后所有订单都不可再申请
            blockVolunteer(order.getOwnerId(), app.getVolunteerId(), order.getId(), req == null ? null : req.getReason());
            // 还有其它待处理申请就留在 1，否则回到 0
            long remaining = applicationMapper.selectCount(new LambdaQueryWrapper<HomeFeedingApplication>()
                    .eq(HomeFeedingApplication::getOrderId, order.getId())
                    .eq(HomeFeedingApplication::getStatus, HomeFeedingApplication.STATUS_PENDING));
            order.setStatus(remaining > 0
                    ? HomeFeedingOrder.STATUS_PENDING_OWNER : HomeFeedingOrder.STATUS_OPEN);
            order.setUpdatedAt(LocalDateTime.now());
            orderMapper.updateById(order);
        }
    }

    // ==================== 管理员 ====================

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void reviewApplication(Long applicationId, Long reviewerId, HomeFeedingReviewRequest req) {
        HomeFeedingApplication app = requireApplication(applicationId);
        HomeFeedingOrder order = requireOrder(app.getOrderId());
        if (app.getStatus() != HomeFeedingApplication.STATUS_OWNER_AGREED) {
            throw param("该申请不在待审核状态");
        }
        boolean approve = req != null && Boolean.TRUE.equals(req.getApprove());
        app.setReviewerId(reviewerId);
        app.setReviewedAt(LocalDateTime.now());
        app.setReviewComment(req == null ? null : req.getComment());
        app.setUpdatedAt(LocalDateTime.now());

        if (approve) {
            app.setStatus(HomeFeedingApplication.STATUS_APPROVED);
            applicationMapper.updateById(app);
            order.setStatus(HomeFeedingOrder.STATUS_SERVING);
            order.setAssignedVolunteerId(app.getVolunteerId());
            order.setUpdatedAt(LocalDateTime.now());
            orderMapper.updateById(order);
        } else {
            app.setStatus(HomeFeedingApplication.STATUS_REVIEW_REJECTED);
            applicationMapper.updateById(app);
            // 订单回到待处理，并把此前落选的申请恢复，让猫主可以重选
            order.setStatus(HomeFeedingOrder.STATUS_PENDING_OWNER);
            order.setApplicationId(null);
            order.setUpdatedAt(LocalDateTime.now());
            orderMapper.updateById(order);
            HomeFeedingApplication restore = new HomeFeedingApplication();
            restore.setStatus(HomeFeedingApplication.STATUS_PENDING);
            restore.setUpdatedAt(LocalDateTime.now());
            applicationMapper.update(restore, new LambdaUpdateWrapper<HomeFeedingApplication>()
                    .eq(HomeFeedingApplication::getOrderId, order.getId())
                    .eq(HomeFeedingApplication::getStatus, HomeFeedingApplication.STATUS_LOST));
        }
    }

    @Override
    public Page<HomeFeedingApplicationVO> adminPendingApplications(int pageNum, int pageSize) {
        Page<HomeFeedingApplication> page = applicationMapper.selectPage(
                new Page<>(pageNum, pageSize),
                new LambdaQueryWrapper<HomeFeedingApplication>()
                        .eq(HomeFeedingApplication::getStatus, HomeFeedingApplication.STATUS_OWNER_AGREED)
                        .orderByAsc(HomeFeedingApplication::getCreatedAt));
        Page<HomeFeedingApplicationVO> result = new Page<>(page.getCurrent(), page.getSize(), page.getTotal());
        result.setRecords(toApplicationVOs(page.getRecords(), null));
        return result;
    }

    @Override
    public Page<HomeFeedingOrderVO> adminOrders(int pageNum, int pageSize, Integer status) {
        LambdaQueryWrapper<HomeFeedingOrder> wrapper = new LambdaQueryWrapper<HomeFeedingOrder>()
                .orderByDesc(HomeFeedingOrder::getCreatedAt);
        if (status != null) {
            wrapper.eq(HomeFeedingOrder::getStatus, status);
        }
        Page<HomeFeedingOrder> page = orderMapper.selectPage(new Page<>(pageNum, pageSize), wrapper);
        return convertOrders(page, null, ROLE_ADMIN);
    }

    @Override
    public Page<HomeFeedingVolunteerAdminVO> adminVolunteers(String keyword, Boolean onlyGranted,
                                                             int pageNum, int pageSize) {
        LambdaQueryWrapper<SysUser> wrapper = new LambdaQueryWrapper<SysUser>()
                .ge(SysUser::getRole, ROLE_VOLUNTEER)
                .orderByDesc(SysUser::getId);
        if (keyword != null && !keyword.isBlank()) {
            String trimmed = keyword.trim();
            wrapper.and(w -> w.like(SysUser::getNickname, trimmed).or().like(SysUser::getUsername, trimmed));
        }
        if (onlyGranted != null) {
            wrapper.eq(SysUser::getCanHomeFeeding, Boolean.TRUE.equals(onlyGranted) ? 1 : 0);
        }
        Page<SysUser> raw = sysUserMapper.selectPage(new Page<>(pageNum, pageSize), wrapper);

        Page<HomeFeedingVolunteerAdminVO> result =
                new Page<>(raw.getCurrent(), raw.getSize(), raw.getTotal());
        List<HomeFeedingVolunteerAdminVO> list = new ArrayList<>();
        for (SysUser user : raw.getRecords()) {
            HomeFeedingVolunteerAdminVO vo = new HomeFeedingVolunteerAdminVO();
            vo.setUserId(user.getId());
            vo.setNickname(user.getNickname());
            vo.setAvatar(user.getAvatarUrl());
            vo.setRole(user.getRole());
            vo.setCreditScore(user.getCreditScore());
            vo.setVolunteerLevel(user.getVolunteerLevel());
            vo.setStatus(user.getStatus());
            vo.setCreatedAt(user.getCreatedAt());
            vo.setCanHomeFeeding(user.getCanHomeFeeding() != null && user.getCanHomeFeeding() == 1);
            vo.setDoneCount(doneCount(user.getId()));
            vo.setRatingAvg(reviewMapper.avgRating(user.getId()));
            Integer count = reviewMapper.countApproved(user.getId());
            vo.setReviewCount(count == null ? 0 : count);
            list.add(vo);
        }
        result.setRecords(list);
        return result;
    }

    // ==================== P1 服务评价 ====================

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void submitServiceReview(Long orderId, Long ownerId, ServiceReviewRequest req) {
        // 幂等：重试/并发直接返回，不重复写评价、不重复收口订单
        IdemResult claim = tryClaim(req == null ? null : req.getIdempotencyKey(), ownerId, IDEM_REVIEW);
        if (!claim.first) {
            return;
        }
        HomeFeedingOrder order = requireOrder(orderId);
        if (!order.getOwnerId().equals(ownerId)) {
            throw forbidden("只有猫主可以评价本次服务");
        }
        if (order.getAssignedVolunteerId() == null) {
            throw param("该订单没有接单志愿者");
        }
        if (order.getStatus() != HomeFeedingOrder.STATUS_TO_REVIEW
                && order.getStatus() != HomeFeedingOrder.STATUS_DONE) {
            throw param("服务尚未完成，暂不能评价");
        }

        LocalDateTime base = order.getFinishedAt() == null ? order.getUpdatedAt() : order.getFinishedAt();
        if (!ReviewRules.isWithinWindow(base, LocalDateTime.now())) {
            throw param("评价时限已过：服务完成后 " + ReviewRules.WINDOW_DAYS + " 天内可评价");
        }

        if (req == null || req.getRating() == null || req.getRating() < 1 || req.getRating() > 5) {
            throw param("请先给 1-5 星评分");
        }

        // 每单仅一次、不可修改；并发重复提交由 uk_order 唯一索引兜底
        Long exists = reviewMapper.selectCount(new LambdaQueryWrapper<VolunteerServiceReview>()
                .eq(VolunteerServiceReview::getOrderId, orderId));
        if (exists != null && exists > 0) {
            throw param("该订单已评价，提交后不可修改");
        }

        List<String> tags = ReviewRules.normalizeTags(req.getTags());

        String content = ReviewRules.normalizeContent(req.getContent());
        if (!content.isEmpty()) {
            // 评价同样是公开 UGC：既不能夹带联系方式绕过加密通道，也要过微信内容安全
            assertNoContactLeak(content);
            contentSecurityService.check(ownerId, ContentSecurityService.SCENE_COMMENT, content);
        }

        VolunteerServiceReview review = new VolunteerServiceReview();
        review.setOrderId(orderId);
        review.setApplicationId(order.getApplicationId());
        review.setOwnerId(ownerId);
        review.setVolunteerId(order.getAssignedVolunteerId());
        review.setRating(req.getRating());
        review.setTags(tags.isEmpty() ? null : String.join(",", tags));
        review.setContent(content.isEmpty() ? null : content);
        review.setStatus(VolunteerServiceReview.STATUS_PENDING);
        review.setCreatedAt(LocalDateTime.now());
        try {
            reviewMapper.insert(review);
        } catch (DuplicateKeyException e) {
            throw param("该订单已评价，提交后不可修改");
        }

        // 评价即视为服务结束，订单收口，避免长期停在「待评价」
        if (order.getStatus() == HomeFeedingOrder.STATUS_TO_REVIEW) {
            order.setStatus(HomeFeedingOrder.STATUS_DONE);
            if (order.getFinishedAt() == null) {
                order.setFinishedAt(LocalDateTime.now());
            }
            order.setUpdatedAt(LocalDateTime.now());
            orderMapper.updateById(order);
        }
        markIdempotentDone(req.getIdempotencyKey(), String.valueOf(review.getId()));
        log.info("服务评价已提交 orderId={} volunteerId={} rating={} 待审",
                orderId, review.getVolunteerId(), req.getRating());
    }

    @Override
    public VolunteerServiceReviewVO myReviewOfOrder(Long orderId, Long ownerId) {
        HomeFeedingOrder order = requireOrder(orderId);
        if (!order.getOwnerId().equals(ownerId)) {
            throw forbidden("只有猫主可以查看该评价");
        }
        VolunteerServiceReview review = reviewMapper.selectOne(new LambdaQueryWrapper<VolunteerServiceReview>()
                .eq(VolunteerServiceReview::getOrderId, orderId)
                .last("LIMIT 1"));
        return review == null ? null : toReviewVO(review, order.getCatName());
    }

    @Override
    public VolunteerProfileVO volunteerProfile(Long volunteerId, int pageNum, int pageSize) {
        SysUser user = requireUser(volunteerId);
        VolunteerProfileVO vo = new VolunteerProfileVO();
        vo.setUserId(user.getId());
        vo.setNickname(user.getNickname());
        vo.setAvatar(user.getAvatarUrl());
        vo.setDoneCount(doneCount(volunteerId));
        vo.setCreditScore(user.getCreditScore());
        vo.setRatingAvg(reviewMapper.avgRating(volunteerId));
        Integer count = reviewMapper.countApproved(volunteerId);
        vo.setReviewCount(count == null ? 0 : count);
        vo.setCanHomeFeeding(user.getCanHomeFeeding() != null && user.getCanHomeFeeding() == 1);

        // 服务区域/时段：取最近一次通过审核的接单权限申请，猫主据此判断是否覆盖自己所在区
        HomeFeedingPermissionApply approved = latestApprovedApply(volunteerId);
        if (approved != null) {
            vo.setServiceRegions(approved.getServiceRegions());
            vo.setServiceTime(approved.getServiceTime());
        }

        Page<VolunteerServiceReview> page = reviewMapper.selectPage(
                new Page<>(pageNum, pageSize),
                new LambdaQueryWrapper<VolunteerServiceReview>()
                        .eq(VolunteerServiceReview::getVolunteerId, volunteerId)
                        .eq(VolunteerServiceReview::getStatus, VolunteerServiceReview.STATUS_APPROVED)
                        .orderByDesc(VolunteerServiceReview::getCreatedAt));
        Page<VolunteerServiceReviewVO> reviews = new Page<>(page.getCurrent(), page.getSize(), page.getTotal());
        List<VolunteerServiceReviewVO> list = new ArrayList<>();
        for (VolunteerServiceReview review : page.getRecords()) {
            HomeFeedingOrder order = orderMapper.selectById(review.getOrderId());
            list.add(toReviewVO(review, order == null ? null : order.getCatName()));
        }
        reviews.setRecords(list);
        vo.setReviews(reviews);
        return vo;
    }

    @Override
    public Page<ServiceReviewAdminVO> adminPendingReviews(int pageNum, int pageSize) {
        Page<VolunteerServiceReview> page = reviewMapper.selectPage(
                new Page<>(pageNum, pageSize),
                new LambdaQueryWrapper<VolunteerServiceReview>()
                        .eq(VolunteerServiceReview::getStatus, VolunteerServiceReview.STATUS_PENDING)
                        .orderByAsc(VolunteerServiceReview::getCreatedAt));
        Page<ServiceReviewAdminVO> result = new Page<>(page.getCurrent(), page.getSize(), page.getTotal());
        List<ServiceReviewAdminVO> list = new ArrayList<>();
        for (VolunteerServiceReview review : page.getRecords()) {
            list.add(toAdminReviewVO(review));
        }
        result.setRecords(list);
        return result;
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void auditServiceReview(Long reviewId, Long reviewerId, ServiceReviewAuditRequest req) {
        VolunteerServiceReview review = reviewId == null ? null : reviewMapper.selectById(reviewId);
        if (review == null) {
            throw param("评价不存在");
        }
        boolean approve = req != null && Boolean.TRUE.equals(req.getApprove());
        review.setStatus(approve ? VolunteerServiceReview.STATUS_APPROVED : VolunteerServiceReview.STATUS_HIDDEN);
        review.setReviewerId(reviewerId);
        review.setReviewedAt(LocalDateTime.now());
        if (req != null && req.getComment() != null) {
            review.setReviewComment(req.getComment().trim());
        }
        reviewMapper.updateById(review);
        log.info("评价审核 reviewId={} approve={} reviewerId={}", reviewId, approve, reviewerId);
    }

    private VolunteerServiceReviewVO toReviewVO(VolunteerServiceReview review, String catName) {
        VolunteerServiceReviewVO vo = new VolunteerServiceReviewVO();
        vo.setId(review.getId());
        vo.setRating(review.getRating());
        vo.setTags(splitTags(review.getTags()));
        vo.setContent(review.getContent());
        vo.setOwnerLabel(catName == null || catName.trim().isEmpty() ? "猫主" : catName.trim() + "的主人");
        vo.setStatus(review.getStatus());
        vo.setStatusText(reviewStatusText(review.getStatus()));
        vo.setCreatedAt(review.getCreatedAt());
        return vo;
    }

    private ServiceReviewAdminVO toAdminReviewVO(VolunteerServiceReview review) {
        ServiceReviewAdminVO vo = new ServiceReviewAdminVO();
        vo.setId(review.getId());
        vo.setOrderId(review.getOrderId());
        vo.setOwnerId(review.getOwnerId());
        vo.setVolunteerId(review.getVolunteerId());
        vo.setRating(review.getRating());
        vo.setTags(splitTags(review.getTags()));
        vo.setContent(review.getContent());
        vo.setStatus(review.getStatus());
        vo.setStatusText(reviewStatusText(review.getStatus()));
        vo.setReviewComment(review.getReviewComment());
        vo.setReviewedAt(review.getReviewedAt());
        vo.setCreatedAt(review.getCreatedAt());

        HomeFeedingOrder order = orderMapper.selectById(review.getOrderId());
        if (order != null) {
            vo.setCatName(order.getCatName());
        }
        SysUser owner = sysUserMapper.selectById(review.getOwnerId());
        if (owner != null) {
            vo.setOwnerNickname(owner.getNickname());
        }
        SysUser volunteer = sysUserMapper.selectById(review.getVolunteerId());
        if (volunteer != null) {
            vo.setVolunteerNickname(volunteer.getNickname());
        }
        return vo;
    }

    private List<String> splitTags(String tags) {
        if (tags == null || tags.isEmpty()) {
            return new ArrayList<>();
        }
        return Arrays.stream(tags.split(","))
                .map(String::trim)
                .filter(s -> !s.isEmpty())
                .collect(Collectors.toList());
    }

    private String reviewStatusText(Integer status) {
        if (status == null) {
            return "未知";
        }
        switch (status) {
            case VolunteerServiceReview.STATUS_PENDING: return "审核中";
            case VolunteerServiceReview.STATUS_APPROVED: return "已展示";
            case VolunteerServiceReview.STATUS_HIDDEN: return "已隐藏";
            default: return "未知";
        }
    }

    /**
     * 待评价超时收口：超过 7 天仍未评价，且确实没有评价记录，则自动置为已完成。
     * 走「读时懒判定」，不额外引入定时任务。
     */
    private void settleIfReviewExpired(HomeFeedingOrder order) {
        if (order.getStatus() == null || order.getStatus() != HomeFeedingOrder.STATUS_TO_REVIEW) {
            return;
        }
        LocalDateTime base = order.getFinishedAt() == null ? order.getUpdatedAt() : order.getFinishedAt();
        if (ReviewRules.isWithinWindow(base, LocalDateTime.now())) {
            return;
        }
        Long reviewed = reviewMapper.selectCount(new LambdaQueryWrapper<VolunteerServiceReview>()
                .eq(VolunteerServiceReview::getOrderId, order.getId()));
        if (reviewed != null && reviewed > 0) {
            return;
        }
        order.setStatus(HomeFeedingOrder.STATUS_DONE);
        order.setUpdatedAt(LocalDateTime.now());
        orderMapper.updateById(order);
    }

    /**
     * 猫主视角补充评价信息：截止时间、我已提交的评价、此刻能否评价。
     * 只有猫主会调用，所以这里不做额外鉴权。
     */
    private void fillReviewInfo(HomeFeedingOrderVO vo, HomeFeedingOrder order) {
        LocalDateTime base = order.getFinishedAt() == null ? order.getUpdatedAt() : order.getFinishedAt();
        if (base != null) {
            vo.setReviewDeadline(ReviewRules.deadline(base));
        }
        VolunteerServiceReview review = reviewMapper.selectOne(new LambdaQueryWrapper<VolunteerServiceReview>()
                .eq(VolunteerServiceReview::getOrderId, order.getId())
                .last("LIMIT 1"));
        if (review != null) {
            vo.setMyReview(toReviewVO(review, order.getCatName()));
        }
        boolean completed = order.getStatus() == HomeFeedingOrder.STATUS_TO_REVIEW
                || order.getStatus() == HomeFeedingOrder.STATUS_DONE;
        boolean inTime = ReviewRules.isWithinWindow(base, LocalDateTime.now());
        vo.setCanReview(completed && review == null && inTime && order.getAssignedVolunteerId() != null);
    }

    @Override
    public void grantPermission(Long userId, boolean enabled, Long operatorId, String reason) {
        SysUser user = requireUser(userId);
        // 只有志愿者及以上才谈得上接单权限；对普通用户授予是无效配置，直接拦掉避免误操作
        if (enabled && roleOf(user) < ROLE_VOLUNTEER) {
            throw param("该用户还不是志愿者，请先在「志愿者申请审核」中通过其申请");
        }
        if (!enabled && isBlank(reason)) {
            throw param("撤销权限必须填写原因");
        }
        user.setCanHomeFeeding(enabled ? 1 : 0);
        sysUserMapper.updateById(user);
        // 留痕：无论直接授予还是撤销，都写进申请表，保证「谁在什么时候给的权限」可追溯
        permissionService.recordDirectGrant(userId, operatorId, enabled, reason);
        log.info("上门喂养权限变更 userId={} enabled={} operator={}", userId, enabled, operatorId);
    }

    // ==================== 联系方式唯一出口 ====================

    @Override
    public HomeFeedingContactVO viewContact(Long orderId, Long viewerId, String ip) {
        HomeFeedingOrder order = requireOrder(orderId);
        SysUser viewer = requireUser(viewerId);
        int role = roleOf(viewer);

        boolean allowed = viewerId.equals(order.getOwnerId())
                || role >= ROLE_ADMIN
                || (order.getAssignedVolunteerId() != null
                    && order.getAssignedVolunteerId().equals(viewerId)
                    && order.getStatus() >= HomeFeedingOrder.STATUS_SERVING);
        if (!allowed) {
            throw forbidden("无权查看联系方式");
        }

        HomeFeedingContactVO vo = new HomeFeedingContactVO();
        vo.setContactType(order.getContactType());
        vo.setValue(contactCipher.decrypt(order.getContactEnc()));
        vo.setAddressDetail(contactCipher.decrypt(order.getAddressDetailEnc()));

        HomeFeedingContactAudit audit = new HomeFeedingContactAudit();
        audit.setOrderId(orderId);
        audit.setApplicationId(order.getApplicationId());
        audit.setViewerId(viewerId);
        audit.setViewerRole(viewerId.equals(order.getOwnerId()) ? "owner" : (role >= ROLE_ADMIN ? "admin" : "volunteer"));
        audit.setAction(HomeFeedingContactAudit.ACTION_VIEW_CONTACT);
        audit.setIp(ip);
        audit.setCreatedAt(LocalDateTime.now());
        auditMapper.insert(audit);
        return vo;
    }

    @Override
    public List<HomeFeedingApplicationVO> applicationsOfOrder(Long orderId, Long viewerId) {
        HomeFeedingOrder order = requireOrder(orderId);
        SysUser viewer = requireUser(viewerId);
        if (!order.getOwnerId().equals(viewerId) && roleOf(viewer) < ROLE_ADMIN) {
            throw forbidden("无权查看申请列表");
        }
        return toApplicationVOs(applicationMapper.selectList(
                new LambdaQueryWrapper<HomeFeedingApplication>()
                        .eq(HomeFeedingApplication::getOrderId, orderId)
                        .orderByDesc(HomeFeedingApplication::getCreatedAt)), orderId);
    }

    // ==================== 内部工具 ====================

    private void refundIfNeeded(HomeFeedingOrder order) {
        int frozen = order.getCoinFrozen() == null ? 0 : order.getCoinFrozen();
        if (frozen > 0) {
            // grant 按 (userId, bizType, bizId) 幂等，重复取消不会重复返还
            coinService.grant(order.getOwnerId(), frozen, CoinService.BIZ_HOME_FEED_REFUND,
                    order.getId(), "上门喂养订单取消返还");
        }
    }

    private void blockVolunteer(Long ownerId, Long volunteerId, Long orderId, String reason) {
        long exists = blockMapper.selectCount(new LambdaQueryWrapper<UserBlockVolunteer>()
                .eq(UserBlockVolunteer::getOwnerId, ownerId)
                .eq(UserBlockVolunteer::getVolunteerId, volunteerId));
        if (exists > 0) {
            return;
        }
        UserBlockVolunteer block = new UserBlockVolunteer();
        block.setOwnerId(ownerId);
        block.setVolunteerId(volunteerId);
        block.setOrderId(orderId);
        block.setReason(reason);
        block.setCreatedAt(LocalDateTime.now());
        try {
            blockMapper.insert(block);
        } catch (DuplicateKeyException ignored) {
            // 并发下唯一键兜底
        }
    }

    private Page<HomeFeedingOrderVO> convertOrders(Page<HomeFeedingOrder> page, Long viewerId, int role) {
        Page<HomeFeedingOrderVO> result = new Page<>(page.getCurrent(), page.getSize(), page.getTotal());
        List<HomeFeedingOrderVO> list = new ArrayList<>();
        for (HomeFeedingOrder order : page.getRecords()) {
            list.add(toVO(order, viewerId, role, false));
        }
        result.setRecords(list);
        return result;
    }

    /**
     * 转 VO。列表与详情统一走这里，保证 contactEnc 永不出现在响应里。
     */
    private HomeFeedingOrderVO toVO(HomeFeedingOrder order, Long viewerId, int role, boolean withApplications) {
        HomeFeedingOrderVO vo = new HomeFeedingOrderVO();
        vo.setId(order.getId());
        vo.setOwnerId(order.getOwnerId());
        vo.setCatName(order.getCatName());
        vo.setCatPhotos(splitPhotos(order.getCatPhotos()));
        vo.setVaccinated(order.getVaccinated());
        vo.setCatAgeMonths(order.getCatAgeMonths());
        vo.setPersonality(order.getPersonality());
        vo.setFedBefore(order.getFedBefore());
        vo.setHealthNote(order.getHealthNote());
        vo.setProvinceCode(order.getProvinceCode());
        vo.setCityCode(order.getCityCode());
        vo.setDistrictCode(order.getDistrictCode());
        vo.setAddressHint(order.getAddressHint());
        vo.setLatitude(order.getLatitude());
        vo.setLongitude(order.getLongitude());
        vo.setContactType(order.getContactType());
        vo.setContactMasked(order.getContactMasked());
        vo.setServiceStart(order.getServiceStart());
        vo.setServiceEnd(order.getServiceEnd());
        vo.setFeedTimesPerDay(order.getFeedTimesPerDay());
        vo.setReferencePrice(order.getReferencePrice());
        vo.setStatus(order.getStatus());
        vo.setStatusText(statusText(order.getStatus()));
        vo.setAssignedVolunteerId(order.getAssignedVolunteerId());
        vo.setFinishedAt(order.getFinishedAt());
        vo.setCreatedAt(order.getCreatedAt());
        vo.setIsOwner(viewerId != null && viewerId.equals(order.getOwnerId()));
        vo.setCanViewContact(canViewContact(order, viewerId, role));

        SysUser owner = sysUserMapper.selectById(order.getOwnerId());
        if (owner != null) {
            vo.setOwnerNickname(owner.getNickname());
            vo.setOwnerAvatar(owner.getAvatarUrl());
        }
        if (order.getAssignedVolunteerId() != null) {
            SysUser volunteer = sysUserMapper.selectById(order.getAssignedVolunteerId());
            if (volunteer != null) {
                vo.setVolunteerNickname(volunteer.getNickname());
            }
        }
        if (viewerId != null && role < ROLE_ADMIN) {
            long applied = applicationMapper.selectCount(new LambdaQueryWrapper<HomeFeedingApplication>()
                    .eq(HomeFeedingApplication::getOrderId, order.getId())
                    .eq(HomeFeedingApplication::getVolunteerId, viewerId));
            vo.setAppliedByMe(applied > 0);
        }
        return vo;
    }

    private List<HomeFeedingApplicationVO> toApplicationVOs(List<HomeFeedingApplication> apps, Long orderId) {
        List<HomeFeedingApplicationVO> list = new ArrayList<>();
        for (HomeFeedingApplication app : apps) {
            HomeFeedingApplicationVO vo = new HomeFeedingApplicationVO();
            vo.setId(app.getId());
            vo.setOrderId(app.getOrderId());
            vo.setVolunteerId(app.getVolunteerId());
            vo.setStatus(app.getStatus());
            vo.setStatusText(applicationStatusText(app.getStatus()));
            vo.setMessage(app.getMessage());
            vo.setReviewComment(app.getReviewComment());
            vo.setCreatedAt(app.getCreatedAt());
            vo.setDecidedAt(app.getDecidedAt());

            SysUser volunteer = sysUserMapper.selectById(app.getVolunteerId());
            if (volunteer != null) {
                vo.setVolunteerNickname(volunteer.getNickname());
                vo.setVolunteerAvatar(volunteer.getAvatarUrl());
                vo.setVolunteerCreditScore(volunteer.getCreditScore());
            }
            vo.setVolunteerDoneCount(doneCount(app.getVolunteerId()));
            vo.setVolunteerRatingAvg(reviewMapper.avgRating(app.getVolunteerId()));
            Integer reviewCount = reviewMapper.countApproved(app.getVolunteerId());
            vo.setVolunteerReviewCount(reviewCount == null ? 0 : reviewCount);
            HomeFeedingPermissionApply approved = latestApprovedApply(app.getVolunteerId());
            if (approved != null) {
                vo.setVolunteerServiceRegions(approved.getServiceRegions());
                vo.setVolunteerServiceTime(approved.getServiceTime());
            }
            list.add(vo);
        }
        return list;
    }

    /**
     * 最近一次「已通过」的接单权限申请，用于展示可服务区域/时段。
     * 管理员撤销权限会把记录置为 STATUS_REVOKED，因此这里只认 APPROVED。
     */
    private HomeFeedingPermissionApply latestApprovedApply(Long volunteerId) {
        return permissionApplyMapper.selectOne(new LambdaQueryWrapper<HomeFeedingPermissionApply>()
                .eq(HomeFeedingPermissionApply::getApplicantId, volunteerId)
                .eq(HomeFeedingPermissionApply::getStatus, HomeFeedingPermissionApply.STATUS_APPROVED)
                .orderByDesc(HomeFeedingPermissionApply::getReviewedAt)
                .orderByDesc(HomeFeedingPermissionApply::getId)
                .last("LIMIT 1"));
    }

    private int doneCount(Long volunteerId) {
        long homeFeeding = orderMapper.selectCount(new LambdaQueryWrapper<HomeFeedingOrder>()
                .eq(HomeFeedingOrder::getAssignedVolunteerId, volunteerId)
                .in(HomeFeedingOrder::getStatus,
                        HomeFeedingOrder.STATUS_TO_REVIEW, HomeFeedingOrder.STATUS_DONE));
        long feeding = feedingTaskMapper.selectCount(new LambdaQueryWrapper<FeedingTask>()
                .eq(FeedingTask::getVolunteerId, volunteerId)
                .eq(FeedingTask::getStatus, 3));
        return (int) (homeFeeding + feeding);
    }

    private boolean canViewContact(HomeFeedingOrder order, Long viewerId, int role) {
        if (viewerId == null) {
            return false;
        }
        if (viewerId.equals(order.getOwnerId()) || role >= ROLE_ADMIN) {
            return true;
        }
        return order.getAssignedVolunteerId() != null
                && order.getAssignedVolunteerId().equals(viewerId)
                && order.getStatus() != null
                && order.getStatus() >= HomeFeedingOrder.STATUS_SERVING;
    }

    private HomeFeedingOrder requireOrder(Long orderId) {
        HomeFeedingOrder order = orderId == null ? null : orderMapper.selectById(orderId);
        if (order == null) {
            throw param("订单不存在");
        }
        return order;
    }

    private HomeFeedingApplication requireApplication(Long id) {
        HomeFeedingApplication app = id == null ? null : applicationMapper.selectById(id);
        if (app == null) {
            throw param("申请不存在");
        }
        return app;
    }

    private SysUser requireUser(Long userId) {
        SysUser user = userId == null ? null : sysUserMapper.selectById(userId);
        if (user == null) {
            throw new BusinessException(ResultCode.USER_NOT_FOUND);
        }
        return user;
    }

    private int roleOf(SysUser user) {
        return user == null || user.getRole() == null ? 0 : user.getRole();
    }

    private String statusText(Integer status) {
        if (status == null) {
            return "";
        }
        switch (status) {
            case HomeFeedingOrder.STATUS_OPEN: return "待接单";
            case HomeFeedingOrder.STATUS_PENDING_OWNER: return "有申请待处理";
            case HomeFeedingOrder.STATUS_PENDING_REVIEW: return "待平台审核";
            case HomeFeedingOrder.STATUS_SERVING: return "服务中";
            case HomeFeedingOrder.STATUS_TO_REVIEW: return "待评价";
            case HomeFeedingOrder.STATUS_DONE: return "已完成";
            case HomeFeedingOrder.STATUS_CANCELED: return "已取消";
            case HomeFeedingOrder.STATUS_CLOSED: return "已关闭";
            default: return "未知";
        }
    }

    private String applicationStatusText(Integer status) {
        if (status == null) {
            return "";
        }
        switch (status) {
            case HomeFeedingApplication.STATUS_PENDING: return "待猫主处理";
            case HomeFeedingApplication.STATUS_OWNER_AGREED: return "待平台审核";
            case HomeFeedingApplication.STATUS_APPROVED: return "审核通过";
            case HomeFeedingApplication.STATUS_OWNER_REJECTED: return "已被拒绝";
            case HomeFeedingApplication.STATUS_REVIEW_REJECTED: return "平台驳回";
            case HomeFeedingApplication.STATUS_WITHDRAWN: return "已撤回";
            case HomeFeedingApplication.STATUS_LOST: return "已落选";
            default: return "未知";
        }
    }

    private String joinPhotos(List<String> photos) {
        if (photos == null || photos.isEmpty()) {
            return null;
        }
        return photos.stream().filter(p -> p != null && !p.trim().isEmpty())
                .limit(6)
                .map(String::trim)
                .collect(Collectors.joining(","));
    }

    private List<String> splitPhotos(String photos) {
        if (photos == null || photos.isEmpty()) {
            return new ArrayList<>();
        }
        return Arrays.stream(photos.split(","))
                .map(String::trim)
                .filter(s -> !s.isEmpty())
                .collect(Collectors.toList());
    }

    private boolean isBlank(String s) {
        return s == null || s.trim().isEmpty();
    }

    /**
     * 描述文本里禁止出现手机号或微信号，联系方式必须走专用字段（加密 + 审核后披露）。
     */
    private void assertNoContactLeak(String text) {
        if (isBlank(text)) {
            return;
        }
        // 允许中间带空格或短横（138 0013 8000 / 138-0013-8000），否则用户很容易用分隔符绕过
        if (text.matches("(?s).*1[3-9]\\d[\\s-]?\\d{4}[\\s-]?\\d{4}.*")) {
            throw param("描述中请勿填写手机号，联系方式请在下方专用项填写");
        }
        // 微信号常见缩写一并拦截：wx / vx / 威信 / 加微，只写「微信」两个字太容易被绕开
        if (text.matches("(?s).*(微信|weixin|wechat|威信|加V|加v|加微|vx|VX|wx|WX)\\s*[:：]?\\s*[A-Za-z0-9_-]{4,}.*")) {
            throw param("描述中请勿填写微信号，联系方式请在下方专用项填写");
        }
    }

    private BusinessException param(String message) {
        return new BusinessException(ResultCode.PARAM_ERROR.getCode(), message);
    }

    private BusinessException forbidden(String message) {
        return new BusinessException(ResultCode.FORBIDDEN.getCode(), message);
    }
}
