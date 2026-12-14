package com.straycat.client;

import com.straycat.config.BreedProperties;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.Test;

import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 品种识别客户端：等待超过 read-timeout 必须返回 timedOut=true（调用方按「认不出」兜底），
 * 而不是一直阻塞线程；正常响应则原样透传 JSON。
 */
class BreedClientTimeoutTest {

    private static HttpServer startServer(long delayMs, String body) throws Exception {
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/api/breed/recognize", exchange -> {
            try {
                Thread.sleep(delayMs);
            } catch (InterruptedException ignored) {
                Thread.currentThread().interrupt();
            }
            byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(200, bytes.length);
            try (OutputStream os = exchange.getResponseBody()) {
                os.write(bytes);
            }
        });
        server.start();
        return server;
    }

    private static BreedProperties props(int port, int readTimeoutMs) {
        BreedProperties props = new BreedProperties();
        props.setEnabled(true);
        props.setBaseUrl("http://127.0.0.1:" + port);
        props.setConnectTimeoutMs(1000);
        props.setReadTimeoutMs(readTimeoutMs);
        return props;
    }

    @Test
    void timeoutReturnsTimedOutOutcome() throws Exception {
        HttpServer server = startServer(1500, "{\"success\":true}");
        try {
            BreedClient client = new BreedClient(props(server.getAddress().getPort(), 400));
            long start = System.currentTimeMillis();
            BreedClient.Outcome outcome = client.call(new byte[]{1, 2, 3}, "cat.jpg");
            long elapsed = System.currentTimeMillis() - start;

            assertTrue(outcome.timedOut(), "超过 read-timeout 必须标记 timedOut");
            assertNull(outcome.body());
            assertTrue(elapsed < 1400, "超时后应尽快返回，不能等服务端睡完: " + elapsed + "ms");
        } finally {
            server.stop(0);
        }
    }

    @Test
    void normalResponsePassesThrough() throws Exception {
        HttpServer server = startServer(0, "{\"success\":true,\"top1p\":0.95,\"proto_sim\":0.88}");
        try {
            BreedClient client = new BreedClient(props(server.getAddress().getPort(), 3000));
            BreedClient.Outcome outcome = client.call(new byte[]{1, 2, 3}, "cat.jpg");

            assertFalse(outcome.timedOut());
            assertNotNull(outcome.body());
            assertTrue(outcome.body().path("success").asBoolean());
        } finally {
            server.stop(0);
        }
    }
}
