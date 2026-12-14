package com.straycat.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;

/**
 * 上门喂养订单。
 *
 * 隐私约定：address_detail_enc / contact_enc 只存 AES-GCM 密文，
 * 任何接口都不得直接返回这两个字段，统一走 ContactCipher 解密 + 权限判定后的 VO。
 */
@Data
@TableName("home_feeding_order")
public class HomeFeedingOrder {

    /** 0 待接单 */
    public static final int STATUS_OPEN = 0;
    /** 1 有申请待猫主处理 */
    public static final int STATUS_PENDING_OWNER = 1;
    /** 2 待平台审核 */
    public static final int STATUS_PENDING_REVIEW = 2;
    /** 3 服务中（联系方式已对唯一接单者披露） */
    public static final int STATUS_SERVING = 3;
    /** 4 待评价 */
    public static final int STATUS_TO_REVIEW = 4;
    /** 5 已完成 */
    public static final int STATUS_DONE = 5;
    /** 6 已取消（猫主取消） */
    public static final int STATUS_CANCELED = 6;
    /** 7 已关闭（超时无人接单等系统关闭） */
    public static final int STATUS_CLOSED = 7;

    @TableId(type = IdType.AUTO)
    private Long id;

    private Long ownerId;

    private String catName;

    /** 逗号分隔的 /uploads 相对路径，最多 6 张 */
    private String catPhotos;

    /** 0 未打 / 1 已打 / 2 不确定 */
    private Integer vaccinated;

    private Integer catAgeMonths;

    private String personality;

    /** 此前是否被人投喂过：0 否 / 1 是 */
    private Integer fedBefore;

    private String healthNote;

    private String provinceCode;

    private String cityCode;

    private String districtCode;

    /** 小区/街道级地址，可公开给申请者 */
    private String addressHint;

    /** 门牌等详细地址密文 */
    private String addressDetailEnc;

    private BigDecimal latitude;

    private BigDecimal longitude;

    /** 1 微信 / 2 手机 */
    private Integer contactType;

    /** 联系方式密文 */
    private String contactEnc;

    /** 联系方式掩码 */
    private String contactMasked;

    private LocalDate serviceStart;

    private LocalDate serviceEnd;

    private Integer feedTimesPerDay;

    /** 平台参考价，仅展示，实际交易双方私下完成 */
    private BigDecimal referencePrice;

    /** 已冻结猫粮 */
    private Integer coinFrozen;

    private Integer status;

    private Long assignedVolunteerId;

    private Long applicationId;

    /** 服务完成时间（志愿者打卡完成时写入），评价时限 7 天以此为起点 */
    private LocalDateTime finishedAt;

    private LocalDateTime createdAt;

    private LocalDateTime updatedAt;

    // ---- 展示字段，不落库 ----

    @TableField(exist = false)
    private String ownerNickname;

    @TableField(exist = false)
    private String ownerAvatar;

    /** 当前申请人（志愿者）昵称，猫主在申请列表里看 */
    @TableField(exist = false)
    private String volunteerNickname;

    @TableField(exist = false)
    private Integer volunteerDoneCount;

    @TableField(exist = false)
    private Integer volunteerCreditScore;

    @TableField(exist = false)
    private Double volunteerRatingAvg;

    /** 当前查看者是否已申请本单 */
    @TableField(exist = false)
    private Boolean appliedByMe;
}
