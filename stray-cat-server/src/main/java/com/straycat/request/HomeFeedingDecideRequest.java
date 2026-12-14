package com.straycat.request;

import lombok.Data;

/**
 * 猫主对某条接单申请做同意/拒绝。
 */
@Data
public class HomeFeedingDecideRequest {

    /** true 同意（进入待平台审核）/ false 拒绝（同时拉黑该志愿者） */
    private Boolean approve;

    private String reason;
}
