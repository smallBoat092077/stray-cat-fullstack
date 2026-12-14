package com.straycat.dto;

import lombok.Data;

import java.util.List;

/** 人格测试提交入参 */
@Data
public class PersonalitySubmitDTO {

    private List<PersonalityAnswerDTO> answers;

    /** 答题耗时毫秒，服务端防敷衍校验 */
    private Integer durationMs;
}
