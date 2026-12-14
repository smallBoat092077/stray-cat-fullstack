package com.straycat.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 联系方式查看审计。每次解密展示联系方式都要落一条，便于事后追溯。
 */
@Data
@TableName("home_feeding_contact_audit")
public class HomeFeedingContactAudit {

    public static final String ACTION_VIEW_CONTACT = "view_contact";

    @TableId(type = IdType.AUTO)
    private Long id;

    private Long orderId;

    private Long applicationId;

    private Long viewerId;

    private String viewerRole;

    private String action;

    private String ip;

    private LocalDateTime createdAt;
}
