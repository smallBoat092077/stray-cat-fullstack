package com.straycat.request;

import lombok.Data;

import java.util.List;

/**
 * 猫主对本次上门服务评价志愿者。
 *
 * 约束（服务端强制，前端限制只是体验）：
 * 星级必填 1-5；标签只能取自白名单且最多 5 个；文字选填且不超过 200 字；
 * 文字一律走微信内容安全后落库为「待审核」，不即时公开。
 */
@Data
public class ServiceReviewRequest {

    /** 1-5 星，必填 */
    private Integer rating;

    /** 服务印象标签，取自白名单，最多 5 个 */
    private List<String> tags;

    /** 评价文字，选填，<=200 字 */
    private String content;

    /** 幂等键：客户端生成，失败重试复用同一个值，服务端据此去重，防止重复评价 */
    private String idempotencyKey;
}
