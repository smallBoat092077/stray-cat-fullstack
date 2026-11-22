package com.straycat.request;

import lombok.Data;

/** 审核外部线索：1通过(待上报) 2驳回 3忽略 */
@Data
public class ExternalSourceReviewRequest {

    private Integer status;

    private String reviewNote;
}
