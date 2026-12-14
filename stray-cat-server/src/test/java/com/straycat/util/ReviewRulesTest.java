package com.straycat.util;

import com.straycat.exception.BusinessException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 服务评价规则单测：标签白名单、数量上限、文字长度、7 天时限。
 * 这些是接口层唯一的口径，改规则必须先改这里。
 */
class ReviewRulesTest {

    @Test
    @DisplayName("合法标签原样保留，顺序不变")
    void normalizeTags_keepsLegalTags() {
        List<String> result = ReviewRules.normalizeTags(Arrays.asList("准时上门", "照顾细致"));
        assertEquals(Arrays.asList("准时上门", "照顾细致"), result);
    }

    @Test
    @DisplayName("重复标签自动去重，空白项丢弃")
    void normalizeTags_dedupesAndSkipsBlank() {
        List<String> result = ReviewRules.normalizeTags(Arrays.asList("准时上门", "准时上门", "  ", null));
        assertEquals(1, result.size());
        assertEquals("准时上门", result.get(0));
    }

    @Test
    @DisplayName("空入参返回空列表，允许只打分不打标签")
    void normalizeTags_emptyIsLegal() {
        assertTrue(ReviewRules.normalizeTags(null).isEmpty());
        assertTrue(ReviewRules.normalizeTags(new ArrayList<>()).isEmpty());
    }

    @Test
    @DisplayName("白名单外的标签必须拒绝，防止前端塞自定义差评标签")
    void normalizeTags_rejectsUnknownTag() {
        assertThrows(BusinessException.class,
                () -> ReviewRules.normalizeTags(Arrays.asList("迟到两小时")));
    }

    @Test
    @DisplayName("超过 5 个标签必须拒绝")
    void normalizeTags_rejectsTooMany() {
        List<String> six = Arrays.asList("准时上门", "照顾细致", "沟通顺畅", "反馈及时", "环境整洁", "猫咪很亲人");
        assertEquals(6, six.size());
        assertThrows(BusinessException.class, () -> ReviewRules.normalizeTags(six));
    }

    @Test
    @DisplayName("文字去首尾空白，200 字边界可通过，201 字拒绝")
    void normalizeContent_lengthRule() {
        assertEquals("很好", ReviewRules.normalizeContent("  很好  "));
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < ReviewRules.CONTENT_MAX; i++) {
            sb.append('好');
        }
        assertEquals(ReviewRules.CONTENT_MAX, ReviewRules.normalizeContent(sb.toString()).length());

        sb.append('好');
        assertThrows(BusinessException.class, () -> ReviewRules.normalizeContent(sb.toString()));
    }

    @Test
    @DisplayName("空文字归一为空串，不报错")
    void normalizeContent_blankIsEmpty() {
        assertEquals("", ReviewRules.normalizeContent(null));
        assertEquals("", ReviewRules.normalizeContent("   "));
    }

    @Test
    @DisplayName("7 天时限：第 6 天可评、第 7 天整仍可评、第 8 天拒绝")
    void isWithinWindow_boundaries() {
        LocalDateTime base = LocalDateTime.of(2026, 12, 1, 10, 0);

        assertTrue(ReviewRules.isWithinWindow(base, base.plusDays(6)));
        assertTrue(ReviewRules.isWithinWindow(base, base.plusDays(7)));
        assertFalse(ReviewRules.isWithinWindow(base, base.plusDays(7).plusSeconds(1)));
        assertFalse(ReviewRules.isWithinWindow(base, base.plusDays(8)));
    }

    @Test
    @DisplayName("没有完成时间的历史订单不受时限限制")
    void isWithinWindow_nullBaseIsUnlimited() {
        assertTrue(ReviewRules.isWithinWindow(null, LocalDateTime.now()));
        assertNull(ReviewRules.deadline(null));
    }

    @Test
    @DisplayName("截止时间 = 完成时间 + 7 天")
    void deadline_isBasePlusSevenDays() {
        LocalDateTime base = LocalDateTime.of(2026, 12, 1, 10, 0);
        assertEquals(base.plusDays(7), ReviewRules.deadline(base));
    }
}
