package com.straycat.request;

import lombok.Data;

/** 后台导入外部平台 JSON 原文 */
@Data
public class ExternalSourceImportRequest {

    /** 样例文件的完整 JSON 文本 */
    private String rawJson;
}
