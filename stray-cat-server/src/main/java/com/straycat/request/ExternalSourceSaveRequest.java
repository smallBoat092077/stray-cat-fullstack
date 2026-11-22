package com.straycat.request;

import com.fasterxml.jackson.annotation.JsonFormat;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 后台手工新增 / 编辑外部猫咪线索。新增时 id 为空，编辑时传 id。
 * 必填：platform / sourcePostId / title；其余选填。
 */
@Data
public class ExternalSourceSaveRequest {

    private Long id;

    private String platform;
    private String sourcePostId;
    private String sourceUrl;
    private String author;
    private String title;
    private String content;
    private String sourceLocation;

    @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss")
    private LocalDateTime publishTime;

    /** 人工最终分类；为空时新增默认 other */
    private String categoryFinal;
    private String reviewNote;
}
