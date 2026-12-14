package com.straycat.vo;

import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

/**
 * 上门喂养订单展示对象。
 *
 * 安全约定：本类不包含 contactEnc / addressDetailEnc 任何密文字段，
 * 联系方式只有 contactMasked（掩码）与 canViewContact 标记。
 * 完整联系方式必须调用单独接口，由服务端鉴权 + 审计后返回。
 */
@Data
public class HomeFeedingOrderVO {

    private Long id;

    private Long ownerId;

    private String ownerNickname;

    private String ownerAvatar;

    private String catName;

    private List<String> catPhotos;

    private Integer vaccinated;

    private Integer catAgeMonths;

    private String personality;

    private Integer fedBefore;

    private String healthNote;

    private String provinceCode;

    private String cityCode;

    private String districtCode;

    /** 小区/街道级地址 */
    private String addressHint;

    private BigDecimal latitude;

    private BigDecimal longitude;

    /** 1 微信 / 2 手机 */
    private Integer contactType;

    /** 掩码，如 138****1234 或 wxid_ab*** */
    private String contactMasked;

    private LocalDate serviceStart;

    private LocalDate serviceEnd;

    private Integer feedTimesPerDay;

    private BigDecimal referencePrice;

    private Integer status;

    private String statusText;

    private Long assignedVolunteerId;

    private String volunteerNickname;

    private LocalDateTime createdAt;

    /** 当前查看者是否为猫主 */
    private Boolean isOwner;

    /** 当前志愿者是否已申请本单 */
    private Boolean appliedByMe;

    /** 当前查看者此刻能否读取完整联系方式（服务端判定） */
    private Boolean canViewContact;

    /** 申请列表：仅猫主与管理员可见 */
    private List<HomeFeedingApplicationVO> applications;

    /** 服务完成时间（进入待评价的时间点） */
    private LocalDateTime finishedAt;

    /** 评价截止时间 = 完成时间 + 7 天，仅用于前端提示 */
    private LocalDateTime reviewDeadline;

    /** 猫主视角：本单我提交的评价（含审核状态），无则 null */
    private VolunteerServiceReviewVO myReview;

    /** 猫主视角：此刻能否提交评价 */
    private Boolean canReview;
}
