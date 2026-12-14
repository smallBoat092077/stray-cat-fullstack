package com.straycat.vo;

import com.straycat.entity.WikiArticle;
import lombok.Data;

import java.util.List;
import java.util.Map;

/** 人格测试结果视图：卡片 + 五维 + 推荐文章 */
@Data
public class PersonalityResultVO {

    private Long id;

    private String typeCode;

    /** 提交时间（历史列表展示用） */
    private String createdAt;

    private String name;

    private String enName;

    private String breed;

    private String breedDesc;

    private List<String> tags;

    private String oneLiner;

    private List<String> readings;

    private String survivalTip;

    /** 推荐文章（已查库，前端可直接渲染） */
    private List<WikiArticle> recommended;

    /** 五维得分 0-100 */
    private Map<String, Integer> scores;

    /** 匹配度 60-98 */
    private Integer matchPercent;

    private String color;

    private String coverUrl;
}
