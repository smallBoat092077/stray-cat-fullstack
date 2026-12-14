package com.straycat.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.straycat.common.MessageType;
import com.straycat.common.ResultCode;
import com.straycat.entity.FeedingTask;
import com.straycat.entity.HomeFeedingOrder;
import com.straycat.entity.HomeFeedingPermissionApply;
import com.straycat.entity.SysUser;
import com.straycat.exception.BusinessException;
import com.straycat.interceptor.RoleInterceptor;
import com.straycat.mapper.FeedingTaskMapper;
import com.straycat.mapper.HomeFeedingOrderMapper;
import com.straycat.mapper.HomeFeedingPermissionApplyMapper;
import com.straycat.mapper.SysUserMapper;
import com.straycat.mapper.VolunteerServiceReviewMapper;
import com.straycat.request.HomeFeedingPermissionApplyRequest;
import com.straycat.service.ContentSecurityService;
import com.straycat.service.HomeFeedingPermissionService;
import com.straycat.service.NotifyService;
import com.straycat.util.PermissionRules;
import com.straycat.vo.HomeFeedingPermissionApplyVO;
import com.straycat.vo.MyPermissionVO;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * 上门喂养接单权限申请与审批实现。
 *
 * <p>关键约束：
 * <ul>
 *   <li>必须先成为志愿者（role>=1）才能申请，这是第二道门</li>
 *   <li>信用分低于 80 不允许申请</li>
 *   <li>被拒后 7/15/30 天阶梯冷却，撤回与撤销无冷却</li>
 *   <li>撤销权限不影响进行中的订单</li>
 * </ul>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class HomeFeedingPermissionServiceImpl implements HomeFeedingPermissionService {

    private static final int ROLE_VOLUNTEER = 1;

    private static final int REASON_MAX = 200;

    private static final List<String> TRANSPORTS = Arrays.asList("步行", "电动车", "自驾", "公共交通");

    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("yyyy-MM-dd");

    private final HomeFeedingPermissionApplyMapper applyMapper;
    private final SysUserMapper sysUserMapper;
    private final HomeFeedingOrderMapper orderMapper;
    private final FeedingTaskMapper feedingTaskMapper;
    private final VolunteerServiceReviewMapper reviewMapper;
    private final NotifyService notifyService;
    private final ContentSecurityService contentSecurityService;
    private final RedisTemplate<String, Object> redisTemplate;

    // ==================== 用户端 ====================

    @Override
    public MyPermissionVO my(Long userId) {
        SysUser user = requireUser(userId);
        MyPermissionVO vo = new MyPermissionVO();
        vo.setCanHomeFeeding(user.getCanHomeFeeding() != null && user.getCanHomeFeeding() == 1);

        List<HomeFeedingPermissionApply> history = history(userId);
        HomeFeedingPermissionApply latest = history.isEmpty() ? null : history.get(0);
        if (latest != null) {
            MyPermissionVO.LatestApply la = new MyPermissionVO.LatestApply();
            la.setId(latest.getId());
            la.setStatus(latest.getStatus());
            la.setStatusText(MyPermissionVO.statusText(latest.getStatus()));
            la.setReviewComment(latest.getReviewComment());
            la.setCreatedAt(latest.getCreatedAt());
            vo.setLatestApply(la);
        }

        int role = user.getRole() == null ? 0 : user.getRole();
        if (role < ROLE_VOLUNTEER) {
            return fill(vo, false, "NOT_VOLUNTEER", "先成为志愿者才能申请上门接单权限", null);
        }
        if (Boolean.TRUE.equals(vo.getCanHomeFeeding())) {
            return fill(vo, false, "GRANTED", "你已开通上门接单权限", null);
        }
        if (latest != null && Objects.equals(latest.getStatus(), HomeFeedingPermissionApply.STATUS_PENDING)) {
            return fill(vo, false, "PENDING", "申请审核中，预计 1–3 个工作日", null);
        }

        LocalDateTime cooldown = cooldownUntil(history);
        if (PermissionRules.inCooldown(cooldown, LocalDateTime.now())) {
            return fill(vo, false, "COOLDOWN",
                    "上次申请未通过，" + DAY.format(cooldown) + " 后可再次申请", cooldown);
        }

        int credit = user.getCreditScore() == null ? 100 : user.getCreditScore();
        if (credit < PermissionRules.CREDIT_MIN) {
            return fill(vo, false, "LOW_CREDIT",
                    "信用分 " + credit + "，低于 " + PermissionRules.CREDIT_MIN + " 暂不能申请", null);
        }
        return fill(vo, true, "OK", "你可以申请上门接单权限", null);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public Long apply(Long userId, HomeFeedingPermissionApplyRequest req) {
        if (req == null) {
            throw param("申请内容不能为空");
        }
        SysUser user = requireUser(userId);
        int role = user.getRole() == null ? 0 : user.getRole();
        if (role < ROLE_VOLUNTEER) {
            throw param("请先通过志愿者申请，再来申请上门接单权限");
        }
        if (user.getCanHomeFeeding() != null && user.getCanHomeFeeding() == 1) {
            throw param("你已拥有上门接单权限，无需重复申请");
        }
        int credit = user.getCreditScore() == null ? 100 : user.getCreditScore();
        if (credit < PermissionRules.CREDIT_MIN) {
            throw param("信用分低于 " + PermissionRules.CREDIT_MIN + "，暂不能申请上门接单权限");
        }

        String regions = required(req.getServiceRegions(), "可服务区域", REASON_MAX);
        String time = required(req.getServiceTime(), "可服务时段", 120);
        String catExp = required(req.getCatExperience(), "养猫经验", 500);
        String visitExp = trimToNull(req.getVisitExperience());
        if (visitExp != null && visitExp.length() > 500) {
            throw param("上门经验最多 500 字");
        }
        String transport = trimToNull(req.getTransport());
        if (transport == null || !TRANSPORTS.contains(transport)) {
            throw param("请选择交通方式");
        }
        String emergency = required(req.getEmergencyPlan(), "应急处理方案", 500);
        if (!Boolean.TRUE.equals(req.getPromiseAccepted())) {
            throw param("请勾选并确认三项承诺");
        }

        // UGC 合规：四个自由文本框合并过一次内容安全
        contentSecurityService.check(userId, ContentSecurityService.SCENE_SOCIAL,
                regions, catExp, visitExp, emergency);

        // 冷却期与重复提交
        List<HomeFeedingPermissionApply> history = history(userId);
        LocalDateTime cooldown = cooldownUntil(history);
        if (PermissionRules.inCooldown(cooldown, LocalDateTime.now())) {
            throw param("上次申请未通过，" + DAY.format(cooldown) + " 后可再次申请");
        }
        if (!history.isEmpty()
                && Objects.equals(history.get(0).getStatus(), HomeFeedingPermissionApply.STATUS_PENDING)) {
            throw param("你已有待审核的申请，请耐心等待结果");
        }

        HomeFeedingPermissionApply apply = new HomeFeedingPermissionApply();
        apply.setApplicantId(userId);
        apply.setServiceRegions(regions);
        apply.setServiceTime(time);
        apply.setCatExperience(catExp);
        apply.setVisitExperience(visitExp);
        apply.setTransport(transport);
        apply.setEmergencyPlan(emergency);
        apply.setPromiseAccepted(1);
        apply.setStatus(HomeFeedingPermissionApply.STATUS_PENDING);
        apply.setCreatedAt(LocalDateTime.now());
        try {
            applyMapper.insert(apply);
        } catch (DuplicateKeyException e) {
            // uk_pending 兜底：连点两次并发提交时第二次落到这里
            throw param("你已有待审核的申请，请勿重复提交");
        }

        notifyService.send(MessageType.HOME_FEEDING_PERMISSION_APPLIED, userId, apply.getId(),
                "你的上门接单权限申请已提交，预计 1–3 个工作日出结果。");
        notifyService.sendToAdmins(MessageType.HOME_FEEDING_PERMISSION_NEW, apply.getId(),
                "「" + notifyService.displayName(userId) + "」申请上门接单权限，请到后台审核。", Map.of());
        return apply.getId();
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void withdraw(Long userId) {
        HomeFeedingPermissionApply apply = pendingOf(userId);
        if (apply == null) {
            throw param("没有可撤回的申请");
        }
        apply.setStatus(HomeFeedingPermissionApply.STATUS_WITHDRAWN);
        apply.setUpdatedAt(LocalDateTime.now());
        applyMapper.updateById(apply);
        log.info("撤回上门权限申请 userId={} applyId={}", userId, apply.getId());
    }

    // ==================== 管理端 ====================

    @Override
    public Page<HomeFeedingPermissionApplyVO> adminList(int pageNum, int pageSize, Integer status) {
        int size = Math.min(Math.max(pageSize, 1), 50);
        LambdaQueryWrapper<HomeFeedingPermissionApply> w = new LambdaQueryWrapper<>();
        if (status != null) {
            w.eq(HomeFeedingPermissionApply::getStatus, status);
        }
        w.orderByDesc(HomeFeedingPermissionApply::getCreatedAt);
        Page<HomeFeedingPermissionApply> page = applyMapper.selectPage(new Page<>(pageNum, size), w);

        Page<HomeFeedingPermissionApplyVO> result =
                new Page<>(page.getCurrent(), page.getSize(), page.getTotal());
        List<HomeFeedingPermissionApplyVO> list = new ArrayList<>();
        for (HomeFeedingPermissionApply apply : page.getRecords()) {
            list.add(toVO(apply));
        }
        result.setRecords(list);
        return result;
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void review(Long applyId, Long reviewerId, boolean approve, String comment) {
        if (applyId == null) {
            throw param("缺少申请 id");
        }
        HomeFeedingPermissionApply apply = applyMapper.selectById(applyId);
        if (apply == null) {
            throw param("申请不存在");
        }
        if (!Objects.equals(apply.getStatus(), HomeFeedingPermissionApply.STATUS_PENDING)) {
            throw param("该申请已处理过");
        }

        String reason = trimToNull(comment);
        if (!approve) {
            if (reason == null) {
                throw param("请填写拒绝原因");
            }
            if (reason.length() < PermissionRules.COMMENT_MIN || reason.length() > PermissionRules.COMMENT_MAX) {
                throw param("拒绝原因需 " + PermissionRules.COMMENT_MIN + "–" + PermissionRules.COMMENT_MAX + " 字");
            }
        } else if (reason != null && reason.length() > PermissionRules.COMMENT_MAX) {
            throw param("审核意见最多 " + PermissionRules.COMMENT_MAX + " 字");
        }

        SysUser applicant = sysUserMapper.selectById(apply.getApplicantId());
        if (applicant == null) {
            throw param("申请人不存在");
        }
        if (approve && (applicant.getRole() == null || applicant.getRole() < ROLE_VOLUNTEER)) {
            throw param("该用户已不是志愿者，请先恢复其志愿者身份");
        }

        apply.setStatus(approve
                ? HomeFeedingPermissionApply.STATUS_APPROVED
                : HomeFeedingPermissionApply.STATUS_REJECTED);
        apply.setReviewerId(reviewerId);
        apply.setReviewComment(reason);
        apply.setReviewedAt(LocalDateTime.now());
        apply.setUpdatedAt(LocalDateTime.now());
        applyMapper.updateById(apply);

        if (approve) {
            // 幂等：重复通过不会出错，但会覆盖成 1，属期望行为
            applicant.setCanHomeFeeding(1);
            sysUserMapper.updateById(applicant);
            clearRoleCache(applicant.getId());
            notifyService.send(MessageType.HOME_FEEDING_PERMISSION_APPROVED, applicant.getId(), apply.getId(),
                    reason == null ? "你的上门接单权限已开通，现在可以申请上门喂养订单了。"
                            : "你的上门接单权限已开通。审核意见：" + reason);
            log.info("上门权限通过 applyId={} applicant={} reviewer={}", applyId, applicant.getId(), reviewerId);
        } else {
            notifyService.send(MessageType.HOME_FEEDING_PERMISSION_REJECTED, applicant.getId(), apply.getId(),
                    "你的上门接单权限申请未通过。原因：" + reason);
            log.info("上门权限拒绝 applyId={} applicant={} reviewer={}", applyId, applicant.getId(), reviewerId);
        }
    }

    @Override
    public Map<String, Long> counts() {
        Map<String, Long> m = new HashMap<>();
        m.put("pending", countByStatus(HomeFeedingPermissionApply.STATUS_PENDING));
        m.put("approved", countByStatus(HomeFeedingPermissionApply.STATUS_APPROVED));
        m.put("rejected", countByStatus(HomeFeedingPermissionApply.STATUS_REJECTED));
        return m;
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void recordDirectGrant(Long userId, Long operatorId, boolean enabled, String reason) {
        if (userId == null) {
            return;
        }
        if (enabled) {
            HomeFeedingPermissionApply apply = new HomeFeedingPermissionApply();
            apply.setApplicantId(userId);
            apply.setServiceRegions("线下核验（管理员直接授予）");
            apply.setServiceTime("线下核验");
            apply.setCatExperience("线下核验");
            apply.setTransport("线下核验");
            apply.setEmergencyPlan("线下核验");
            apply.setPromiseAccepted(1);
            apply.setStatus(HomeFeedingPermissionApply.STATUS_APPROVED);
            apply.setReviewerId(operatorId);
            apply.setReviewComment(trimToNull(reason) == null ? "管理员直接授予" : trimToNull(reason));
            apply.setReviewedAt(LocalDateTime.now());
            apply.setCreatedAt(LocalDateTime.now());
            applyMapper.insert(apply);
            log.info("上门权限直接授予留痕 userId={} operator={}", userId, operatorId);
        } else {
            LambdaQueryWrapper<HomeFeedingPermissionApply> w = new LambdaQueryWrapper<>();
            w.eq(HomeFeedingPermissionApply::getApplicantId, userId)
                    .eq(HomeFeedingPermissionApply::getStatus, HomeFeedingPermissionApply.STATUS_APPROVED)
                    .orderByDesc(HomeFeedingPermissionApply::getCreatedAt)
                    .last("LIMIT 1");
            List<HomeFeedingPermissionApply> list = applyMapper.selectList(w);
            if (list.isEmpty()) {
                log.warn("撤销上门权限但未找到已通过记录 userId={}", userId);
                return;
            }
            HomeFeedingPermissionApply apply = list.get(0);
            apply.setStatus(HomeFeedingPermissionApply.STATUS_REVOKED);
            apply.setReviewerId(operatorId);
            apply.setReviewComment(trimToNull(reason) == null ? "管理员撤销权限" : trimToNull(reason));
            apply.setReviewedAt(LocalDateTime.now());
            apply.setUpdatedAt(LocalDateTime.now());
            applyMapper.updateById(apply);
            log.info("上门权限撤销留痕 userId={} operator={} applyId={}", userId, operatorId, apply.getId());
        }
    }

    // ==================== 内部 ====================

    private MyPermissionVO fill(MyPermissionVO vo, boolean canApply, String reason, String text,
                                LocalDateTime cooldownUntil) {
        vo.setCanApply(canApply);
        vo.setReason(reason);
        vo.setReasonText(text);
        vo.setCooldownUntil(cooldownUntil);
        return vo;
    }

    /** 最近 20 条，足够判定连续拒绝次数与最近状态 */
    private List<HomeFeedingPermissionApply> history(Long userId) {
        return applyMapper.selectList(new LambdaQueryWrapper<HomeFeedingPermissionApply>()
                .eq(HomeFeedingPermissionApply::getApplicantId, userId)
                .orderByDesc(HomeFeedingPermissionApply::getCreatedAt)
                .last("LIMIT 20"));
    }

    /**
     * 冷却截止时间：连续被拒 1 次 7 天、2 次 15 天、3 次及以上 30 天。
     * 最近一条不是「拒绝」则无冷却（撤回、撤销、过期均可立即重申）。
     */
    private LocalDateTime cooldownUntil(List<HomeFeedingPermissionApply> history) {
        int consecutive = 0;
        LocalDateTime base = null;
        for (HomeFeedingPermissionApply apply : history) {
            if (!Objects.equals(apply.getStatus(), HomeFeedingPermissionApply.STATUS_REJECTED)) {
                break;
            }
            consecutive++;
            if (base == null) {
                base = apply.getReviewedAt() != null ? apply.getReviewedAt() : apply.getCreatedAt();
            }
        }
        return PermissionRules.cooldownUntil(base, consecutive);
    }

    private HomeFeedingPermissionApply pendingOf(Long userId) {
        List<HomeFeedingPermissionApply> list = applyMapper.selectList(
                new LambdaQueryWrapper<HomeFeedingPermissionApply>()
                        .eq(HomeFeedingPermissionApply::getApplicantId, userId)
                        .eq(HomeFeedingPermissionApply::getStatus, HomeFeedingPermissionApply.STATUS_PENDING)
                        .orderByDesc(HomeFeedingPermissionApply::getCreatedAt)
                        .last("LIMIT 1"));
        return list.isEmpty() ? null : list.get(0);
    }

    private HomeFeedingPermissionApplyVO toVO(HomeFeedingPermissionApply apply) {
        HomeFeedingPermissionApplyVO vo = new HomeFeedingPermissionApplyVO();
        vo.setId(apply.getId());
        vo.setApplicantId(apply.getApplicantId());
        SysUser user = sysUserMapper.selectById(apply.getApplicantId());
        if (user != null) {
            vo.setApplicantNickname(user.getNickname());
            vo.setApplicantAvatar(user.getAvatarUrl());
            vo.setVolunteerLevel(user.getVolunteerLevel());
            vo.setCreditScore(user.getCreditScore());
            vo.setDoneCount(doneCount(user.getId()));
        }
        vo.setRatingAvg(reviewMapper.avgRating(apply.getApplicantId()));
        Integer reviewCount = reviewMapper.countApproved(apply.getApplicantId());
        vo.setReviewCount(reviewCount == null ? 0L : reviewCount.longValue());
        vo.setServiceRegions(apply.getServiceRegions());
        vo.setServiceTime(apply.getServiceTime());
        vo.setCatExperience(apply.getCatExperience());
        vo.setVisitExperience(apply.getVisitExperience());
        vo.setTransport(apply.getTransport());
        vo.setEmergencyPlan(apply.getEmergencyPlan());
        vo.setPromiseAccepted(apply.getPromiseAccepted() != null && apply.getPromiseAccepted() == 1);
        vo.setStatus(apply.getStatus());
        vo.setStatusText(MyPermissionVO.statusText(apply.getStatus()));
        vo.setReviewComment(apply.getReviewComment());
        vo.setReviewedAt(apply.getReviewedAt());
        vo.setCreatedAt(apply.getCreatedAt());
        return vo;
    }

    /** 与志愿者档案页同口径：上门喂养完成数 + 历史投喂任务完成数 */
    private int doneCount(Long userId) {
        long homeFeeding = orderMapper.selectCount(new LambdaQueryWrapper<HomeFeedingOrder>()
                .eq(HomeFeedingOrder::getAssignedVolunteerId, userId)
                .in(HomeFeedingOrder::getStatus,
                        HomeFeedingOrder.STATUS_TO_REVIEW, HomeFeedingOrder.STATUS_DONE));
        long feeding = feedingTaskMapper.selectCount(new LambdaQueryWrapper<FeedingTask>()
                .eq(FeedingTask::getVolunteerId, userId)
                .eq(FeedingTask::getStatus, 3));
        return (int) (homeFeeding + feeding);
    }

    private long countByStatus(int status) {
        return applyMapper.selectCount(new LambdaQueryWrapper<HomeFeedingPermissionApply>()
                .eq(HomeFeedingPermissionApply::getStatus, status));
    }

    private SysUser requireUser(Long userId) {
        SysUser user = userId == null ? null : sysUserMapper.selectById(userId);
        if (user == null) {
            throw new BusinessException(ResultCode.USER_NOT_FOUND);
        }
        return user;
    }

    private void clearRoleCache(Long userId) {
        try {
            redisTemplate.delete(RoleInterceptor.cacheKey(userId));
        } catch (Exception e) {
            log.warn("清理角色缓存失败: {}", e.getMessage());
        }
    }

    private String required(String value, String label, int max) {
        String v = trimToNull(value);
        if (v == null) {
            throw param(label + "必填");
        }
        if (v.length() > max) {
            throw param(label + "最多 " + max + " 字");
        }
        return v;
    }

    private String trimToNull(String s) {
        if (s == null || s.trim().isEmpty()) {
            return null;
        }
        return s.trim();
    }

    private BusinessException param(String msg) {
        return new BusinessException(ResultCode.PARAM_ERROR.getCode(), msg);
    }
}
