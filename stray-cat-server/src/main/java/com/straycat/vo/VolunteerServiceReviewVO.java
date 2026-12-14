package com.straycat.vo;

import lombok.Data;

import java.time.LocalDateTime;
import java.util.List;

/**
 * 公开可见的服务评价（仅 status=1 通过审核的才会出现在这里）。
 *
 * 隐私约定：不返回猫主昵称、头像、地址，也不返回订单 ID，
 * ownerLabel 只给「布丁的主人」这种由猫咪名派生的展示名。
 */
@Data
public class VolunteerServiceReviewVO {

    private Long id;

    private Integer rating;

    /** 拆分后的标签 */
    private List<String> tags;

    private String content;

    /** 展示名，如「布丁的主人」 */
    private String ownerLabel;

    /** 0 待审 / 1 通过 / 2 隐藏。公开列表里恒为 1，仅猫主查看自己那条时会看到 0 */
    private Integer status;

    private String statusText;

    private LocalDateTime createdAt;
}
