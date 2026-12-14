package com.straycat.client;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.straycat.config.BreedProperties;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpConnectTimeoutException;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpTimeoutException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Locale;
import java.util.UUID;

/**
 * 独立品种识别服务（stray-cat-breed）HTTP 客户端。
 *
 * <p><b>降级约定</b>：recognize 返回 Python 原始 JsonNode，<b>返回 null 即降级</b>
 * （灰度关闭 / 超时 / 非 2xx / JSON 解析失败）。调用方必须据此走兜底，绝不把 null 当成功。
 *
 * <p>与 RecognizerClient 的关系：<b>刻意不复用</b>。花纹识别那个客户端带熔断、预热、
 * register/delete/stats 多端点、top_k 等识别业务语义，属于 1.4.3 链路；C 路线是独立服务，
 * 这里只保留单端点转发 + 超时降级，保证两条链路零耦合、改一处不影响另一处。
 *
 * <p>图片只在内存里拼 multipart 转发，不落盘、不写库。
 */
@Slf4j
@Service
public class BreedClient {

    private static final String RECOGNIZE_PATH = "/api/breed/recognize";

    private final BreedProperties props;
    private final ObjectMapper objectMapper = new ObjectMapper();
    private final HttpClient httpClient;

    public BreedClient(BreedProperties props) {
        this.props = props;
        this.httpClient = HttpClient.newBuilder()
                .version(HttpClient.Version.HTTP_1_1)
                .connectTimeout(Duration.ofMillis(props.getConnectTimeoutMs()))
                .build();
    }

    public boolean isEnabled() {
        return props.isEnabled();
    }

    /**
     * 调用结果。body 非空 = 服务正常响应；timedOut = true 表示等待超过 read-timeout
     * （默认 30s），调用方按「认不出」兜底；其余 body=null 且 timedOut=false 为普通降级。
     */
    public record Outcome(JsonNode body, boolean timedOut) {
        static final Outcome DEGRADED = new Outcome(null, false);
        static final Outcome TIMEOUT = new Outcome(null, true);
    }

    /** 转发照片，区分「超时」与「其他降级」。 */
    public Outcome call(byte[] bytes, String filename) {
        if (!props.isEnabled() || bytes == null || bytes.length == 0) {
            return Outcome.DEGRADED;
        }
        try {
            MultipartBody body = buildMultipart(bytes, filename);
            HttpRequest request = HttpRequest.newBuilder()
                    .uri(URI.create(url(RECOGNIZE_PATH)))
                    .timeout(Duration.ofMillis(props.getReadTimeoutMs()))
                    .header("Content-Type", "multipart/form-data; boundary=" + body.boundary())
                    .header("Accept", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofByteArray(body.bytes()))
                    .build();
            HttpResponse<String> response = httpClient.send(
                    request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            int status = response.statusCode();
            if (status < 200 || status >= 300) {
                log.warn("品种识别服务返回非 2xx: http={}", status);
                return Outcome.DEGRADED;
            }
            JsonNode node = objectMapper.readTree(response.body());
            if (node == null || node.isNull()) {
                log.warn("品种识别服务响应为空");
                return Outcome.DEGRADED;
            }
            return new Outcome(node, false);
        } catch (HttpConnectTimeoutException e) {
            // 连不上服务（2s 建连超时）属于服务不可用，走降级而非「认不出」
            log.warn("品种识别服务连接超时: {}", e.getMessage());
            return Outcome.DEGRADED;
        } catch (HttpTimeoutException e) {
            // 等待推理超过 read-timeout（默认 30s）：前端不再干等，按认不出兜底
            log.warn("品种识别服务等待超时（{}ms），按认不出处理", props.getReadTimeoutMs());
            return Outcome.TIMEOUT;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            log.warn("品种识别服务调用被中断");
        } catch (IOException | IllegalArgumentException e) {
            log.warn("品种识别服务调用失败: {}", e.getMessage());
        }
        return Outcome.DEGRADED;
    }

    /** 转发照片；null = 降级（兼容旧签名，内部复用 {@link #call}）。 */
    public JsonNode recognize(byte[] bytes, String filename) {
        return call(bytes, filename).body();
    }

    private String url(String path) {
        String base = props.getBaseUrl();
        if (base == null || base.isBlank()) {
            base = "http://breed:8001";
        }
        return (base.endsWith("/") ? base.substring(0, base.length() - 1) : base) + path;
    }

    /** 手工拼 multipart/form-data：仅一个文件 part(name=file)，无额外字段 */
    private MultipartBody buildMultipart(byte[] bytes, String filename) throws IOException {
        String boundary = "----straycat" + UUID.randomUUID().toString().replace("-", "");
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ascii(out, "--" + boundary + "\r\n");
        ascii(out, "Content-Disposition: form-data; name=\"file\"; filename=\""
                + safeFilename(filename) + "\"\r\n");
        ascii(out, "Content-Type: " + contentType(filename) + "\r\n\r\n");
        out.write(bytes);
        ascii(out, "\r\n");
        ascii(out, "--" + boundary + "--\r\n");
        return new MultipartBody(boundary, out.toByteArray());
    }

    private static void ascii(ByteArrayOutputStream out, String text) throws IOException {
        out.write(text.getBytes(StandardCharsets.UTF_8));
    }

    private static String safeFilename(String filename) {
        if (filename == null || filename.isBlank()) {
            return "photo.jpg";
        }
        String name = filename.replace("\\", "/");
        int slash = name.lastIndexOf('/');
        if (slash >= 0) {
            name = name.substring(slash + 1);
        }
        return name.replace("\"", "").replace("\r", "").replace("\n", "");
    }

    private static String contentType(String filename) {
        String lower = filename == null ? "" : filename.toLowerCase(Locale.ROOT);
        if (lower.endsWith(".png")) {
            return "image/png";
        }
        if (lower.endsWith(".webp")) {
            return "image/webp";
        }
        if (lower.endsWith(".jpg") || lower.endsWith(".jpeg")) {
            return "image/jpeg";
        }
        return "application/octet-stream";
    }

    private record MultipartBody(String boundary, byte[] bytes) {}
}
