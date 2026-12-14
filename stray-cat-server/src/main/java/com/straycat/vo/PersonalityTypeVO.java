package com.straycat.vo;

import lombok.Data;

import java.util.List;
import java.util.Map;

/** 人格卡片展示视图（引导页预览与结果页共用） */
@Data
public class PersonalityTypeVO {

    private Long id;

    private String code;

    private String name;

    private String enName;

    private String breed;

    private String breedDesc;

    private List<String> tags;

    private String oneLiner;

    private List<String> readings;

    private String survivalTip;

    private List<Long> recommendArticleIds;

    private String color;

    private String coverUrl;

    private Integer sort;

    /** 结果页才有：五维得分 */
    private Map<String, Integer> scores;

    /** 结果页才有：匹配度 */
    private Integer matchPercent;
}
