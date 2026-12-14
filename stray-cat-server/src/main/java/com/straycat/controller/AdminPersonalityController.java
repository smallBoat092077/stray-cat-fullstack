package com.straycat.controller;

import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.straycat.annotation.RequireRole;
import com.straycat.common.Result;
import com.straycat.entity.PersonalityQuestion;
import com.straycat.entity.PersonalityType;
import com.straycat.service.PersonalityService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

/**
 * 猫咪百科 · 养猫人格测试（管理端）：题库 CRUD、人格卡配置、批量导入。
 */
@Tag(name = "养猫人格测试维护（管理员）")
@RestController
@RequestMapping("/admin/personality")
@RequiredArgsConstructor
public class AdminPersonalityController {

    private final PersonalityService personalityService;

    @GetMapping("/questions")
    @Operation(summary = "题库分页列表")
    @RequireRole(3)
    public Result<Page<PersonalityQuestion>> questions(
            @RequestParam(required = false) Integer status,
            @RequestParam(required = false) String dimension,
            @RequestParam(required = false) String keyword,
            @RequestParam(defaultValue = "1") Integer pageNum,
            @RequestParam(defaultValue = "20") Integer pageSize) {
        return Result.success(personalityService.adminQuestions(status, dimension, keyword, pageNum, pageSize));
    }

    @PostMapping("/questions")
    @Operation(summary = "新增/更新题目")
    @RequireRole(3)
    public Result<PersonalityQuestion> saveQuestion(@RequestBody Map<String, Object> body) {
        return Result.success(personalityService.saveQuestion(body));
    }

    @DeleteMapping("/questions/{id}")
    @Operation(summary = "删除题目")
    @RequireRole(3)
    public Result<Boolean> deleteQuestion(@PathVariable Long id) {
        return Result.success(personalityService.deleteQuestion(id));
    }

    @PostMapping("/questions/import")
    @Operation(summary = "批量导入题库（按题干去重）")
    @RequireRole(3)
    public Result<Map<String, Object>> importQuestions(@RequestBody Map<String, Object> body) {
        Object raw = body == null ? null : body.get("rawJson");
        if (!(raw instanceof String)) {
            return Result.error(2001, "rawJson 不能为空");
        }
        return Result.success(personalityService.importQuestions((String) raw));
    }

    @GetMapping("/types")
    @Operation(summary = "人格卡配置列表（含草稿）")
    @RequireRole(3)
    public Result<List<PersonalityType>> types() {
        return Result.success(personalityService.adminTypes());
    }

    @PostMapping("/types")
    @Operation(summary = "新增/更新人格卡配置")
    @RequireRole(3)
    public Result<PersonalityType> saveType(@RequestBody Map<String, Object> body) {
        return Result.success(personalityService.saveType(body));
    }

    @DeleteMapping("/types/{id}")
    @Operation(summary = "删除人格卡配置")
    @RequireRole(3)
    public Result<Boolean> deleteType(@PathVariable Long id) {
        return Result.success(personalityService.deleteType(id));
    }
}
