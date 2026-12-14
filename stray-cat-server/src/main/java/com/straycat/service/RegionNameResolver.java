package com.straycat.service;

import com.straycat.entity.Region;
import com.straycat.mapper.RegionMapper;
import com.straycat.util.RegionMatcher;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.util.Collections;
import java.util.List;
import java.util.Map;

/**
 * 行政区字典的内存缓存 + 地址名称反查。
 *
 * <p>region 是只读字典（约 3600 行），全量读一次缓存 10 分钟。
 * 空结果不缓存——首次部署时字典可能还没由后台同步，缓存空表会让后续请求一直解析失败。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class RegionNameResolver {

    private static final long TTL_MS = 10 * 60 * 1000L;

    private final RegionMapper regionMapper;

    private volatile List<Region> cache;
    private volatile long loadedAt;

    /** 从地址文本反推省市区编码；无法确定时返回 null */
    public RegionMatcher.Codes resolve(String text) {
        if (text == null || text.trim().isEmpty()) {
            return null;
        }
        List<Region> regions = load();
        if (regions.isEmpty()) {
            return null;
        }
        return RegionMatcher.match(text, regions);
    }

    /** 按编码取名称，供「区域筛选兜底匹配」等场景使用 */
    public Map<String, String> nameByCode() {
        List<Region> regions = load();
        if (regions.isEmpty()) {
            return Collections.emptyMap();
        }
        Map<String, String> map = new java.util.HashMap<>();
        for (Region r : regions) {
            if (r.getCode() != null && r.getName() != null) {
                map.put(r.getCode(), r.getName());
            }
        }
        return map;
    }

    private List<Region> load() {
        long now = System.currentTimeMillis();
        List<Region> current = cache;
        if (current != null && !current.isEmpty() && now - loadedAt < TTL_MS) {
            return current;
        }
        try {
            List<Region> list = regionMapper.selectList(null);
            if (list != null && !list.isEmpty()) {
                cache = list;
                loadedAt = now;
                return list;
            }
        } catch (Exception e) {
            log.warn("读取行政区字典失败: {}", e.getMessage());
        }
        return current == null ? Collections.emptyList() : current;
    }
}
