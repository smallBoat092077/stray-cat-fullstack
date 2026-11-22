package com.straycat.request;

import com.fasterxml.jackson.annotation.JsonFormat;
import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * 审核通过后手工上报。字段覆盖三类目标业务，按 reportType 取用。
 * reportType: 1寻猫启事 2爱猫搬家 3流浪猫上报。
 */
@Data
public class ExternalSourceReportRequest {

    private Integer reportType;

    // ---- 通用 ----
    private String name;
    private String description;
    private String provinceCode;
    private String cityCode;
    private String districtCode;
    private String addressDesc;
    private BigDecimal latitude;
    private BigDecimal longitude;
    /** 逗号分隔的 /uploads/ 路径 */
    private String images;

    // ---- 寻猫启事 ----
    private String catName;
    private String coatDesc;
    @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss")
    private LocalDateTime lostAt;

    // ---- 爱猫搬家 ----
    private String breed;
    private Integer ageMonths;
    private String gender;
    private Integer neutered;
    private Integer vaccinated;
    private String healthNote;
    private String personality;
    private String addressHint;
    private String reason;
    private String requirement;
    private String photos;
    private String contactName;
    private String contactPhone;

    // ---- 流浪猫上报 ----
    private Integer genderCode;
    private String ageEstimate;
    private String color;
    private Integer healthStatus;
    private Integer lifeStatus;
    private String locationName;
    private String environmentImages;
    private String environmentDesc;
}
