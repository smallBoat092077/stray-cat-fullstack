package com.straycat.request;

import lombok.Data;

/**
 * 管理员审核一条服务评价。approve=true 通过展示，false 隐藏。
 */
@Data
public class ServiceReviewAuditRequest {

    private Boolean approve;

    /** 审核意见，隐藏时建议填写，仅管理端可见 */
    private String comment;
}
