package com.straycat.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.straycat.common.ResultCode;
import com.straycat.entity.CatSourceLink;
import com.straycat.entity.ExternalCatSource;
import com.straycat.exception.BusinessException;
import com.straycat.mapper.CatSourceLinkMapper;
import com.straycat.mapper.ExternalCatSourceMapper;
import com.straycat.request.CatLinkBackfillRequest;
import com.straycat.request.CatLinkImportRequest;
import com.straycat.request.CatLinkSaveRequest;
import com.straycat.service.CatSourceLinkService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 链接采集管理工作台：把散落在本地脚本 / CSV / JSON 里的链接采集流程集中到后台。
 * 有效性判定基于已验证事实：/explore/<id>?xsec_token=... 可访问，
 * /search_result/<id> 缺 token 会失效。不实际爬取平台，避免登录与反爬问题。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class CatSourceLinkServiceImpl implements CatSourceLinkService {

    private static final int LINK_PENDING = 0;
    private static final int LINK_VALID = 1;
    private static final int LINK_INVALID = 2;
    private static final int LINK_BACKFILLED = 3;

    private static final Pattern POST_ID_PATTERN = Pattern.compile(
            "(?:explore|search_result|discovery/item|note)/([0-9a-zA-Z]{16,32})");
    private static final Pattern TOKEN_PATTERN = Pattern.compile("xsec_token=([^&\\s]+)");

    private final CatSourceLinkMapper linkMapper;
    private final ExternalCatSourceMapper sourceMapper;
    private final ObjectMapper objectMapper = new ObjectMapper();

    @Override
    @Transactional(rollbackFor = Exception.class)
    public Map<String, Object> importLinks(Long userId, CatLinkImportRequest request) {
        if (request == null || isBlank(request.getRawText())) {
            throw new BusinessException(ResultCode.PARAM_MISSING.getCode(), "请粘贴链接清单、CSV 或 JSON 内容");
        }
        String defaultPlatform = isBlank(request.getPlatform()) ? "小红书" : request.getPlatform().trim();
        List<ParsedLink> parsed = parse(request.getRawText().trim(), defaultPlatform);
        if (parsed.isEmpty()) {
            throw new BusinessException(ResultCode.PARAM_ERROR.getCode(),
                    "未识别到任何链接，请检查格式（支持 JSON / CSV / 每行一个链接）");
        }

        int imported = 0;
        int skipped = 0;
        int updated = 0;
        LocalDateTime now = LocalDateTime.now();
        for (ParsedLink p : parsed) {
            if (isBlank(p.postId)) {
                skipped++;
                continue;
            }
            CatSourceLink exist = linkMapper.selectOne(new LambdaQueryWrapper<CatSourceLink>()
                    .eq(CatSourceLink::getPlatform, p.platform)
                    .eq(CatSourceLink::getSourcePostId, p.postId)
                    .last("limit 1"));
            if (exist != null) {
                // 已存在：若本次带上了更完整的链接则更新，否则跳过
                boolean better = (p.sourceUrl != null && p.sourceUrl.length() > 0)
                        && (isBlank(exist.getSourceUrl()) || !hasValidToken(exist.getSourceUrl()))
                        && hasValidToken(p.sourceUrl);
                if (better) {
                    exist.setSourceUrl(p.sourceUrl);
                    exist.setHasToken(hasValidToken(p.sourceUrl) ? 1 : 0);
                    // 已回填的记录保留 3 状态，其余按新链接重新判定
                    if (!Integer.valueOf(LINK_BACKFILLED).equals(exist.getLinkStatus())) {
                        exist.setLinkStatus(judgeStatus(p.sourceUrl));
                    }
                    exist.setUpdatedAt(now);
                    linkMapper.updateById(exist);
                    updated++;
                } else {
                    skipped++;
                }
                continue;
            }
            CatSourceLink entity = new CatSourceLink();
            entity.setPlatform(p.platform);
            entity.setSourcePostId(p.postId);
            entity.setTitle(p.title);
            entity.setSourceUrl(p.sourceUrl);
            entity.setLegacyUrl(p.legacyUrl);
            entity.setHasToken(hasValidToken(p.sourceUrl) ? 1 : 0);
            entity.setLinkStatus(judgeStatus(p.sourceUrl));
            if (isBlank(p.note)) {
                p.note = null;
            }
            entity.setNote(p.note);
            entity.setCreatedBy(userId);
            entity.setCreatedAt(now);
            entity.setUpdatedAt(now);
            linkMapper.insert(entity);
            imported++;
        }

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("total", parsed.size());
        result.put("imported", imported);
        result.put("updated", updated);
        result.put("skipped", skipped);
        return result;
    }

    @Override
    public Page<CatSourceLink> list(Integer status, Integer hasToken, String keyword,
                                    Integer pageNum, Integer pageSize) {
        LambdaQueryWrapper<CatSourceLink> w = new LambdaQueryWrapper<>();
        if (status != null) {
            w.eq(CatSourceLink::getLinkStatus, status);
        }
        if (hasToken != null) {
            w.eq(CatSourceLink::getHasToken, hasToken);
        }
        if (!isBlank(keyword)) {
            String kw = keyword.trim();
            w.and(x -> x.like(CatSourceLink::getTitle, kw)
                    .or().like(CatSourceLink::getSourcePostId, kw)
                    .or().like(CatSourceLink::getSourceUrl, kw));
        }
        w.orderByDesc(CatSourceLink::getUpdatedAt);
        Page<CatSourceLink> page = new Page<>(pageNum == null ? 1 : pageNum, pageSize == null ? 20 : pageSize);
        return linkMapper.selectPage(page, w);
    }

    @Override
    public CatSourceLink detail(Long id) {
        CatSourceLink link = linkMapper.selectById(id);
        if (link == null) {
            throw new BusinessException(ResultCode.PARAM_ERROR.getCode(), "链接记录不存在");
        }
        return link;
    }

    @Override
    public Map<String, Object> stats() {
        Map<String, Object> m = new LinkedHashMap<>();
        Long total = linkMapper.selectCount(null);
        Long pending = linkMapper.selectCount(new LambdaQueryWrapper<CatSourceLink>()
                .eq(CatSourceLink::getLinkStatus, LINK_PENDING));
        Long valid = linkMapper.selectCount(new LambdaQueryWrapper<CatSourceLink>()
                .eq(CatSourceLink::getLinkStatus, LINK_VALID));
        Long invalid = linkMapper.selectCount(new LambdaQueryWrapper<CatSourceLink>()
                .eq(CatSourceLink::getLinkStatus, LINK_INVALID));
        Long backfilled = linkMapper.selectCount(new LambdaQueryWrapper<CatSourceLink>()
                .eq(CatSourceLink::getLinkStatus, LINK_BACKFILLED));
        Long withToken = linkMapper.selectCount(new LambdaQueryWrapper<CatSourceLink>()
                .eq(CatSourceLink::getHasToken, 1));
        m.put("total", total == null ? 0 : total);
        m.put("pending", pending == null ? 0 : pending);
        m.put("valid", valid == null ? 0 : valid);
        m.put("invalid", invalid == null ? 0 : invalid);
        m.put("backfilled", backfilled == null ? 0 : backfilled);
        m.put("withToken", withToken == null ? 0 : withToken);
        return m;
    }

    @Override
    public CatSourceLink check(Long id) {
        CatSourceLink link = linkMapper.selectById(id);
        if (link == null) {
            throw new BusinessException(ResultCode.PARAM_ERROR.getCode(), "链接记录不存在");
        }
        link.setHasToken(hasValidToken(link.getSourceUrl()) ? 1 : 0);
        // 已回填的保留状态
        if (!Integer.valueOf(LINK_BACKFILLED).equals(link.getLinkStatus())) {
            link.setLinkStatus(judgeStatus(link.getSourceUrl()));
        }
        link.setLastCheckAt(LocalDateTime.now());
        link.setUpdatedAt(LocalDateTime.now());
        linkMapper.updateById(link);
        return link;
    }

    @Override
    public int checkBatch(List<Long> ids) {
        if (ids == null || ids.isEmpty()) {
            return 0;
        }
        int n = 0;
        for (Long id : ids) {
            try {
                check(id);
                n++;
            } catch (Exception e) {
                log.warn("批量检测链接 id={} 失败: {}", id, e.getMessage());
            }
        }
        return n;
    }

    @Override
    public Long save(Long userId, CatLinkSaveRequest request) {
        if (request == null) {
            throw new BusinessException(ResultCode.PARAM_MISSING.getCode(), "请求为空");
        }
        if (isBlank(request.getPlatform()) || isBlank(request.getSourcePostId()) || isBlank(request.getTitle())) {
            throw new BusinessException(ResultCode.PARAM_MISSING.getCode(), "平台、帖子 ID、标题为必填项");
        }
        String platform = request.getPlatform().trim();
        String postId = request.getSourcePostId().trim();
        LocalDateTime now = LocalDateTime.now();

        if (request.getId() != null) {
            CatSourceLink exist = linkMapper.selectById(request.getId());
            if (exist == null) {
                throw new BusinessException(ResultCode.PARAM_ERROR.getCode(), "链接记录不存在");
            }
            // 校验唯一键冲突（排除自身）
            CatSourceLink dup = linkMapper.selectOne(new LambdaQueryWrapper<CatSourceLink>()
                    .eq(CatSourceLink::getPlatform, platform)
                    .eq(CatSourceLink::getSourcePostId, postId)
                    .ne(CatSourceLink::getId, request.getId())
                    .last("limit 1"));
            if (dup != null) {
                throw new BusinessException(ResultCode.PARAM_ERROR.getCode(), "该平台下帖子 ID 已存在");
            }
            exist.setPlatform(platform);
            exist.setSourcePostId(postId);
            exist.setTitle(request.getTitle().trim());
            exist.setSourceUrl(blankToNull(request.getSourceUrl()));
            exist.setLegacyUrl(blankToNull(request.getLegacyUrl()));
            // 手工编辑时，若用户未显式传 hasToken / status，则按链接自动判定
            exist.setHasToken(request.getHasToken() != null ? request.getHasToken()
                    : (hasValidToken(request.getSourceUrl()) ? 1 : 0));
            if (request.getLinkStatus() != null) {
                exist.setLinkStatus(request.getLinkStatus());
            } else if (!Integer.valueOf(LINK_BACKFILLED).equals(exist.getLinkStatus())) {
                exist.setLinkStatus(judgeStatus(request.getSourceUrl()));
            }
            exist.setNote(blankToNull(request.getNote()));
            exist.setUpdatedAt(now);
            linkMapper.updateById(exist);
            return exist.getId();
        }

        CatSourceLink dup = linkMapper.selectOne(new LambdaQueryWrapper<CatSourceLink>()
                .eq(CatSourceLink::getPlatform, platform)
                .eq(CatSourceLink::getSourcePostId, postId)
                .last("limit 1"));
        if (dup != null) {
            throw new BusinessException(ResultCode.PARAM_ERROR.getCode(), "该平台下帖子 ID 已存在");
        }
        CatSourceLink entity = new CatSourceLink();
        entity.setPlatform(platform);
        entity.setSourcePostId(postId);
        entity.setTitle(request.getTitle().trim());
        entity.setSourceUrl(blankToNull(request.getSourceUrl()));
        entity.setLegacyUrl(blankToNull(request.getLegacyUrl()));
        entity.setHasToken(request.getHasToken() != null ? request.getHasToken()
                : (hasValidToken(request.getSourceUrl()) ? 1 : 0));
        entity.setLinkStatus(request.getLinkStatus() != null ? request.getLinkStatus()
                : judgeStatus(request.getSourceUrl()));
        entity.setNote(blankToNull(request.getNote()));
        entity.setCreatedBy(userId);
        entity.setCreatedAt(now);
        entity.setUpdatedAt(now);
        linkMapper.insert(entity);
        return entity.getId();
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public Map<String, Object> backfill(Long userId, CatLinkBackfillRequest request) {
        if (request == null || request.getLinks() == null || request.getLinks().isEmpty()) {
            throw new BusinessException(ResultCode.PARAM_MISSING.getCode(), "请先选择要回填的链接");
        }
        String mode = isBlank(request.getMode()) ? "match" : request.getMode().trim();
        boolean manual = "manual".equalsIgnoreCase(mode);
        if (manual && request.getClueId() == null) {
            throw new BusinessException(ResultCode.PARAM_MISSING.getCode(), "手动模式请指定目标线索 ID");
        }
        int updated = 0;
        int created = 0;
        int skipped = 0;
        LocalDateTime now = LocalDateTime.now();

        for (Long id : request.getLinks()) {
            CatSourceLink link = linkMapper.selectById(id);
            if (link == null || isBlank(link.getSourceUrl()) || isBlank(link.getSourcePostId())) {
                skipped++;
                continue;
            }
            ExternalCatSource clue;
            if (manual) {
                // 手动模式：只更新指定线索，找不到就跳过
                clue = sourceMapper.selectById(request.getClueId());
                if (clue == null) {
                    skipped++;
                    continue;
                }
            } else {
                // 自动匹配：post_id 本身跨平台唯一，优先按 source_post_id 匹配；
                // 线索表 platform 可能是「小红书 (xiaohongshu.com)」「外部平台」等别名，不强依赖
                clue = sourceMapper.selectOne(new LambdaQueryWrapper<ExternalCatSource>()
                        .eq(ExternalCatSource::getSourcePostId, link.getSourcePostId())
                        .last("limit 1"));
                if (clue == null) {
                    // 匹配不到 → 自动新建一条待审核线索，打通「链接采集 → 猫咪数据来源」
                    String platform = isBlank(link.getPlatform()) ? "外部平台" : link.getPlatform();
                    String dupKey = platform + ":" + link.getSourcePostId();
                    // 兜底按 dupKey 再查一次，避免唯一键冲突
                    clue = sourceMapper.selectOne(new LambdaQueryWrapper<ExternalCatSource>()
                            .eq(ExternalCatSource::getDupKey, dupKey).last("limit 1"));
                    if (clue == null) {
                        clue = new ExternalCatSource();
                        clue.setPlatform(platform);
                        clue.setSourcePostId(link.getSourcePostId());
                        clue.setTitle(isBlank(link.getTitle()) ? "（无标题）" : link.getTitle());
                        clue.setSourceUrl(link.getSourceUrl());
                        clue.setDupKey(dupKey);
                        clue.setCategoryAi("other");
                        clue.setConfidence(0d);
                        clue.setDupScore(0);
                        clue.setStatus(0); // 待审核
                        clue.setCreatedBy(userId);
                        clue.setCreatedAt(now);
                        clue.setUpdatedAt(now);
                        sourceMapper.insert(clue);
                        created++;
                    }
                }
            }
            clue.setSourceUrl(link.getSourceUrl());
            clue.setUpdatedAt(now);
            sourceMapper.updateById(clue);
            link.setSourceClueId(clue.getId());
            link.setLinkStatus(LINK_BACKFILLED);
            link.setUpdatedAt(now);
            linkMapper.updateById(link);
            updated++;
        }

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("updated", updated);
        result.put("created", created);
        result.put("skipped", skipped);
        return result;
    }

    @Override
    public String exportPending(String platform) {
        LambdaQueryWrapper<CatSourceLink> w = new LambdaQueryWrapper<>();
        w.ne(CatSourceLink::getLinkStatus, LINK_BACKFILLED);
        if (!isBlank(platform)) {
            w.eq(CatSourceLink::getPlatform, platform.trim());
        }
        w.orderByAsc(CatSourceLink::getId);
        List<CatSourceLink> list = linkMapper.selectList(w);
        StringBuilder sb = new StringBuilder();
        sb.append('\ufeff'); // BOM，Excel 打开中文不乱码
        sb.append("链接ID,平台,帖子ID(post_id),标题,当前链接,原始失效链接,采集状态,备注\r\n");
        for (CatSourceLink l : list) {
            sb.append(csv(l.getId()))
                    .append(csv(l.getPlatform()))
                    .append(csv(l.getSourcePostId()))
                    .append(csv(l.getTitle()))
                    .append(csv(l.getSourceUrl()))
                    .append(csv(l.getLegacyUrl()))
                    .append(csv(statusText(l.getLinkStatus())))
                    .append(csv(l.getNote()))
                    .append("\r\n");
        }
        return sb.toString();
    }

    @Override
    public void delete(Long id) {
        linkMapper.deleteById(id);
    }

    @Override
    public int batchDelete(List<Long> ids) {
        if (ids == null || ids.isEmpty()) {
            return 0;
        }
        return linkMapper.deleteBatchIds(ids);
    }

    // ==================== 解析逻辑 ====================

    /** 自动识别 JSON / CSV / 纯文本，统一解析为 ParsedLink 列表 */
    private List<ParsedLink> parse(String raw, String defaultPlatform) {
        String head = raw.startsWith("\ufeff") ? raw.substring(1) : raw;
        String trimmed = head.trim();
        if (trimmed.isEmpty()) {
            return new ArrayList<>();
        }
        char c = trimmed.charAt(0);
        if (c == '{' || c == '[') {
            return parseJson(trimmed, defaultPlatform);
        }
        // CSV：首行含逗号且出现表头特征
        String firstLine = trimmed.split("\\R", 2)[0];
        if (firstLine.contains(",") && (firstLine.contains("帖子") || firstLine.contains("post_id")
                || firstLine.contains("链接") || firstLine.contains("标题") || firstLine.contains("线索ID"))) {
            return parseCsv(trimmed, defaultPlatform);
        }
        return parsePlain(trimmed, defaultPlatform);
    }

    private List<ParsedLink> parseJson(String json, String defaultPlatform) {
        List<ParsedLink> out = new ArrayList<>();
        JsonNode root;
        try {
            root = objectMapper.readTree(json);
        } catch (Exception e) {
            throw new BusinessException(ResultCode.PARAM_ERROR.getCode(), "JSON 格式不正确：" + e.getMessage());
        }
        if (root == null) {
            return out;
        }
        String platform = defaultPlatform;
        if (root.has("meta") && !isBlank(text(root.path("meta"), "source"))) {
            platform = text(root.path("meta"), "source");
        }
        List<JsonNode> nodes = new ArrayList<>();
        collect(root, "records", nodes);
        collect(root, "adoption_posts", nodes);
        collect(root, "lost_cat_posts", nodes);
        collect(root, "lost_cats", nodes);
        if (nodes.isEmpty() && root.isArray()) {
            root.forEach(nodes::add);
        }
        for (JsonNode n : nodes) {
            String url = firstText(n, "source_url", "url", "link", "sourceUrl");
            String postId = firstText(n, "post_id", "postId", "id", "note_id");
            if (isBlank(postId)) {
                postId = extractPostId(url);
            }
            String title = firstText(n, "title", "name");
            String legacy = null;
            // 无 token 的 search_result 链接归入「原始失效链接」；带 token 的保留在 sourceUrl
            if (!isBlank(url) && !hasValidToken(url)) {
                legacy = url;
            }
            ParsedLink p = new ParsedLink();
            p.platform = platform;
            p.postId = postId;
            p.title = isBlank(title) ? "（无标题）" : title;
            p.sourceUrl = blankToNull(url);
            p.legacyUrl = legacy;
            p.note = firstText(n, "note", "notes");
            out.add(p);
        }
        return out;
    }

    private List<ParsedLink> parseCsv(String csv, String defaultPlatform) {
        List<ParsedLink> out = new ArrayList<>();
        String[] lines = csv.split("\\R");
        if (lines.length == 0) {
            return out;
        }
        String[] headers = splitCsvLine(lines[0]);
        int idxPost = -1, idxTitle = -1, idxUrl = -1, idxLegacy = -1, idxNote = -1;
        for (int i = 0; i < headers.length; i++) {
            String h = headers[i].replace("\ufeff", "").trim();
            if (h.contains("post_id") || h.contains("帖子ID") || h.equals("帖子ID")) idxPost = i;
            else if (h.contains("标题") || h.contains("title")) idxTitle = i;
            else if (h.contains("新链接") || h.contains("source_url") || h.contains("完整地址")) idxUrl = i;
            else if (h.contains("当前链接") || h.contains("失效") || h.contains("legacy")) idxLegacy = i;
            else if (h.contains("备注") || h.contains("note")) idxNote = i;
        }
        if (idxPost < 0 && idxUrl < 0) {
            return out;
        }
        for (int i = 1; i < lines.length; i++) {
            String line = lines[i].trim();
            if (line.isEmpty()) {
                continue;
            }
            String[] cols = splitCsvLine(line);
            String postId = col(cols, idxPost);
            String url = col(cols, idxUrl);
            String legacy = col(cols, idxLegacy);
            String title = col(cols, idxTitle);
            String note = col(cols, idxNote);
            if (isBlank(postId)) {
                postId = extractPostId(url);
            }
            if (isBlank(postId) && isBlank(url)) {
                continue;
            }
            ParsedLink p = new ParsedLink();
            p.platform = defaultPlatform;
            p.postId = postId;
            p.title = isBlank(title) ? "（无标题）" : title;
            p.sourceUrl = blankToNull(url);
            p.legacyUrl = blankToNull(legacy);
            p.note = blankToNull(note);
            // 兜底：新链接列为空，但当前链接列里已是带 token 的有效地址时，直接作为 sourceUrl
            if (isBlank(p.sourceUrl) && !isBlank(p.legacyUrl) && hasValidToken(p.legacyUrl)) {
                p.sourceUrl = p.legacyUrl;
            }
            out.add(p);
        }
        return out;
    }

    private List<ParsedLink> parsePlain(String text, String defaultPlatform) {
        List<ParsedLink> out = new ArrayList<>();
        for (String line : text.split("\\R")) {
            String url = line.trim();
            if (url.isEmpty() || !url.startsWith("http")) {
                continue;
            }
            ParsedLink p = new ParsedLink();
            p.platform = defaultPlatform;
            p.sourceUrl = url;
            p.postId = extractPostId(url);
            p.title = "（无标题）";
            p.hasToken = hasValidToken(url);
            out.add(p);
        }
        return out;
    }

    // ==================== 工具方法 ====================

    /** 判定状态：有 token 且是 explore 链接 → 有效；有链接但无 token → 失效；无链接 → 待采集 */
    private int judgeStatus(String url) {
        if (isBlank(url)) {
            return LINK_PENDING;
        }
        return hasValidToken(url) ? LINK_VALID : LINK_INVALID;
    }

    private boolean hasValidToken(String url) {
        if (isBlank(url)) {
            return false;
        }
        Matcher m = TOKEN_PATTERN.matcher(url);
        if (!m.find()) {
            return false;
        }
        String token = m.group(1);
        return token != null && token.length() >= 8;
    }

    private String extractPostId(String url) {
        if (isBlank(url)) {
            return null;
        }
        Matcher m = POST_ID_PATTERN.matcher(url);
        return m.find() ? m.group(1) : null;
    }

    private void collect(JsonNode root, String field, List<JsonNode> out) {
        JsonNode arr = root.path(field);
        if (arr.isArray()) {
            arr.forEach(out::add);
        }
    }

    private String firstText(JsonNode n, String... keys) {
        for (String k : keys) {
            String v = text(n, k);
            if (!isBlank(v)) {
                return v;
            }
        }
        return null;
    }

    private String text(JsonNode n, String key) {
        if (n == null || n.isMissingNode() || n.isNull()) {
            return null;
        }
        JsonNode v = n.path(key);
        return v.isValueNode() && !v.isNull() ? v.asText() : null;
    }

    private String[] splitCsvLine(String line) {
        // 简单 CSV 切分：支持双引号包裹含逗号的字段
        List<String> cols = new ArrayList<>();
        StringBuilder cur = new StringBuilder();
        boolean inQuote = false;
        for (int i = 0; i < line.length(); i++) {
            char ch = line.charAt(i);
            if (ch == '"') {
                if (inQuote && i + 1 < line.length() && line.charAt(i + 1) == '"') {
                    cur.append('"');
                    i++;
                } else {
                    inQuote = !inQuote;
                }
            } else if (ch == ',' && !inQuote) {
                cols.add(cur.toString());
                cur.setLength(0);
            } else {
                cur.append(ch);
            }
        }
        cols.add(cur.toString());
        return cols.toArray(new String[0]);
    }

    private String col(String[] cols, int idx) {
        if (idx < 0 || idx >= cols.length) {
            return null;
        }
        return cols[idx].trim();
    }

    private String csv(Object v) {
        if (v == null) {
            return ",";
        }
        String s = String.valueOf(v).replace("\"", "\"\"");
        if (s.contains(",") || s.contains("\n") || s.contains("\r")) {
            s = "\"" + s + "\"";
        }
        return s + ",";
    }

    private String statusText(Integer status) {
        if (status == null) return "待采集";
        switch (status) {
            case LINK_VALID: return "有效";
            case LINK_INVALID: return "失效";
            case LINK_BACKFILLED: return "已回填";
            default: return "待采集";
        }
    }

    private boolean isBlank(String s) {
        return s == null || s.trim().isEmpty();
    }

    private String blankToNull(String s) {
        return isBlank(s) ? null : s.trim();
    }

    private static class ParsedLink {
        String platform;
        String postId;
        String title;
        String sourceUrl;
        String legacyUrl;
        String note;
        Boolean hasToken;
    }
}
