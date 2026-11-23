package com.straycat.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.straycat.common.ResultCode;
import com.straycat.entity.CatProfile;
import com.straycat.entity.CatTransferPost;
import com.straycat.entity.ExternalCatSource;
import com.straycat.entity.SysUser;
import com.straycat.exception.BusinessException;
import com.straycat.mapper.CatTransferPostMapper;
import com.straycat.mapper.ExternalCatSourceMapper;
import com.straycat.mapper.LostCatPostMapper;
import com.straycat.mapper.SysUserMapper;
import com.straycat.request.ExternalSourceBackfillRequest;
import com.straycat.request.ExternalSourceReportRequest;
import com.straycat.request.LostCatPostRequest;
import com.straycat.service.CatProfileService;
import com.straycat.service.ContentSecurityService;
import com.straycat.service.ExternalCatSourceService;
import com.straycat.service.LostCatPostService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

@Slf4j
@Service
@RequiredArgsConstructor
public class ExternalCatSourceServiceImpl implements ExternalCatSourceService {

    private static final int STATUS_PENDING = 0;
    private static final int STATUS_PASSED = 1;
    private static final int STATUS_REJECTED = 2;
    private static final int STATUS_IGNORED = 3;
    private static final int STATUS_REPORTED = 4;

    private static final int REPORT_LOST = 1;
    private static final int REPORT_TRANSFER = 2;
    private static final int REPORT_STRAY = 3;

    private static final String PHONE_PATTERN = "1[3-9]\\d{9}";

    private final ExternalCatSourceMapper sourceMapper;
    private final LostCatPostService lostCatPostService;
    private final LostCatPostMapper lostCatPostMapper;
    private final CatTransferPostMapper catTransferPostMapper;
    private final CatProfileService catProfileService;
    private final SysUserMapper sysUserMapper;
    private final ContentSecurityService contentSecurityService;
    private final ObjectMapper objectMapper = new ObjectMapper();

    @Override
    @Transactional(rollbackFor = Exception.class)
    public Map<String, Object> importJson(Long userId, String rawJson) {
        if (isBlank(rawJson)) {
            throw new BusinessException(ResultCode.PARAM_MISSING.getCode(), "请粘贴 JSON 原文");
        }
        JsonNode root;
        try {
            root = objectMapper.readTree(rawJson);
        } catch (Exception e) {
            throw new BusinessException(ResultCode.PARAM_ERROR.getCode(), "JSON 格式不正确：" + e.getMessage());
        }
        if (root == null) {
            throw new BusinessException(ResultCode.PARAM_ERROR.getCode(), "JSON 内容为空");
        }

        String platform = text(root.path("meta"), "source");
        if (isBlank(platform)) {
            platform = "外部平台";
        }
        List<JsonNode> nodes = new ArrayList<>();
        collect(root, "adoption_posts", nodes);
        collect(root, "lost_cat_posts", nodes);
        collect(root, "lost_cats", nodes);
        collect(root, "records", nodes);
        if (nodes.isEmpty() && root.isArray()) {
            root.forEach(nodes::add);
        }
        if (nodes.isEmpty()) {
            throw new BusinessException(ResultCode.PARAM_ERROR.getCode(),
                    "未找到 adoption_posts / lost_cat_posts / records 数组");
        }

        int imported = 0;
        int skipped = 0;
        LocalDateTime now = LocalDateTime.now();
        for (JsonNode node : nodes) {
            ExternalCatSource entity = buildFromNode(node, platform, userId, now);
            Long exists = sourceMapper.selectCount(new LambdaQueryWrapper<ExternalCatSource>()
                    .eq(ExternalCatSource::getDupKey, entity.getDupKey()));
            if (exists != null && exists > 0) {
                skipped++;
                continue;
            }
            entity.setStatus(STATUS_PENDING);
            entity.setCreatedAt(now);
            entity.setUpdatedAt(now);
            sourceMapper.insert(entity);
            imported++;
        }

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("total", nodes.size());
        result.put("imported", imported);
        result.put("skipped", skipped);
        return result;
    }

