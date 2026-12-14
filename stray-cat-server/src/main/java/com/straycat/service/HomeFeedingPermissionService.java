package com.straycat.service;

import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.straycat.request.HomeFeedingPermissionApplyRequest;
import com.straycat.vo.HomeFeedingPermissionApplyVO;
import com.straycat.vo.MyPermissionVO;

import java.util.Map;

/**
 * 上门喂养接单权限申请与审批。
 *
 * <p>与 HomeFeedingService 分开，避免继续往已经 1000+ 行的实现类里塞；
 * 两者唯一的交叉点是「管理员直接授予」要写一条留痕记录，由 {@link #recordDirectGrant} 承担。
 */
public interface HomeFeedingPermissionService {

    /** 我的权限状态：是否已开通、能否申请、冷却截止、最近一条申请 */
    MyPermissionVO my(Long userId);

    /** 提交申请，返回申请 id */
    Long apply(Long userId, HomeFeedingPermissionApplyRequest req);

    /** 撤回待审申请 */
    void withdraw(Long userId);

    /** 管理端：申请列表，status 为空查全部 */
    Page<HomeFeedingPermissionApplyVO> adminList(int pageNum, int pageSize, Integer status);

    /** 管理端：通过 / 拒绝。拒绝时 comment 必填 */
    void review(Long applyId, Long reviewerId, boolean approve, String comment);

    /** 管理端：各状态计数，供 tab 角标 */
    Map<String, Long> counts();

    /**
     * 管理员在「志愿者名单」页直接授予/撤销时同步留痕：
     * 授予写一条 status=1 记录，撤销把最近一条已通过记录置为 4。
     * 保证任何一次权限变更都能回答「是谁、什么时候、以什么方式给的」。
     */
    void recordDirectGrant(Long userId, Long operatorId, boolean enabled, String reason);
}
