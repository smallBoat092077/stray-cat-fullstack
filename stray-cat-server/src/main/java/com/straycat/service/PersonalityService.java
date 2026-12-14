package com.straycat.service;

import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.straycat.dto.PersonalitySubmitDTO;
import com.straycat.entity.PersonalityQuestion;
import com.straycat.entity.PersonalityResult;
import com.straycat.entity.PersonalityType;
import com.straycat.vo.PersonalityQuestionVO;
import com.straycat.vo.PersonalityResultVO;
import com.straycat.vo.PersonalityTypeVO;

import java.util.List;
import java.util.Map;

public interface PersonalityService {

    /** 智能抽题：维度配额 + 近期排除 + 场景/变体去重 + LRU 兜底 */
    List<PersonalityQuestionVO> questions(Integer limit, String excludeIds, Long userId);

    /** 服务端计分、匹配人格、组装卡片；登录用户落库 */
    PersonalityResultVO submit(PersonalitySubmitDTO dto, Long userId);

    /** 8 型展示数据（引导页预览） */
    List<PersonalityTypeVO> types();

    /** 我的测试历史（含完整人格卡，供历史页直接渲染） */
    List<PersonalityResultVO> my(Long userId);

    // ---- 管理端 ----

    Page<PersonalityQuestion> adminQuestions(Integer status, String dimension, String keyword, Integer pageNum, Integer pageSize);

    PersonalityQuestion saveQuestion(Map<String, Object> body);

    boolean deleteQuestion(Long id);

    List<PersonalityType> adminTypes();

    PersonalityType saveType(Map<String, Object> body);

    boolean deleteType(Long id);

    /** 批量导入题库，返回 {imported, skipped} */
    Map<String, Object> importQuestions(String rawJson);
}
