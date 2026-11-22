package com.straycat.request;

import lombok.Data;

/**
 * 链接采集：批量回填到线索表。
 * links 为 cat_source_link.id 列表；mode=match 时按 platform+sourcePostId 自动匹配线索，
 * mode=manual 时对每条用 clueId 指定同一目标线索。
 */
@Data
public class CatLinkBackfillRequest {
    private java.util.List<Long> links;
    /** match（默认）| manual */
    private String mode;
    /** manual 模式下目标线索 id */
    private Long clueId;
}
