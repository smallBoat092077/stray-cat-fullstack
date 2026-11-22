package com.straycat.request;

import lombok.Data;

/**
 * 链接采集：批量导入。
 * rawText 支持三种来源，后端自动识别：
 * 1) JSON（含 records / adoption_posts / lost_cat_posts 数组，或纯数组）
 * 2) CSV（表头含「帖子ID」「链接」等，兼容 cat_source_links_to_collect.csv）
 * 3) 纯文本链接清单（每行一个 URL，自动解析 post_id）
 */
@Data
public class CatLinkImportRequest {
    private String rawText;
    /** 默认平台，JSON 未指定时使用 */
    private String platform;
}