    @Override
    public Page<ExternalCatSource> list(Integer status, String category, String keyword,
                                        Integer pageNum, Integer pageSize) {
        LambdaQueryWrapper<ExternalCatSource> w = new LambdaQueryWrapper<>();
        if (status != null) {
            w.eq(ExternalCatSource::getStatus, status);
        }
        if (!isBlank(category)) {
            w.and(x -> x.eq(ExternalCatSource::getCategoryFinal, category.trim())
                    .or().eq(ExternalCatSource::getCategoryAi, category.trim()));
        }
        if (!isBlank(keyword)) {
            String kw = keyword.trim();
            w.and(x -> x.like(ExternalCatSource::getTitle, kw)
                    .or().like(ExternalCatSource::getAuthor, kw)
                    .or().like(ExternalCatSource::getSourceLocation, kw));
        }
        w.orderByDesc(ExternalCatSource::getCreatedAt);
        return sourceMapper.selectPage(new Page<>(pageNum == null ? 1 : pageNum, pageSize == null ? 20 : pageSize), w);
    }

    @Override
    public ExternalCatSource detail(Long id) {
        if (id == null) {
            throw new BusinessException(ResultCode.PARAM_MISSING.getCode(), "缺少线索 id");
        }
        return sourceMapper.selectById(id);
    }

