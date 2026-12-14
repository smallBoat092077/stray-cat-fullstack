package com.straycat.request;

import lombok.Data;

/**
 * 管理员审核接单申请。
 */
@Data
public class HomeFeedingReviewRequest {

    /** true 通过（订单进入服务中，联系方式对接单者披露）/ false 拒绝 */
    private Boolean approve;

    private String comment;
}
