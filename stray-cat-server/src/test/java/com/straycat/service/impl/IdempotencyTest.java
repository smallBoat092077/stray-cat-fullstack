package com.straycat.service.impl;

import com.straycat.request.HomeFeedingOrderRequest;
import com.straycat.request.ServiceReviewRequest;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/**
 * 写操作幂等的契约测试。
 * 真正去重的原子性由 uk(idempotency_key) + 事务保证，在 UAT 端到端冒烟里验证；
 * 这里固定住「请求体带幂等键」和「占位结果语义」这两个前端/服务端约定，防止回归。
 */
class IdempotencyTest {

    @Test
    void publishRequestCarriesIdempotencyKey() {
        HomeFeedingOrderRequest req = new HomeFeedingOrderRequest();
        assertNull(req.getIdempotencyKey());
        req.setIdempotencyKey("abc-123");
        assertEquals("abc-123", req.getIdempotencyKey());
    }

    @Test
    void reviewRequestCarriesIdempotencyKey() {
        ServiceReviewRequest req = new ServiceReviewRequest();
        assertNull(req.getIdempotencyKey());
        req.setIdempotencyKey("rev-9");
        assertEquals("rev-9", req.getIdempotencyKey());
    }

    @Test
    void idemResultFirstMeansExecuteBusiness() {
        HomeFeedingServiceImpl.IdemResult r = HomeFeedingServiceImpl.IdemResult.first();
        assertTrue(r.first);
        assertNull(r.resultRef);
    }

    @Test
    void idemResultReplayCarriesPreviousResult() {
        HomeFeedingServiceImpl.IdemResult r = HomeFeedingServiceImpl.IdemResult.replay("42");
        assertFalse(r.first);
        assertEquals("42", r.resultRef);
    }
}
