package com.straycat.service.impl;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.straycat.config.TencentMapProperties;
import com.straycat.service.GeoService;
import com.straycat.service.RegionService;
import com.straycat.vo.GeoResultVO;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 腾讯位置服务逆地理编码代理（区域划分需求 R3 / D2 / D5）。
 *
 * 设计要点：
 * - 复用路线规划的同一把 key（tencent.map.key / TENCENT_MAP_KEY），key 只在后端不下发小程序；
 * - 缓存 key 为坐标 4 位小数（约 11m 粒度），命中缓存不产生配额消耗；
 *   正向结果 TTL 7 天，负向（解析失败）TTL 1 小时，避免配额被打穿；
 * - 任何失败都返回 success=false 的结构化结果，绝不抛异常阻断上报/列表链路。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class GeoServiceImpl implements GeoService {

    private static final String GEOCODER_URL =
            "https://apis.map.qq.com/ws/geocoder/v1/?location=%s,%s&key=%s&get_poi=0";

    /** 正向地理编码：地址 -> 坐标（与逆地理同一把 key，separate cache） */
    private static final String GEOCODE_ADDRESS_URL =
            "https://apis.map.qq.com/ws/geocoder/v1/?address=%s&key=%s";

    private static final long POSITIVE_TTL_MS = 7L * 24 * 3600 * 1000;
    private static final long NEGATIVE_TTL_MS = 3600L * 1000;
    private static final int CACHE_MAX = 20000;

    /** 腾讯地图 HTTP 调用重试：网络抖动（connect timeout）重试通常可恢复 */
    private static final int HTTP_MAX_ATTEMPTS = 3;
    private static final long HTTP_RETRY_BASE_MS = 300L;

    private final TencentMapProperties properties;
    private final RegionService regionService;
    private final ObjectMapper objectMapper = new ObjectMapper();

    private final Map<String, CacheEntry> cache = new ConcurrentHashMap<>();

    private record CacheEntry(GeoResultVO value, long expireAt) {}

    @Override
    public GeoResultVO reverse(double latitude, double longitude) {
        if (!properties.ready()) {
            return GeoResultVO.notConfigured();
        }
        String cacheKey = round4(latitude) + "," + round4(longitude);
        CacheEntry hit = cache.get(cacheKey);
        long now = System.currentTimeMillis();
        if (hit != null && hit.expireAt() > now) {
            return hit.value();
        }
        GeoResultVO result = callTencent(latitude, longitude);
        long ttl = result.isSuccess() ? POSITIVE_TTL_MS : NEGATIVE_TTL_MS;
        if (cache.size() > CACHE_MAX) {
            cache.clear(); // 简单兜底：极端情况下全清，宁可多耗一点配额也不 OOM
        }
        cache.put(cacheKey, new CacheEntry(result, now + ttl));
        return result;
    }

    /** 带重试的 HTTP GET，返回响应体；连接超时等 IO 抖动自动重试 */
    private String httpGetWithRetry(URI uri) {
        HttpClient client = HttpClient.newBuilder()
                .connectTimeout(Duration.ofMillis(5000))
                .build();
        HttpRequest request = HttpRequest.newBuilder()
                .uri(uri)
                .timeout(Duration.ofMillis(8000))
                .GET()
                .build();
        java.io.IOException last = null;
        for (int attempt = 1; attempt <= HTTP_MAX_ATTEMPTS; attempt++) {
            try {
                HttpResponse<String> resp = client.send(request, HttpResponse.BodyHandlers.ofString());
                return resp.body();
            } catch (java.io.IOException e) {
                last = e;
                log.warn("腾讯地图请求第 {}/{} 次失败: {}", attempt, HTTP_MAX_ATTEMPTS, e.getMessage());
                if (attempt < HTTP_MAX_ATTEMPTS) {
                    try {
                        Thread.sleep(HTTP_RETRY_BASE_MS * attempt);
                    } catch (InterruptedException ie) {
                        Thread.currentThread().interrupt();
                        return null;
                    }
                }
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return null;
            }
        }
        if (last != null) {
            log.warn("腾讯地图请求重试 {} 次仍失败: {}", HTTP_MAX_ATTEMPTS, last.getMessage());
        }
        return null;
    }

    private GeoResultVO callTencent(double latitude, double longitude) {
        String respBody = httpGetWithRetry(
                URI.create(String.format(GEOCODER_URL, round4(latitude), round4(longitude), properties.getKey())));
        if (respBody == null) {
            return GeoResultVO.failed();
        }
        try {
            JsonNode body = objectMapper.readTree(respBody);
            if (body.path("status").asInt(-1) != 0) {
                log.warn("逆地理编码失败: status={}, message={}",
                        body.path("status").asInt(), body.path("message").asText());
                return GeoResultVO.failed();
            }
            JsonNode ad = body.path("result").path("ad_info");
            String provinceName = ad.path("province").asText(null);
            String cityName = ad.path("city").asText(null);
            String districtName = ad.path("district").asText(null);
            String[] codes = regionService.resolveCodes(provinceName, cityName, districtName);

            GeoResultVO vo = new GeoResultVO();
            vo.setGeoConfigured(true);
            // 省码解析不到才算失败；区码缺失只算部分成功，市级过滤仍可用
            vo.setSuccess(codes[0] != null);
            vo.setProvinceName(provinceName);
            vo.setCityName(cityName);
            vo.setDistrictName(districtName);
            // 格式化详细地址（地点名错位修复的存量回填用）：腾讯 geocoder result.address
            String address = body.path("result").path("address").asText(null);
            if (address != null && !address.trim().isEmpty()) {
                vo.setAddress(address.trim());
            }
            vo.setProvinceCode(codes[0]);
            vo.setCityCode(codes[1]);
            vo.setDistrictCode(codes[2]);
            return vo;
        } catch (java.io.IOException e) {
            log.warn("逆地理编码解析异常: {}", e.getMessage());
            return GeoResultVO.failed();
        }
    }

    private final Map<String, CacheEntry2> geocodeCache = new ConcurrentHashMap<>();

    private record CacheEntry2(com.straycat.vo.GeoPointVO value, long expireAt) {}

    @Override
    public com.straycat.vo.GeoPointVO geocode(String address) {
        if (!properties.ready() || address == null || address.trim().isEmpty()) {
            return com.straycat.vo.GeoPointVO.notConfigured();
        }
        String key = address.trim();
        long now = System.currentTimeMillis();
        CacheEntry2 hit = geocodeCache.get(key);
        if (hit != null && hit.expireAt() > now) {
            return hit.value();
        }
        com.straycat.vo.GeoPointVO result = callTencentGeocode(key);
        if (geocodeCache.size() > CACHE_MAX) {
            geocodeCache.clear();
        }
        geocodeCache.put(key, new CacheEntry2(result, now + (result.isSuccess() ? POSITIVE_TTL_MS : NEGATIVE_TTL_MS)));
        return result;
    }

    private com.straycat.vo.GeoPointVO callTencentGeocode(String address) {
        String encoded = java.net.URLEncoder.encode(address, java.nio.charset.StandardCharsets.UTF_8);
        String respBody = httpGetWithRetry(
                URI.create(String.format(GEOCODE_ADDRESS_URL, encoded, properties.getKey())));
        if (respBody == null) {
            return com.straycat.vo.GeoPointVO.failed();
        }
        try {
            JsonNode body = objectMapper.readTree(respBody);
            if (body.path("status").asInt(-1) != 0) {
                log.warn("正向地理编码失败: status={}, message={}",
                        body.path("status").asInt(), body.path("message").asText());
                return com.straycat.vo.GeoPointVO.failed();
            }
            JsonNode result = body.path("result");
            JsonNode loc = result.path("location");
            double lat = loc.path("lat").asDouble(Double.NaN);
            double lng = loc.path("lng").asDouble(Double.NaN);
            com.straycat.vo.GeoPointVO vo = new com.straycat.vo.GeoPointVO();
            vo.setGeoConfigured(true);
            vo.setSuccess(!Double.isNaN(lat) && !Double.isNaN(lng));
            vo.setLatitude(vo.isSuccess() ? lat : null);
            vo.setLongitude(vo.isSuccess() ? lng : null);
            vo.setAddress(result.path("address").asText(null));
            return vo;
        } catch (java.io.IOException e) {
            log.warn("正向地理编码解析异常: {}", e.getMessage());
            return com.straycat.vo.GeoPointVO.failed();
        }
    }

    private String round4(double v) {
        return BigDecimal.valueOf(v).setScale(4, RoundingMode.HALF_UP).toPlainString();
    }
}
