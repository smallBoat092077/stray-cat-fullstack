package com.straycat.vo;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

/**
 * 正向地理编码结果（地址 -> 坐标）。供后台人工上报时按地点解析经纬度后填入，
 * 结果仅供参考，最终坐标仍需人工核对。未配置 key / 解析失败均返回 success=false，绝不抛异常。
 */
@Data
@Schema(description = "地址 -> 坐标解析结果")
public class GeoPointVO {

    @Schema(description = "后端是否已配置腾讯位置服务")
    private boolean geoConfigured;

    @Schema(description = "本次是否成功解析出坐标")
    private boolean success;

    @Schema(description = "纬度")
    private Double latitude;

    @Schema(description = "经度")
    private Double longitude;

    @Schema(description = "腾讯返回的格式化地址，便于人工核对")
    private String address;

    public static GeoPointVO notConfigured() {
        GeoPointVO vo = new GeoPointVO();
        vo.setGeoConfigured(false);
        return vo;
    }

    public static GeoPointVO failed() {
        GeoPointVO vo = new GeoPointVO();
        vo.setGeoConfigured(true);
        return vo;
    }
}
