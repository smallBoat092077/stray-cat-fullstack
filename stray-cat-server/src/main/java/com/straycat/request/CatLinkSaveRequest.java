package com.straycat.request;

import lombok.Data;

/**
 * 链接采集：手工新增 / 编辑（id 空新增，非空编辑）。
 */
@Data
public class CatLinkSaveRequest {
    private Long id;
    private String platform;
    private String sourcePostId;
    private String title;
    private String sourceUrl;
    private String legacyUrl;
    private Integer hasToken;
    private Integer linkStatus;
    private String note;
}