    @Override
    public void review(Long id, Long reviewerId, Integer status, String reviewNote) {
        if (id == null || status == null || (status != STATUS_PASSED
                && status != STATUS_REJECTED && status != STATUS_IGNORED)) {
            throw new BusinessException(ResultCode.PARAM_ERROR.getCode(), "审核参数不正确");
        }
        ExternalCatSource source = sourceMapper.selectById(id);
        if (source == null) {
            throw new BusinessException("线索不存在");
        }
        if (source.getStatus() != STATUS_PENDING) {
            throw new BusinessException("该线索已处理，不能重复审核");
        }
        if (status == STATUS_REJECTED && isBlank(reviewNote)) {
            throw new BusinessException("驳回需填写原因");
        }
        source.setStatus(status);
        source.setReviewNote(trimToNull(reviewNote));
        source.setReviewerId(reviewerId);
        source.setReviewedAt(LocalDateTime.now());
        source.setUpdatedAt(LocalDateTime.now());
        sourceMapper.updateById(source);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public Long report(Long id, Long operatorId, ExternalSourceReportRequest req) {
        if (id == null || req == null || req.getReportType() == null) {
            throw new BusinessException(ResultCode.PARAM_MISSING.getCode(), "缺少上报参数");
        }
        ExternalCatSource source = sourceMapper.selectById(id);
        if (source == null) {
            throw new BusinessException("线索不存在");
        }
        if (source.getStatus() != STATUS_PASSED) {
            throw new BusinessException("只有审核通过的线索才能上报");
        }

        int type = req.getReportType();
        String images = requireUploadedImages(req.getImages(), "猫咪照片");
        Long targetId;
        if (type == REPORT_LOST) {
            targetId = reportLost(source, operatorId, req, images);
        } else if (type == REPORT_TRANSFER) {
            targetId = reportTransfer(operatorId, req, images);
        } else if (type == REPORT_STRAY) {
            targetId = reportStray(operatorId, req, images);
        } else {
            throw new BusinessException(ResultCode.PARAM_ERROR.getCode(), "上报目标不正确");
        }

        source.setStatus(STATUS_REPORTED);
        source.setReportType(type);
        source.setTargetId(targetId);
        source.setUpdatedAt(LocalDateTime.now());
        sourceMapper.updateById(source);
        return targetId;
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public Long save(Long userId, com.straycat.request.ExternalSourceSaveRequest req) {
        if (req == null) {
            throw new BusinessException(ResultCode.PARAM_MISSING.getCode(), "缺少线索参数");
        }
        requireText(req.getPlatform(), "平台");
        requireText(req.getSourcePostId(), "帖子ID");
        requireText(req.getTitle(), "标题");

        String platform = req.getPlatform().trim();
        String postId = req.getSourcePostId().trim();
        String dupKey = platform + ":" + postId;
        LocalDateTime now = LocalDateTime.now();

        if (req.getId() == null) {
            // 新增：去重键唯一
            Long exists = sourceMapper.selectCount(new LambdaQueryWrapper<ExternalCatSource>()
                    .eq(ExternalCatSource::getDupKey, dupKey));
            if (exists != null && exists > 0) {
                throw new BusinessException("该平台的这条帖子已存在，请勿重复新增");
            }
            ExternalCatSource entity = new ExternalCatSource();
            applySaveFields(entity, req);
            entity.setDupKey(dupKey);
            entity.setCategoryAi("other");
            entity.setConfidence(0d);
            entity.setDupScore(0);
            entity.setStatus(STATUS_PENDING);
            entity.setCreatedBy(userId);
            entity.setCreatedAt(now);
            entity.setUpdatedAt(now);
            sourceMapper.insert(entity);
            return entity.getId();
        }

        // 编辑：已上报禁止编辑
        ExternalCatSource entity = sourceMapper.selectById(req.getId());
        if (entity == null) {
            throw new BusinessException("线索不存在");
        }
        if (entity.getStatus() == STATUS_REPORTED) {
            throw new BusinessException("该线索已上报，不能编辑");
        }
        Long dup = sourceMapper.selectCount(new LambdaQueryWrapper<ExternalCatSource>()
                .eq(ExternalCatSource::getDupKey, dupKey)
                .ne(ExternalCatSource::getId, entity.getId()));
        if (dup != null && dup > 0) {
            throw new BusinessException("该平台的这条帖子已存在，请勿重复");
        }
        applySaveFields(entity, req);
        entity.setDupKey(dupKey);
        entity.setUpdatedAt(now);
        sourceMapper.updateById(entity);
        return entity.getId();
    }

    @Override
    public void backfillSourceFields(Long id, ExternalSourceBackfillRequest req) {
        if (id == null || req == null) {
            throw new BusinessException(ResultCode.PARAM_MISSING.getCode(), "缺少回填参数");
        }
        ExternalCatSource entity = sourceMapper.selectById(id);
        if (entity == null) {
            throw new BusinessException("线索不存在");
        }
        if (entity.getStatus() == STATUS_REPORTED) {
            throw new BusinessException("该线索已上报，不能回填来源信息");
        }

        LocalDateTime publishTime = null;
        String rawPublishTime = req.getPublishTime();
        if (!isBlank(rawPublishTime)) {
            publishTime = parseTime(rawPublishTime);
            if (publishTime == null) {
                throw new BusinessException(ResultCode.PARAM_ERROR.getCode(),
                        "发布时间格式不正确，请使用 yyyy-MM-dd HH:mm:ss");
            }
        }

        // 用 UpdateWrapper 显式 set(null)，支持把错误采集的字段清空
        sourceMapper.update(new LambdaUpdateWrapper<ExternalCatSource>()
                .eq(ExternalCatSource::getId, id)
                .set(ExternalCatSource::getAuthor, trimToNull(req.getAuthor()))
                .set(ExternalCatSource::getSourceLocation, trimToNull(req.getSourceLocation()))
                .set(ExternalCatSource::getPublishTime, publishTime)
                .set(ExternalCatSource::getUpdatedAt, LocalDateTime.now()));
    }

    private void applySaveFields(ExternalCatSource entity, com.straycat.request.ExternalSourceSaveRequest req) {
        entity.setPlatform(req.getPlatform().trim());
        entity.setSourcePostId(req.getSourcePostId().trim());
        entity.setTitle(req.getTitle().trim());
        entity.setSourceUrl(trimToNull(req.getSourceUrl()));
        entity.setAuthor(trimToNull(req.getAuthor()));
        entity.setContent(trimToNull(req.getContent()));
        entity.setSourceLocation(trimToNull(req.getSourceLocation()));
        entity.setPublishTime(req.getPublishTime());
        entity.setCategoryFinal(isBlank(req.getCategoryFinal()) ? "other" : req.getCategoryFinal().trim());
        entity.setReviewNote(trimToNull(req.getReviewNote()));
    }

    @Override
    public void delete(Long id) {
        if (id == null) {
            throw new BusinessException(ResultCode.PARAM_MISSING.getCode(), "缺少线索 id");
        }
        ExternalCatSource source = sourceMapper.selectById(id);
        if (source == null) {
            throw new BusinessException("线索不存在");
        }
        if (source.getStatus() == STATUS_REPORTED) {
            throw new BusinessException("该线索已上报，不能删除");
        }
        sourceMapper.deleteById(id);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public int batchDelete(List<Long> ids) {
        if (ids == null || ids.isEmpty()) {
            throw new BusinessException(ResultCode.PARAM_MISSING.getCode(), "请先勾选要删除的线索");
        }
        int deleted = 0;
        for (Long id : ids) {
            if (id == null) continue;
            ExternalCatSource source = sourceMapper.selectById(id);
            if (source == null || source.getStatus() == STATUS_REPORTED) {
                continue; // 已上报或不存在：跳过
            }
            sourceMapper.deleteById(id);
            deleted++;
        }
        return deleted;
    }

    private Long reportLost(ExternalCatSource source, Long operatorId,
                            ExternalSourceReportRequest req, String images) {
        // 前端表单统一填 name；老调用方可能只传 catName，二者取其一即可
        String catName = isBlank(req.getCatName()) ? req.getName() : req.getCatName();
        requireText(catName, "猫咪名字");
        requireText(req.getCoatDesc(), "毛色花纹");
        requireText(req.getAddressDesc(), "走失地点");
        requireText(req.getProvinceCode(), "省份编码");
        if (req.getLostAt() == null) {
            throw new BusinessException(ResultCode.PARAM_MISSING.getCode(),
                    "请填写走失时间（发布时间不等于走失时间，请人工确认）");
        }
        requireCoord(req.getLatitude(), req.getLongitude());

        LostCatPostRequest postReq = new LostCatPostRequest();
        postReq.setCatName(catName.trim());
        postReq.setCoatDesc(req.getCoatDesc());
        postReq.setImages(images);
        postReq.setLostAt(req.getLostAt());
        postReq.setLatitude(req.getLatitude());
        postReq.setLongitude(req.getLongitude());
        postReq.setAddressDesc(req.getAddressDesc());
        postReq.setProvinceCode(req.getProvinceCode());
        postReq.setCityCode(req.getCityCode());
        postReq.setDistrictCode(req.getDistrictCode());
        // 管理员代发：联系方式走站内消息，不公开外部作者联系方式
        postReq.setContactWay("inapp");
        postReq.setContactValue(String.valueOf(operatorId));
        Long id = lostCatPostService.create(operatorId, postReq);

        com.straycat.entity.LostCatPost patch = new com.straycat.entity.LostCatPost();
        patch.setId(id);
        patch.setAuditStatus(1);
        patch.setReviewerId(operatorId);
        patch.setReviewedAt(LocalDateTime.now());
        patch.setUpdatedAt(LocalDateTime.now());
        lostCatPostMapper.updateById(patch);
        return id;
    }

    private Long reportTransfer(Long operatorId, ExternalSourceReportRequest req, String images) {
        requireText(req.getName(), "猫咪名字");
        requireText(req.getBreed(), "品种");
        requireText(req.getReason(), "转让原因");
        if (images.split(",").length > 6) {
            throw new BusinessException("转让照片最多 6 张");
        }

        String phone = isBlank(req.getContactPhone()) ? null : req.getContactPhone().replaceAll("[\\s-]", "");
        if (isBlank(phone)) {
            SysUser admin = sysUserMapper.selectById(operatorId);
            phone = admin == null ? null : admin.getPhone();
        }
        if (isBlank(phone) || !phone.matches(PHONE_PATTERN)) {
            throw new BusinessException("请填写正确的 11 位联系手机号");
        }

        contentSecurityService.check(operatorId, ContentSecurityService.SCENE_SOCIAL,
                req.getName(), req.getBreed(), req.getHealthNote(), req.getPersonality(),
                req.getReason(), req.getRequirement(), req.getDescription());

        CatTransferPost post = new CatTransferPost();
        post.setUserId(operatorId);
        post.setCatName(req.getName().trim());
        post.setBreed(req.getBreed().trim());
        post.setAgeMonths(req.getAgeMonths());
        post.setGender(isBlank(req.getGender()) ? "未知" : req.getGender().trim());
        post.setNeutered(req.getNeutered() == null ? 0 : req.getNeutered());
        post.setVaccinated(req.getVaccinated() == null ? 0 : req.getVaccinated());
        post.setHealthNote(req.getHealthNote());
        post.setPersonality(req.getPersonality());
        post.setProvinceCode(req.getProvinceCode());
        post.setCityCode(req.getCityCode());
        post.setDistrictCode(req.getDistrictCode());
        post.setAddressHint(isBlank(req.getAddressHint()) ? req.getAddressDesc() : req.getAddressHint());
        post.setReason(req.getReason().trim());
        post.setRequirement(req.getRequirement());
        post.setPhotos(images);
        post.setContactName(isBlank(req.getContactName()) ? "平台运营" : req.getContactName().trim());
        post.setContactPhone(phone);
        post.setStatus(1);
        post.setViewCount(0);
        post.setApplyCount(0);
        post.setReviewerId(operatorId);
        post.setReviewRemark("外部公开信息，经后台人工审核后上报");
        post.setReviewedAt(LocalDateTime.now());
        post.setCreatedAt(LocalDateTime.now());
        post.setUpdatedAt(LocalDateTime.now());
        catTransferPostMapper.insert(post);
        return post.getId();
    }

    private Long reportStray(Long operatorId, ExternalSourceReportRequest req, String images) {
        requireText(req.getName(), "猫咪名字");
        requireText(req.getAddressDesc(), "发现地点");
        requireText(req.getProvinceCode(), "省份编码");
        requireText(req.getEnvironmentDesc(), "周边环境描述");
        requireCoord(req.getLatitude(), req.getLongitude());
        String envImages = requireUploadedImages(req.getEnvironmentImages(), "周边环境照片");

        CatProfile cat = new CatProfile();
        cat.setName(req.getName().trim());
        cat.setGender(req.getGenderCode() == null ? 2 : req.getGenderCode());
        cat.setAgeEstimate(req.getAgeEstimate());
        cat.setBreed(req.getBreed());
        cat.setColor(req.getColor());
        cat.setPersonality(req.getPersonality());
        cat.setHealthStatus(req.getHealthStatus() == null ? 0 : req.getHealthStatus());
        cat.setLifeStatus(req.getLifeStatus() == null ? 0 : req.getLifeStatus());
        cat.setLatitude(req.getLatitude());
        cat.setLongitude(req.getLongitude());
        cat.setLocationDesc(req.getAddressDesc());
        cat.setLocationName(isBlank(req.getLocationName()) ? req.getAddressDesc() : req.getLocationName());
        cat.setProvinceCode(req.getProvinceCode());
        cat.setCityCode(req.getCityCode());
        cat.setDistrictCode(req.getDistrictCode());
        cat.setDiscovererId(operatorId);
        cat.setDescription(req.getDescription() == null ? "外部公开信息，经后台人工审核后上报" : req.getDescription());
        cat.setImages(images);
        cat.setCoverImage(images.split(",")[0]);
        cat.setEnvironmentImages(envImages);
        cat.setEnvironmentDesc(req.getEnvironmentDesc().trim());
        return catProfileService.reportCat(cat);
    }

    private ExternalCatSource buildFromNode(JsonNode node, String platform, Long userId, LocalDateTime now) {
        String postId = text(node, "post_id", "id", "note_id");
        String sourceUrl = text(node, "source_url", "url", "link");
        String title = text(node, "title");
        String author = text(node, "author", "user");
        String location = text(node, "location", "address", "city");
        String description = text(node, "description", "content", "desc", "text");
        String rawCategory = text(node, "category", "type");
        String reward = text(node, "reward");
        int imageCount = node.path("image_count").asInt(0);
        List<String> tags = tagsOf(node);

        if (isBlank(postId)) {
            postId = UUID.nameUUIDFromBytes((sourceUrl + "|" + title + "|" + author).getBytes()).toString();
        }

        String category = classify(rawCategory, title, description, tags);
        String allText = title + " " + description + " " + String.join(" ", tags);
        String breed = extractKeyword(allText,
                "布偶", "美短", "英短", "三花", "狸花", "橘猫", "蓝猫", "矮脚", "长毛");
        String color = extractKeyword(allText,
                "三花", "橘", "狸花", "纯白", "黑白", "奶牛", "长毛");
        String health = extractKeyword(allText, "已驱虫", "已绝育", "已疫苗", "已绝育已疫苗");
        double confidence = 0.5;
        if (!isBlank(description)) confidence += 0.15;
        if (!isBlank(location)) confidence += 0.1;
        if (!isBlank(text(node, "publish_time", "published_at", "time", "date"))) confidence += 0.1;
        if (!tags.isEmpty()) confidence += 0.1;
        confidence = Math.min(confidence, 0.95);

        Map<String, Object> suggestion = new LinkedHashMap<>();
        suggestion.put("category", category);
        suggestion.put("catName", null);
        suggestion.put("breed", breed);
        suggestion.put("color", color);
        suggestion.put("health", health);
        suggestion.put("location", location);
        suggestion.put("publishTime", text(node, "publish_time", "published_at", "time", "date"));
        suggestion.put("reward", reward);
        suggestion.put("imageCount", imageCount);
        suggestion.put("confidence", confidence);
        suggestion.put("missing", missingFields(description, imageCount, location));
        suggestion.put("basis", "根据标题、标签与原文关键词提取；正文/图片缺失时不下结论");

        ExternalCatSource entity = new ExternalCatSource();
        entity.setPlatform(platform);
        entity.setSourcePostId(postId);
        entity.setSourceUrl(sourceUrl);
        entity.setAuthor(author);
        entity.setTitle(title);
        entity.setContent(description);
        entity.setSourceLocation(location);
        entity.setPublishTime(parseTime(text(node, "publish_time", "published_at", "time", "date")));
        entity.setRawJson(node.toString());
        entity.setCategoryAi(category);
        entity.setAiSuggestion(toJson(suggestion));
        entity.setConfidence(confidence);
        entity.setDupKey(platform + ":" + postId);
        entity.setDupScore(dupScore(title, author, location));
        entity.setCreatedBy(userId);
        entity.setCreatedAt(now);
        entity.setUpdatedAt(now);
        return entity;
    }

    private Integer dupScore(String title, String author, String location) {
        if (isBlank(title)) {
            return 0;
        }
        List<ExternalCatSource> recent = sourceMapper.selectList(new LambdaQueryWrapper<ExternalCatSource>()
                .orderByDesc(ExternalCatSource::getCreatedAt)
                .last("LIMIT 500"));
        String t = normalize(title);
        int max = 0;
        for (ExternalCatSource old : recent) {
            String ot = normalize(old.getTitle());
            int score = 0;
            if (!isBlank(ot) && t.equals(ot)) {
                score = 95;
            } else if (!isBlank(ot) && (t.contains(ot) || ot.contains(t))) {
                score = 80;
            } else if (!isBlank(author) && Objects.equals(author, old.getAuthor())
                    && !isBlank(location) && Objects.equals(location, old.getSourceLocation())) {
                score = 70;
            } else if (!isBlank(location) && Objects.equals(location, old.getSourceLocation())
                    && Objects.equals(old.getPublishTime(), parseTime(textOfNode(old)))) {
                score = 60;
            }
            max = Math.max(max, score);
        }
        return max;
    }

    private String textOfNode(ExternalCatSource source) {
        return source.getPublishTime() == null ? "" : source.getPublishTime().toString();
    }

    private void collect(JsonNode root, String field, List<JsonNode> out) {
        JsonNode arr = root.get(field);
        if (arr != null && arr.isArray()) {
            arr.forEach(out::add);
        }
    }

    private List<String> tagsOf(JsonNode node) {
        JsonNode tags = node.get("tags");
        if (tags == null || !tags.isArray()) {
            return Collections.emptyList();
        }
        List<String> result = new ArrayList<>();
        tags.forEach(tag -> {
            if (tag.isTextual() && !isBlank(tag.asText())) {
                result.add(tag.asText().trim());
            }
        });
        return result;
    }

    private String classify(String rawCategory, String title, String description, List<String> tags) {
        String raw = rawCategory == null ? "" : rawCategory.toLowerCase();
        if (raw.contains("adopt")) return "adoption";
        if (raw.contains("lost")) return "lost_cat";
        if (raw.contains("found")) return "found_stray";
        if (raw.contains("rescue")) return "rescue_appeal";

        String all = (safe(title) + " " + safe(description) + " " + String.join(" ", tags)).toLowerCase();
        if (all.contains("寻猫") || all.contains("走失") || all.contains("找猫") || all.contains("寻找主人")) {
            return "lost_cat";
        }
        if (all.contains("领养") || all.contains("送养") || all.contains("无偿")) {
            return "adoption";
        }
        if (all.contains("捡到") || all.contains("收留") || all.contains("流浪猫")) {
            return "found_stray";
        }
        if (all.contains("救助") || all.contains("求救")) {
            return "rescue_appeal";
        }
        return "other";
    }

    private String extractKeyword(String text, String... keywords) {
        for (String keyword : keywords) {
            if (text != null && text.contains(keyword)) {
                return keyword;
            }
        }
        return null;
    }

    private List<String> missingFields(String description, int imageCount, String location) {
        List<String> missing = new ArrayList<>();
        if (isBlank(description)) missing.add("正文");
        if (imageCount <= 0) missing.add("图片");
        if (isBlank(location)) missing.add("地点");
        return missing;
    }

    private String toJson(Map<String, Object> map) {
        try {
            return objectMapper.writeValueAsString(map);
        } catch (Exception e) {
            return "{}";
        }
    }

    private String normalize(String value) {
        return value == null ? "" : value.replaceAll("[\\s#【】\\[\\]()（）!！?？。，,\\-]", "").toLowerCase();
    }

    private String requireUploadedImages(String value, String label) {
        if (isBlank(value)) {
            throw new BusinessException(ResultCode.PARAM_MISSING.getCode(), "请上传" + label);
        }
        List<String> result = new ArrayList<>();
        for (String part : Arrays.asList(value.split(","))) {
            String path = part.trim();
            if (isBlank(path)) continue;
            if (!path.startsWith("/uploads/")) {
                throw new BusinessException(ResultCode.PARAM_ERROR.getCode(), label + "必须先上传到本系统");
            }
            if (!result.contains(path)) result.add(path);
        }
        if (result.isEmpty()) {
            throw new BusinessException(ResultCode.PARAM_MISSING.getCode(), "请上传" + label);
        }
        return String.join(",", result);
    }

    private void requireText(String value, String label) {
        if (isBlank(value)) {
            throw new BusinessException(ResultCode.PARAM_MISSING.getCode(), "请填写" + label);
        }
    }

    private void requireCoord(java.math.BigDecimal lat, java.math.BigDecimal lng) {
        if (lat == null || lng == null) {
            throw new BusinessException(ResultCode.PARAM_MISSING.getCode(), "请在地图上选择准确位置");
        }
    }

    private LocalDateTime parseTime(String value) {
        if (isBlank(value)) return null;
        String v = value.trim();
        List<DateTimeFormatter> formatters = Arrays.asList(
                DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss"),
                DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm"),
                DateTimeFormatter.ofPattern("yyyy-MM-dd"));
        for (DateTimeFormatter formatter : formatters) {
            try {
                return LocalDateTime.parse(v, formatter);
            } catch (DateTimeParseException ignored) {
                // 继续试下一个格式
            }
        }
        return null;
    }

    private String text(JsonNode node, String... keys) {
        for (String key : keys) {
            JsonNode value = node.get(key);
            if (value != null && !value.isNull()) {
                String s = value.asText("").trim();
                if (!isBlank(s)) return s;
            }
        }
        return "";
    }

    private String safe(String value) {
        return value == null ? "" : value;
    }

    private boolean isBlank(String value) {
        return value == null || value.trim().isEmpty();
    }

    private String trimToNull(String value) {
        return isBlank(value) ? null : value.trim();
    }
}
