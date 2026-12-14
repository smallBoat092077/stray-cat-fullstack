package com.straycat.request;

import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

/**
 * 猫主发布上门喂养订单。
 * contactValue / addressDetail 是明文入参，服务端落库前加密，绝不回显。
 */
@Data
public class HomeFeedingOrderRequest {

    private String catName;

    /** 最多 6 张 /uploads 相对路径 */
    private List<String> catPhotos;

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

    /** 小区/街道级地址，公开可见 */
    private String addressHint;

    /**
     * 选点返回的完整地址（含省市区），仅用于反推 province/city/district 编码，不落库、不回显。
     * 老版本小程序不传时退化为用 addressHint 解析。
     */
    private String addressText;

    /** 门牌等详细地址，加密存储 */
    private String addressDetail;

    private BigDecimal latitude;

    private BigDecimal longitude;

    /** 1 微信 / 2 手机 */
    private Integer contactType;

    /** 联系方式明文，加密存储 */
    private String contactValue;

    private LocalDate serviceStart;

    private LocalDate serviceEnd;

    private Integer feedTimesPerDay;

    /** 平台参考价，仅展示 */
    private BigDecimal referencePrice;

    /** 幂等键：客户端生成，失败重试复用同一个值，服务端据此去重，防止重复发布/重复扣粮 */
    private String idempotencyKey;
}
