package com.straycat.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 外部猫咪线索链接采集记录。
 * 把原先「本地脚本采集 → 手工填 CSV → 后台粘贴 JSON」的割裂流程统一到后台集中管理。
 * linkStatus: 0待采集 1有效(含token) 2失效 3已回填线索。
 */
@Data
@TableName("cat_source_link")
public class CatSourceLink {

    @TableId(type = IdType.AUTO)
    private Long id;

    /** 来源平台，默认「小红书」 */
    private String platform;

    /** 平台内帖子 id（与 platform 组成唯一键） */
    private String sourcePostId;

    /** 标题 */
    private String title;

    /** 当前链接（尽量带 xsec_token 的完整地址） */
    private String sourceUrl;

    /** 原始失效链接（如 search_result/<id>） */
    private String legacyUrl;

    /** 是否含有效 token：0否 1是 */
    private Integer hasToken;

    /** 采集状态：0待采集 1有效 2失效 3已回填 */
    private Integer linkStatus;

    /** 备注 */
    private String note;

    /** 回填到的线索 id（external_cat_source.id） */
    private Long sourceClueId;

    /** 最后检测时间 */
    private LocalDateTime lastCheckAt;

    private Long createdBy;

    private LocalDateTime createdAt;

    private LocalDateTime updatedAt;
}
