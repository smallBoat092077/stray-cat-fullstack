package com.straycat.controller;

import com.straycat.common.Result;
import com.straycat.common.ResultCode;
import com.straycat.dto.PersonalitySubmitDTO;
import com.straycat.interceptor.AuthInterceptor;
import com.straycat.service.PersonalityService;
import com.straycat.vo.PersonalityQuestionVO;
import com.straycat.vo.PersonalityResultVO;
import com.straycat.vo.PersonalityTypeVO;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * 猫咪百科 · 养猫人格测试（用户端）。趣味互动，非心理诊断。
 */
@Tag(name = "养猫人格测试", description = "猫咪百科趣味人格卡接口")
@RestController
@RequestMapping("/wiki/personality")
@RequiredArgsConstructor
public class PersonalityController {

    private final PersonalityService personalityService;

    @GetMapping("/questions")
    @Operation(summary = "智能抽题（维度配额+近期排除+场景去重），不下发权重")
    public Result<List<PersonalityQuestionVO>> questions(
            @RequestParam(defaultValue = "12") Integer limit,
            @RequestParam(required = false) String excludeIds,
            HttpServletRequest request) {
        Long userId = (Long) request.getAttribute(AuthInterceptor.USER_ID_ATTR);
        return Result.success(personalityService.questions(limit, excludeIds, userId));
    }

    @PostMapping("/submit")
    @Operation(summary = "提交作答，服务端计分并匹配人格卡；登录用户落库")
    public Result<PersonalityResultVO> submit(@RequestBody PersonalitySubmitDTO dto,
                                              HttpServletRequest request) {
        Long userId = (Long) request.getAttribute(AuthInterceptor.USER_ID_ATTR);
        return Result.success(personalityService.submit(dto, userId));
    }

    @GetMapping("/types")
    @Operation(summary = "8 型人格卡展示数据（引导页预览）")
    public Result<List<PersonalityTypeVO>> types() {
        return Result.success(personalityService.types());
    }

    @GetMapping("/my")
    @Operation(summary = "我的测试历史（需登录）")
    public Result<?> my(HttpServletRequest request) {
        Long userId = (Long) request.getAttribute(AuthInterceptor.USER_ID_ATTR);
        if (userId == null) {
            return Result.error(ResultCode.UNAUTHORIZED);
        }
        return Result.success(personalityService.my(userId));
    }
}
