package com.straycat.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 养猫人格测试结果。userId 可空（免登录测试不落库，登录用户提交时落库）。
 */
@Data
@TableName("personality_result")
public class PersonalityResult {

    @TableId(type = IdType.AUTO)
    private Long id;

    /** 登录用户 ID，免登录为 null */
    private Long userId;

    /** 作答 JSON：[{"questionId":1,"optionIndex":2}]，同时用于下次抽题去重 */
    private String answersJson;

    /** 五维得分 JSON {"E":82,"O":61,"C":45,"A":90,"N":73} */
    private String scoresJson;

    /** 匹配的人格类型码 */
    private String typeCode;

    /** 匹配度百分比 */
    private Integer matchPercent;

    /** 答题耗时毫秒（防敷衍） */
    private Integer durationMs;

    private LocalDateTime createdAt;
}
