package com.straycat.vo;

import lombok.Data;

import java.time.LocalDateTime;
import java.util.List;

/**
 * 管理端评价审核视图。比公开 VO 多带双方标识与审核留痕，仅供 role>=3 使用。
 */
@Data
public class ServiceReviewAdminVO {

    private Long id;

    private Long orderId;

    private Long ownerId;

    private String ownerNickname;

    private Long volunteerId;

    private String volunteerNickname;

    private String catName;

    private Integer rating;

    private List<String> tags;

    private String content;

    private Integer status;

    private String statusText;

    private String reviewComment;

    private LocalDateTime reviewedAt;

    private LocalDateTime createdAt;
}
