package com.straycat.util;

import com.straycat.common.ResultCode;
import com.straycat.exception.BusinessException;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * 服务评价的规则常量与校验。
 *
 * 集中在一处，既保证接口与服务用的是同一套口径，也方便单测覆盖。
 */
public final class ReviewRules {

    /**
     * 服务印象标签白名单：只做正向/中性。
     * 负向感受不设标签，引导写进文字走人工审核，避免标签化差评引发申诉。
     */
    public static final List<String> TAGS = Arrays.asList(
            "准时上门", "照顾细致", "沟通顺畅", "反馈及时", "环境整洁", "猫咪很亲人");

    public static final int TAG_MAX = 5;

    public static final int CONTENT_MAX = 200;

    /** 服务完成后多少天内可评价 */
    public static final int WINDOW_DAYS = 7;

    private ReviewRules() {
    }

    /**
     * 校验并去重标签。空列表合法（只打分不打标签）。
     */
    public static List<String> normalizeTags(List<String> raw) {
        List<String> result = new ArrayList<>();
        if (raw == null || raw.isEmpty()) {
            return result;
        }
        for (String item : raw) {
            if (item == null) {
                continue;
            }
            String tag = item.trim();
            if (tag.isEmpty()) {
                continue;
            }
            if (!TAGS.contains(tag)) {
                throw new BusinessException(ResultCode.PARAM_ERROR.getCode(), "评价标签不合法，请重新选择");
            }
            if (!result.contains(tag)) {
                result.add(tag);
            }
        }
        if (result.size() > TAG_MAX) {
            throw new BusinessException(ResultCode.PARAM_ERROR.getCode(), "最多选择 " + TAG_MAX + " 个标签");
        }
        return result;
    }

    /**
     * 返回去掉首尾空白的评价文字；超长直接拒绝。
     */
    public static String normalizeContent(String raw) {
        String content = raw == null ? "" : raw.trim();
        if (content.length() > CONTENT_MAX) {
            throw new BusinessException(ResultCode.PARAM_ERROR.getCode(), "评价最多 " + CONTENT_MAX + " 字");
        }
        return content;
    }

    /**
     * 是否仍在评价时限内。
     * base 为空视为不限制——兼容上线初期没有 finished_at 的历史订单。
     */
    public static boolean isWithinWindow(LocalDateTime base, LocalDateTime now) {
        if (base == null) {
            return true;
        }
        return !base.plusDays(WINDOW_DAYS).isBefore(now);
    }

    /**
     * 评价截止时间；base 为空返回 null。
     */
    public static LocalDateTime deadline(LocalDateTime base) {
        return base == null ? null : base.plusDays(WINDOW_DAYS);
    }
}
