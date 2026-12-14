package com.straycat.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.straycat.common.ResultCode;
import com.straycat.exception.BusinessException;
import com.straycat.dto.PersonalityAnswerDTO;
import com.straycat.dto.PersonalitySubmitDTO;
import com.straycat.entity.PersonalityQuestion;
import com.straycat.entity.PersonalityResult;
import com.straycat.entity.PersonalityType;
import com.straycat.entity.WikiArticle;
import com.straycat.mapper.PersonalityQuestionMapper;
import com.straycat.mapper.PersonalityResultMapper;
import com.straycat.mapper.PersonalityTypeMapper;
import com.straycat.mapper.WikiArticleMapper;
import com.straycat.service.PersonalityService;
import com.straycat.vo.PersonalityQuestionVO;
import com.straycat.vo.PersonalityResultVO;
import com.straycat.vo.PersonalityTypeVO;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * 养猫人格测试核心逻辑。
 *
 * <p>抽题：维度配额 + 近期排除 + 场景/变体去重 + LRU 兜底；选项按 questionId 作种子确定性打乱，
 * 判分时用同一顺序还原选项权重，无需在 Redis 保存映射（与 WikiServiceImpl 的无状态判分思路一致）。</p>
 *
 * <p>计分：每题 4 选项对 E/O/C/A/N 各有 −2~+2 权重，服务端累加后归一化到 0-100，
 * 与 8 型中心向量做欧氏距离匹配，取最近一型并换算匹配度。weights 绝不下发前端。</p>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class PersonalityServiceImpl implements PersonalityService {

    private static final List<String> DIMS = List.of("E", "O", "C", "A", "N");

    private static final ObjectMapper MAPPER = new ObjectMapper();

    private final PersonalityQuestionMapper questionMapper;
    private final PersonalityTypeMapper typeMapper;
    private final PersonalityResultMapper resultMapper;
    private final WikiArticleMapper articleMapper;

    // ------------------------------------------------------------------ 用户端

    @Override
    public List<PersonalityQuestionVO> questions(Integer limit, String excludeIds, Long userId) {
        int target = limit == null ? 12 : Math.max(1, Math.min(limit, 20));

        // 1. 近期排除：前端 local storage 传来的 ID + 登录用户最近 3 次历史的题目 ID
        Set<Long> excluded = parseIdList(excludeIds);
        if (userId != null) {
            try {
                List<PersonalityResult> recent = resultMapper.selectList(
                        new LambdaQueryWrapper<PersonalityResult>()
                                .eq(PersonalityResult::getUserId, userId)
                                .orderByDesc(PersonalityResult::getCreatedAt)
                                .last("LIMIT 3"));
                for (PersonalityResult r : recent) {
                    excluded.addAll(answerIds(r.getAnswersJson()));
                }
            } catch (Exception e) {
                log.warn("读取人格测试历史用于去重失败: userId={}, err={}", userId, e.getMessage());
            }
        }

        List<PersonalityQuestion> all = questionMapper.selectList(
                new LambdaQueryWrapper<PersonalityQuestion>()
                        .eq(PersonalityQuestion::getStatus, 1)
                        .orderByAsc(PersonalityQuestion::getSort)
                        .orderByAsc(PersonalityQuestion::getId));
        if (all.isEmpty()) {
            return List.of();
        }

        Map<String, List<PersonalityQuestion>> byDim = all.stream()
                .collect(Collectors.groupingBy(q -> q.getDimension() == null ? "" : q.getDimension()));

        // 2. 每个维度内：先随机打乱，再按 LRU 稳定排序（从未用过的最优先，最久未用的次之）
        Random random = new Random();
        for (List<PersonalityQuestion> list : byDim.values()) {
            Collections.shuffle(list, random);
            list.sort(lruComparator());
        }

        // 3~5. 统一多轮贪心：每轮挑一个"最该被选中"的题，同时兼顾维度均衡与场景压平。
        // 评分优先级：①维度缺口(2-已选数)大的优先 → ②场景已选次数少的优先 → ③场景已满2次的降到最后 → ④LRU。
        // 这样 12 题/5维/10场景的约束下，维度稳定每维≥2、场景稳定≤2。
        Set<Long> pickedIds = new HashSet<>();
        Set<String> usedVariant = new HashSet<>();
        List<PersonalityQuestion> picked = new ArrayList<>();
        Map<String, Integer> dimCount = new HashMap<>();
        Map<String, Integer> sceneCount = new HashMap<>();

        // 候选池：排除近期题目
        List<PersonalityQuestion> candidates = all.stream()
                .filter(q -> !excluded.contains(q.getId()))
                .collect(Collectors.toList());
        // each round 选一题
        while (picked.size() < target && !candidates.isEmpty()) {
            final Map<String, Integer> dc = dimCount;
            final Map<String, Integer> sc = sceneCount;
            java.util.Comparator<PersonalityQuestion> order = (x, y) -> {
                int dx = Math.max(0, 2 - dc.getOrDefault(nvl(x.getDimension()), 0));
                int dy = Math.max(0, 2 - dc.getOrDefault(nvl(y.getDimension()), 0));
                if (dx != dy) return Integer.compare(dy, dx);            // 维度缺口大的优先
                int ox = sc.getOrDefault(nvl(x.getSceneTag()), 0) >= 2 ? 1 : 0;
                int oy = sc.getOrDefault(nvl(y.getSceneTag()), 0) >= 2 ? 1 : 0;
                if (ox != oy) return Integer.compare(ox, oy);             // 场景已满2的排到最后
                int sx = sc.getOrDefault(nvl(x.getSceneTag()), 0);
                int sy = sc.getOrDefault(nvl(y.getSceneTag()), 0);
                if (sx != sy) return Integer.compare(sx, sy);             // 场景次数少的优先
                return lruComparator().compare(x, y);                     // 同频按 LRU
            };
            PersonalityQuestion best = null;
            for (PersonalityQuestion q : candidates) {
                String variant = nvl(q.getVariantGroup());
                if (!variant.isEmpty() && usedVariant.contains(variant)) continue; // 同变体组最多 1 题
                if (best == null || order.compare(q, best) < 0) best = q;
            }
            // 若所有候选都因变体冲突被跳过，则忽略变体约束取 LRU 最久未用的
            if (best == null) {
                best = candidates.stream().sorted(lruComparator()).findFirst().orElse(null);
            }
            if (best == null) break;
            picked.add(best);
            pickedIds.add(best.getId());
            String d = nvl(best.getDimension());
            String s = nvl(best.getSceneTag());
            dimCount.put(d, dimCount.getOrDefault(d, 0) + 1);
            sceneCount.put(s, sceneCount.getOrDefault(s, 0) + 1);
            String variant = nvl(best.getVariantGroup());
            if (!variant.isEmpty()) usedVariant.add(variant);
            candidates.remove(best);
        }

        // 近期排除后候选不足 target 时，用被排除的题按同样贪心补齐（保证题目数量）
        if (picked.size() < target) {
            List<PersonalityQuestion> fallback = all.stream()
                    .filter(q -> !pickedIds.contains(q.getId()))
                    .collect(Collectors.toList());
            while (picked.size() < target && !fallback.isEmpty()) {
                final Map<String, Integer> dc = dimCount;
                final Map<String, Integer> sc = sceneCount;
                java.util.Comparator<PersonalityQuestion> order = (x, y) -> {
                    int dx = Math.max(0, 2 - dc.getOrDefault(nvl(x.getDimension()), 0));
                    int dy = Math.max(0, 2 - dc.getOrDefault(nvl(y.getDimension()), 0));
                    if (dx != dy) return Integer.compare(dy, dx);
                    int sx = sc.getOrDefault(nvl(x.getSceneTag()), 0);
                    int sy = sc.getOrDefault(nvl(y.getSceneTag()), 0);
                    if (sx != sy) return Integer.compare(sx, sy);
                    return lruComparator().compare(x, y);
                };
                PersonalityQuestion best = fallback.stream().sorted(order).findFirst().orElse(null);
                if (best == null) break;
                picked.add(best);
                pickedIds.add(best.getId());
                String d = nvl(best.getDimension());
                String s = nvl(best.getSceneTag());
                dimCount.put(d, dimCount.getOrDefault(d, 0) + 1);
                sceneCount.put(s, sceneCount.getOrDefault(s, 0) + 1);
                fallback.remove(best);
            }
        }

        // 6. 组装 VO（只给题干与打乱后的选项文本）+ 更新 lastUsedAt
        List<PersonalityQuestionVO> vos = new ArrayList<>();
        for (PersonalityQuestion q : picked) {
            PersonalityQuestionVO vo = new PersonalityQuestionVO();
            vo.setId(q.getId());
            vo.setDimension(q.getDimension());
            vo.setTitle(q.getTitle());
            vo.setSceneTag(q.getSceneTag());
            vo.setOptions(shuffledLabels(q));
            vos.add(vo);
            try {
                PersonalityQuestion update = new PersonalityQuestion();
                update.setId(q.getId());
                update.setLastUsedAt(LocalDateTime.now());
                questionMapper.updateById(update);
            } catch (Exception e) {
                log.warn("更新题目 lastUsedAt 失败: id={}, err={}", q.getId(), e.getMessage());
            }
        }
        return vos;
    }

    @Override
    public PersonalityResultVO submit(PersonalitySubmitDTO dto, Long userId) {
        if (dto == null || dto.getAnswers() == null || dto.getAnswers().isEmpty()) {
            throw new BusinessException(ResultCode.PARAM_ERROR);
        }
        // 防敷衍：总时长 < 30s 判无效（前端未传时长则不校验，兼容老版本）
        if (dto.getDurationMs() != null && dto.getDurationMs() < 30_000) {
            throw new BusinessException("作答时间过短，请认真完成后再提交");
        }
        if (dto.getAnswers().size() > 30) {
            throw new BusinessException(ResultCode.PARAM_ERROR);
        }

        List<Long> ids = dto.getAnswers().stream()
                .map(PersonalityAnswerDTO::getQuestionId)
                .filter(id -> id != null)
                .distinct()
                .collect(Collectors.toList());
        if (ids.isEmpty()) {
            throw new BusinessException(ResultCode.PARAM_ERROR);
        }
        Map<Long, PersonalityQuestion> questionMap = questionMapper.selectBatchIds(ids).stream()
                .collect(Collectors.toMap(PersonalityQuestion::getId, q -> q, (a, b) -> a));

        // 累加各维原始权重
        Map<String, Integer> raw = new LinkedHashMap<>();
        for (String d : DIMS) raw.put(d, 0);
        int valid = 0;
        for (PersonalityAnswerDTO answer : dto.getAnswers()) {
            PersonalityQuestion q = questionMap.get(answer.getQuestionId());
            if (q == null) {
                log.warn("人格测试提交含不存在题目: questionId={}", answer.getQuestionId());
                continue;
            }
            List<Map<String, Object>> options = parseOptions(q.getOptionsJson());
            List<Map<String, Object>> shuffled = new ArrayList<>(options);
            if (shuffled.size() > 1) {
                Collections.shuffle(shuffled, new Random(q.getId() == null ? 0L : q.getId()));
            }
            int idx = answer.getOptionIndex() == null ? 0 : answer.getOptionIndex();
            if (idx < 0 || idx >= shuffled.size()) idx = 0;
            if (!shuffled.isEmpty()) {
                Map<String, Object> weights = mapVal(shuffled.get(idx).get("weights"));
                for (String d : DIMS) {
                    raw.put(d, raw.get(d) + intVal(weights.get(d)));
                }
                valid++;
            }
        }
        if (valid == 0) {
            throw new BusinessException(ResultCode.PARAM_ERROR);
        }

        // 归一化到 0-100：中性 50，全 +2 为 100，全 −2 为 0
        Map<String, Integer> scores = new LinkedHashMap<>();
        for (String d : DIMS) {
            int value = 50 + (int) Math.round(raw.get(d) * 50.0 / (2.0 * valid));
            scores.put(d, Math.max(0, Math.min(100, value)));
        }

        // 与 8 型中心向量做欧氏距离匹配
        List<PersonalityType> types = typeMapper.selectList(
                new LambdaQueryWrapper<PersonalityType>().eq(PersonalityType::getStatus, 1));
        PersonalityType best = null;
        double bestDistance = Double.MAX_VALUE;
        for (PersonalityType type : types) {
            Map<String, Object> center = parseMap(type.getCenterJson());
            double distance = 0;
            for (String d : DIMS) {
                double diff = scores.get(d) - intVal(center.get(d));
                distance += diff * diff;
            }
            distance = Math.sqrt(distance);
            if (distance < bestDistance) {
                bestDistance = distance;
                best = type;
            }
        }
        if (best == null) {
            throw new BusinessException("人格类型配置未就绪，请稍后再试");
        }
        int matchPercent = Math.max(60, Math.min(98, (int) Math.round(100 - bestDistance / 4.0)));

        // 组装结果卡片
        PersonalityResultVO vo = toResultVO(best, scores, matchPercent);

        // 登录用户落库（记录答案，供下次去重）
        if (userId != null) {
            try {
                PersonalityResult record = new PersonalityResult();
                record.setUserId(userId);
                record.setAnswersJson(MAPPER.writeValueAsString(dto.getAnswers()));
                record.setScoresJson(MAPPER.writeValueAsString(scores));
                record.setTypeCode(best.getCode());
                record.setMatchPercent(matchPercent);
                record.setDurationMs(dto.getDurationMs());
                record.setCreatedAt(LocalDateTime.now());
                resultMapper.insert(record);
            } catch (Exception e) {
                log.warn("人格测试结果落库失败: userId={}, err={}", userId, e.getMessage());
            }
        }
        return vo;
    }

    @Override
    public List<PersonalityTypeVO> types() {
        List<PersonalityType> types = typeMapper.selectList(
                new LambdaQueryWrapper<PersonalityType>()
                        .eq(PersonalityType::getStatus, 1)
                        .orderByAsc(PersonalityType::getSort)
                        .orderByAsc(PersonalityType::getId));
        return types.stream().map(t -> {
            PersonalityTypeVO vo = new PersonalityTypeVO();
            vo.setId(t.getId());
            vo.setCode(t.getCode());
            vo.setName(t.getName());
            vo.setEnName(t.getEnName());
            vo.setBreed(t.getBreed());
            vo.setBreedDesc(t.getBreedDesc());
            vo.setTags(parseList(t.getTagsJson()));
            vo.setOneLiner(t.getOneLiner());
            vo.setReadings(parseList(t.getReadingsJson()));
            vo.setSurvivalTip(t.getSurvivalTip());
            vo.setRecommendArticleIds(parseLongList(t.getRecommendArticleIds()));
            vo.setColor(t.getColor());
            vo.setCoverUrl(t.getCoverUrl());
            vo.setSort(t.getSort());
            return vo;
        }).collect(Collectors.toList());
    }

    @Override
    public List<PersonalityResultVO> my(Long userId) {
        if (userId == null) return List.of();
        List<PersonalityResult> records = resultMapper.selectList(
                new LambdaQueryWrapper<PersonalityResult>()
                        .eq(PersonalityResult::getUserId, userId)
                        .orderByDesc(PersonalityResult::getCreatedAt)
                        .last("LIMIT 50"));
        if (records.isEmpty()) return List.of();

        // 一次性读出所有人格卡，按 code 建索引，避免逐条查库
        Map<String, PersonalityType> typeByCode = typeMapper.selectList(null).stream()
                .collect(Collectors.toMap(PersonalityType::getCode, t -> t, (a, b) -> a));
        List<PersonalityResultVO> vos = new ArrayList<>();
        for (PersonalityResult record : records) {
            PersonalityType type = typeByCode.get(record.getTypeCode());
            if (type == null) continue;
            Map<String, Integer> scores = parseScoreInts(record.getScoresJson());
            PersonalityResultVO vo = toResultVO(type, scores,
                    record.getMatchPercent() == null ? 0 : record.getMatchPercent());
            vo.setId(record.getId());
            vo.setCreatedAt(record.getCreatedAt() == null ? ""
                    : record.getCreatedAt().toString().replace('T', ' ').substring(0,
                            Math.min(16, record.getCreatedAt().toString().length())));
            vos.add(vo);
        }
        return vos;
    }

    /** 历史记录得分反序列化（值为 Integer） */
    private Map<String, Integer> parseScoreInts(String json) {
        Map<String, Integer> scores = new LinkedHashMap<>();
        for (String d : DIMS) scores.put(d, 50);
        if (json == null || json.isBlank()) return scores;
        try {
            Map<String, Object> parsed = MAPPER.readValue(json, new TypeReference<Map<String, Object>>() {});
            for (String d : DIMS) {
                if (parsed.get(d) != null) scores.put(d, intVal(parsed.get(d)));
            }
        } catch (Exception ignored) {
        }
        return scores;
    }

    // ------------------------------------------------------------------ 管理端

    @Override
    public Page<PersonalityQuestion> adminQuestions(Integer status, String dimension, String keyword,
                                                    Integer pageNum, Integer pageSize) {
        int page = pageNum == null ? 1 : Math.max(1, pageNum);
        int size = pageSize == null ? 20 : Math.max(1, Math.min(pageSize, 100));
        LambdaQueryWrapper<PersonalityQuestion> wrapper = new LambdaQueryWrapper<>();
        if (status != null) wrapper.eq(PersonalityQuestion::getStatus, status);
        if (dimension != null && !dimension.isBlank()) {
            wrapper.eq(PersonalityQuestion::getDimension, dimension.trim());
        }
        if (keyword != null && !keyword.isBlank()) {
            wrapper.like(PersonalityQuestion::getTitle, keyword.trim());
        }
        wrapper.orderByAsc(PersonalityQuestion::getSort).orderByAsc(PersonalityQuestion::getId);
        return questionMapper.selectPage(new Page<>(page, size), wrapper);
    }

    @Override
    public PersonalityQuestion saveQuestion(Map<String, Object> body) {
        if (body == null) throw new BusinessException(ResultCode.PARAM_ERROR);
        Long id = longVal(body.get("id"));
        PersonalityQuestion q = (id == null || id == 0) ? new PersonalityQuestion() : questionMapper.selectById(id);
        if (q == null) throw new BusinessException("题目不存在");
        q.setDimension(strVal(body.get("dimension")));
        q.setTitle(strVal(body.get("title")));
        // options 可由后台传数组或字符串，统一序列化为 JSON 字符串
        Object options = body.get("optionsJson");
        if (options instanceof String) {
            q.setOptionsJson((String) options);
        } else if (options != null) {
            try {
                q.setOptionsJson(MAPPER.writeValueAsString(options));
            } catch (JsonProcessingException e) {
                throw new BusinessException(ResultCode.PARAM_ERROR);
            }
        }
        q.setSceneTag(strVal(body.get("sceneTag")));
        q.setVariantGroup(strVal(body.get("variantGroup")));
        q.setSort(intVal(body.get("sort")));
        q.setStatus(body.get("status") == null ? 0 : intVal(body.get("status")));
        if (q.getCreatedAt() == null) q.setCreatedAt(LocalDateTime.now());
        if (id == null || id == 0) {
            questionMapper.insert(q);
        } else {
            questionMapper.updateById(q);
        }
        return q;
    }

    @Override
    public boolean deleteQuestion(Long id) {
        if (id == null) throw new BusinessException(ResultCode.PARAM_ERROR);
        return questionMapper.deleteById(id) > 0;
    }

    @Override
    public List<PersonalityType> adminTypes() {
        return typeMapper.selectList(
                new LambdaQueryWrapper<PersonalityType>()
                        .orderByAsc(PersonalityType::getSort)
                        .orderByAsc(PersonalityType::getId));
    }

    @Override
    public PersonalityType saveType(Map<String, Object> body) {
        if (body == null) throw new BusinessException(ResultCode.PARAM_ERROR);
        Long id = longVal(body.get("id"));
        PersonalityType t = (id == null || id == 0) ? new PersonalityType() : typeMapper.selectById(id);
        if (t == null) throw new BusinessException("人格类型不存在");
        t.setCode(strVal(body.get("code")));
        t.setName(strVal(body.get("name")));
        t.setEnName(strVal(body.get("enName")));
        t.setBreed(strVal(body.get("breed")));
        t.setBreedDesc(strVal(body.get("breedDesc")));
        t.setTagsJson(jsonStr(body.get("tagsJson"), body.get("tags")));
        t.setOneLiner(strVal(body.get("oneLiner")));
        t.setReadingsJson(jsonStr(body.get("readingsJson"), body.get("readings")));
        t.setSurvivalTip(strVal(body.get("survivalTip")));
        t.setRecommendArticleIds(jsonStr(body.get("recommendArticleIds"), body.get("recommendedArticleIds")));
        t.setCenterJson(jsonStr(body.get("centerJson"), body.get("center")));
        t.setColor(strVal(body.get("color")));
        t.setCoverUrl(strVal(body.get("coverUrl")));
        t.setSort(intVal(body.get("sort")));
        t.setStatus(body.get("status") == null ? 0 : intVal(body.get("status")));
        if (t.getCreatedAt() == null) t.setCreatedAt(LocalDateTime.now());
        if (id == null || id == 0) {
            typeMapper.insert(t);
        } else {
            typeMapper.updateById(t);
        }
        return t;
    }

    @Override
    public boolean deleteType(Long id) {
        if (id == null) throw new BusinessException(ResultCode.PARAM_ERROR);
        return typeMapper.deleteById(id) > 0;
    }

    @Override
    public Map<String, Object> importQuestions(String rawJson) {
        if (rawJson == null || rawJson.isBlank()) {
            throw new BusinessException("导入内容不能为空");
        }
        List<Map<String, Object>> rows;
        try {
            // 兼容顶层数组与 { "questions": [...] } 两种格式
            String trimmed = rawJson.trim();
            if (trimmed.startsWith("{")) {
                Map<String, Object> obj = MAPPER.readValue(trimmed, new TypeReference<Map<String, Object>>() {});
                Object qs = obj.get("questions");
                rows = qs instanceof List ? (List<Map<String, Object>>) qs : List.of();
            } else {
                rows = MAPPER.readValue(trimmed, new TypeReference<List<Map<String, Object>>>() {});
            }
        } catch (Exception e) {
            throw new BusinessException("JSON 解析失败：" + e.getMessage());
        }

        int imported = 0;
        int skipped = 0;
        for (Map<String, Object> row : rows) {
            String title = strVal(row.get("title"));
            if (title.isEmpty()) {
                skipped++;
                continue;
            }
            Long count = questionMapper.selectCount(
                    new LambdaQueryWrapper<PersonalityQuestion>().eq(PersonalityQuestion::getTitle, title));
            if (count != null && count > 0) {
                skipped++;
                continue;
            }
            PersonalQuestionBuilder b = new PersonalQuestionBuilder();
            b.title = title;
            b.dimension = strVal(row.get("dimension"));
            b.sceneTag = strVal(row.get("sceneTag"));
            b.variantGroup = strVal(row.get("variantGroup"));
            b.sort = intVal(row.get("sort"));
            b.optionsJson = jsonStr(row.get("optionsJson"), row.get("options"));
            if (DIMS.stream().noneMatch(d -> d.equals(b.dimension)) || b.optionsJson.isEmpty()) {
                skipped++;
                continue;
            }
            try {
                PersonalityQuestion q = new PersonalityQuestion();
                q.setTitle(b.title);
                q.setDimension(b.dimension);
                q.setSceneTag(b.sceneTag);
                q.setVariantGroup(b.variantGroup);
                q.setSort(b.sort);
                q.setOptionsJson(b.optionsJson);
                q.setStatus(1);
                q.setCreatedAt(LocalDateTime.now());
                questionMapper.insert(q);
                imported++;
            } catch (Exception e) {
                log.warn("人格测试题目导入跳过: title={}, err={}", title, e.getMessage());
                skipped++;
            }
        }
        Map<String, Object> result = new HashMap<>();
        result.put("imported", imported);
        result.put("skipped", skipped);
        return result;
    }

    // ------------------------------------------------------------------ 私有工具

    private static class PersonalQuestionBuilder {
        String title;
        String dimension;
        String sceneTag;
        String variantGroup;
        int sort;
        String optionsJson;
    }

    private PersonalityResultVO toResultVO(PersonalityType type, Map<String, Integer> scores, int matchPercent) {
        PersonalityResultVO vo = new PersonalityResultVO();
        vo.setTypeCode(type.getCode());
        vo.setName(type.getName());
        vo.setEnName(type.getEnName());
        vo.setBreed(type.getBreed());
        vo.setBreedDesc(type.getBreedDesc());
        vo.setTags(parseList(type.getTagsJson()));
        vo.setOneLiner(type.getOneLiner());
        vo.setReadings(parseList(type.getReadingsJson()));
        vo.setSurvivalTip(type.getSurvivalTip());
        vo.setColor(type.getColor());
        vo.setCoverUrl(type.getCoverUrl());
        vo.setScores(scores);
        vo.setMatchPercent(matchPercent);

        List<Long> articleIds = parseLongList(type.getRecommendArticleIds());
        if (!articleIds.isEmpty()) {
            try {
                List<WikiArticle> articles = articleMapper.selectBatchIds(articleIds);
                vo.setRecommended(articles == null ? List.of() : articles);
            } catch (Exception e) {
                log.warn("人格测试推荐文章查询失败: ids={}, err={}", articleIds, e.getMessage());
                vo.setRecommended(List.of());
            }
        } else {
            vo.setRecommended(List.of());
        }
        return vo;
    }

    /** 选项按 questionId 作种子确定性打乱（判分时用同一顺序还原权重） */
    private List<String> shuffledLabels(PersonalityQuestion q) {
        List<String> labels = parseOptions(q.getOptionsJson()).stream()
                .map(o -> strVal(o.get("label")))
                .collect(Collectors.toList());
        if (labels.size() > 1) {
            Collections.shuffle(labels, new Random(q.getId() == null ? 0L : q.getId()));
        }
        return labels;
    }

    private Comparator<PersonalityQuestion> lruComparator() {
        return (a, b) -> {
            LocalDateTime ta = a.getLastUsedAt();
            LocalDateTime tb = b.getLastUsedAt();
            if (ta == null && tb == null) return 0;
            if (ta == null) return -1;
            if (tb == null) return 1;
            return ta.compareTo(tb);
        };
    }

    private List<Map<String, Object>> parseOptions(String json) {
        return parseListOfMap(json);
    }

    private List<Map<String, Object>> parseListOfMap(String json) {
        if (json == null || json.isBlank()) return new ArrayList<>();
        try {
            return MAPPER.readValue(json, new TypeReference<List<Map<String, Object>>>() {});
        } catch (Exception e) {
            log.warn("人格测试 JSON 数组解析失败: {}", json);
            return new ArrayList<>();
        }
    }

    private Map<String, Object> parseMap(String json) {
        if (json == null || json.isBlank()) return Map.of();
        try {
            return MAPPER.readValue(json, new TypeReference<Map<String, Object>>() {});
        } catch (Exception e) {
            return Map.of();
        }
    }

    private List<String> parseList(String json) {
        if (json == null || json.isBlank()) return List.of();
        try {
            List<String> list = MAPPER.readValue(json, new TypeReference<List<String>>() {});
            return list == null ? List.of() : list;
        } catch (Exception e) {
            return List.of();
        }
    }

    private List<Long> parseLongList(String json) {
        if (json == null || json.isBlank()) return List.of();
        try {
            List<Long> list = MAPPER.readValue(json, new TypeReference<List<Long>>() {});
            return list == null ? List.of() : list;
        } catch (Exception e) {
            return List.of();
        }
    }

    private Set<Long> parseIdList(String ids) {
        Set<Long> set = new HashSet<>();
        if (ids == null || ids.isBlank()) return set;
        for (String part : ids.split(",")) {
            try {
                set.add(Long.parseLong(part.trim()));
            } catch (NumberFormatException ignored) {
            }
        }
        return set;
    }

    private Set<Long> answerIds(String answersJson) {
        Set<Long> set = new HashSet<>();
        if (answersJson == null || answersJson.isBlank()) return set;
        try {
            List<Map<String, Object>> answers = MAPPER.readValue(answersJson,
                    new TypeReference<List<Map<String, Object>>>() {});
            for (Map<String, Object> a : answers) {
                Long id = longVal(a.get("questionId"));
                if (id != null) set.add(id);
            }
        } catch (Exception ignored) {
        }
        return set;
    }

    private String jsonStr(Object primary, Object fallback) {
        Object value = primary != null ? primary : fallback;
        if (value == null) return "[]";
        if (value instanceof String) {
            String s = ((String) value).trim();
            return s.isEmpty() ? "[]" : s;
        }
        try {
            return MAPPER.writeValueAsString(value);
        } catch (JsonProcessingException e) {
            return "[]";
        }
    }

    private Map<String, Object> mapVal(Object value) {
        if (value instanceof Map) return (Map<String, Object>) value;
        return Map.of();
    }

    private String strVal(Object value) {
        return value == null ? "" : String.valueOf(value).trim();
    }

    private int intVal(Object value) {
        if (value == null) return 0;
        try {
            return Integer.parseInt(String.valueOf(value).trim());
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    private Long longVal(Object value) {
        if (value == null) return null;
        try {
            long l = Long.parseLong(String.valueOf(value).trim());
            return l == 0 ? null : l;
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private String nvl(String s) {
        return s == null ? "" : s;
    }
}
