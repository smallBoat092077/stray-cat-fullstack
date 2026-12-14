package com.straycat.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 养猫人格测试题库。
 * optionsJson 形如 [{"label":"选项文本","weights":{"E":2,"O":1,"C":0,"A":0,"N":0}}, ...]；
 * weights 只在服务端计分使用，绝不下发给小程序端。
 */
@Data
@TableName("personality_question")
public class PersonalityQuestion {

    @TableId(type = IdType.AUTO)
    private Long id;

    /** E/O/C/A/N 五维之一 */
    private String dimension;

    /** 题干 */
    private String title;

    /** 选项 JSON（含权重，服务端专用） */
    private String optionsJson;

    /** 场景标签：出门/吃饭/睡觉/猫犯错/社交/工作/铲屎/看病/买买买/猫互动 */
    private String sceneTag;

    /** 语义变体组，同组每次最多出 1 题 */
    private String variantGroup;

    /** 最近一次被抽中的时间，LRU 兜底用 */
    private LocalDateTime lastUsedAt;

    /** 排序 */
    private Integer sort;

    /** 0草稿 1启用 */
    private Integer status;

    private LocalDateTime createdAt;
}
