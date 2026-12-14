package com.straycat.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 猫主拉黑志愿者。一条记录对应该猫主之后所有订单不可申请。
 */
@Data
@TableName("user_block_volunteer")
public class UserBlockVolunteer {

    @TableId(type = IdType.AUTO)
    private Long id;

    private Long ownerId;

    private Long volunteerId;

    private Long orderId;

    private String reason;

    private LocalDateTime createdAt;
}
