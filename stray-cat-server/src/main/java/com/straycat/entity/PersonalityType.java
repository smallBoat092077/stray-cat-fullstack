package com.straycat.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 养猫人格测试的 8 型人物卡片配置。
 * centerJson 为原型中心向量 {"E":85,"O":82,"C":45,"A":55,"N":50}，用于匹配相似度。
 */
@Data
@TableName("personality_type")
public class PersonalityType {

    @TableId(type = IdType.AUTO)
    private Long id;

    /** EO/EA/EC/EN/OC/OA/CA/NA */
    private String code;

    /** 网感人格称号，如「人间小暖炉」 */
    private String name;

    /** 英文副标题，如 THE WARM HEARTH */
    private String enName;

    /** 匹配猫品种 */
    private String breed;

    /** 品种性格解读 */
    private String breedDesc;

    /** 网感标签 JSON 数组 */
    private String tagsJson;

    /** 一句话人设 */
    private String oneLiner;

    /** 养猫人设解读 JSON 数组（3 条） */
    private String readingsJson;

    /** 同款猫友生存指南 */
    private String survivalTip;

    /** 推荐百科文章 ID JSON 数组 */
    private String recommendArticleIds;

    /** 人格原型中心向量 JSON */
    private String centerJson;

    /** 卡片主色 */
    private String color;

    /** 卡片背景图（可空，前端用渐变兜底） */
    private String coverUrl;

    private Integer sort;

    /** 0草稿 1启用 */
    private Integer status;

    private LocalDateTime createdAt;
}
