package com.straycat.vo;

import lombok.Data;

import java.util.List;

/**
 * 对外抽题视图：只有题干、维度、场景标签与打乱后的选项文本，
 * 绝不包含 weights / variantGroup 等服务端计分与去重字段。
 */
@Data
public class PersonalityQuestionVO {

    private Long id;

    private String dimension;

    private String title;

    private String sceneTag;

    /** 已按 questionId 作种子打乱的选项文本 */
    private List<String> options;
}
