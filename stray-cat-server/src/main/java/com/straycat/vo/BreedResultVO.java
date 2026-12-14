package com.straycat.vo;

import lombok.Data;

import java.math.BigDecimal;

/**
 * C 路线「外观品种推测」结果。
 *
 * <p>产品两态：matched=true（有把握，给品种）/ matched=false（认不出，诚实拒识）。
 * 工程上另有两种异常态：degraded（服务不可用，走错误提示）、rejected（图片未过内容安全检查）。
 *
 * <p>审核口径（设计稿 §6）：对外只说「外观品种推测 / 趣味识别」，
 * 绝不出现「品种鉴定 / 血统认证 / 纯种判定」，不宣称准确率。
 */
@Data
public class BreedResultVO {

    private boolean success;

    private boolean degraded;

    /** 图片未通过内容安全检查（87014）或照片不可用 */
    private boolean rejected;

    /** C 核心两态：是否给品种结果 */
    private boolean matched;

    private String breed;

    private String breedCn;

    private String breedIntro;

    /** softmax top1 概率（命中阈值 P 的依据），仅作「外观匹配度」展示，不得宣称为准确率 */
    private BigDecimal confidence;

    /** 原型余弦相似度（命中阈值 S 的依据，诊断用） */
    private BigDecimal similarity;

    private String rejectReason;

    private String message;

    /** 固定免责声明，命中态与认不出态都要展示 */
    private String disclaimer;

    /** 认不出态文案 */
    private String unmatchedTitle;

    private String unmatchedDesc;

    private static final String DEFAULT_DISCLAIMER =
            "根据外观推测，仅供参考，不能作为血统或领养决策依据";

    private static final String DEFAULT_UNMATCHED_TITLE = "这张没把握认出具体品种";

    private static final String DEFAULT_UNMATCHED_DESC =
            "很多家猫是田园猫或混血，本就没有单一品种；仅对特征明显的纯种猫给结果，认不出是正常情况";

    /** 统一降级结果：任何异常 / 超时 / 灰度关闭都返回它，HTTP 200，绝不抛 500 */
    public static BreedResultVO degraded() {
        BreedResultVO vo = new BreedResultVO();
        vo.setSuccess(false);
        vo.setDegraded(true);
        vo.setRejected(false);
        vo.setMatched(false);
        vo.setMessage("识别服务暂不可用，请稍后再试");
        vo.setDisclaimer(DEFAULT_DISCLAIMER);
        return vo;
    }

    public static BreedResultVO rejected(String reason, String message) {
        BreedResultVO vo = new BreedResultVO();
        vo.setSuccess(false);
        vo.setDegraded(false);
        vo.setRejected(true);
        vo.setMatched(false);
        vo.setRejectReason(reason);
        vo.setMessage(message == null || message.isBlank()
                ? "图片未通过内容安全检查，请更换照片" : message);
        vo.setDisclaimer(DEFAULT_DISCLAIMER);
        return vo;
    }

    /**
     * 识别超时（等待超过 breed.read-timeout-ms，默认 30s）：按「认不出」返回，
     * 与普通选图未命中同为 matched=false，前端走同一套认不出 UI，不再转圈或报错。
     */
    public static BreedResultVO timeout() {
        BreedResultVO vo = new BreedResultVO();
        vo.setSuccess(true);
        vo.setDegraded(false);
        vo.setRejected(false);
        vo.setMatched(false);
        vo.setMessage("识别超时，已按认不出处理");
        vo.setDisclaimer(DEFAULT_DISCLAIMER);
        vo.setUnmatchedTitle("这张没认出来");
        vo.setUnmatchedDesc("这次识别等得有点久，已先按认不出处理，照片不会保存；换一张更清晰、光线更充足的照片再试试");
        return vo;
    }

    /** 认不出：诚实拒识，与命中态同为一次「成功」的识别，只是没把握出结果 */
    public static BreedResultVO unmatched(String disclaimer, String title, String desc) {
        BreedResultVO vo = new BreedResultVO();
        vo.setSuccess(true);
        vo.setDegraded(false);
        vo.setRejected(false);
        vo.setMatched(false);
        vo.setMessage(DEFAULT_UNMATCHED_TITLE);
        vo.setDisclaimer(isBlank(disclaimer) ? DEFAULT_DISCLAIMER : disclaimer);
        vo.setUnmatchedTitle(isBlank(title) ? DEFAULT_UNMATCHED_TITLE : title);
        vo.setUnmatchedDesc(isBlank(desc) ? DEFAULT_UNMATCHED_DESC : desc);
        return vo;
    }

    /** 命中：模型非常自信（top1p≥P 且 protoSim≥S）才调用 */
    public static BreedResultVO matched(String breed, String breedCn, String breedIntro,
                                        double top1p, double protoSim, String disclaimer) {
        BreedResultVO vo = new BreedResultVO();
        vo.setSuccess(true);
        vo.setDegraded(false);
        vo.setRejected(false);
        vo.setMatched(true);
        vo.setBreed(breed);
        vo.setBreedCn(breedCn);
        vo.setBreedIntro(breedIntro);
        vo.setConfidence(BigDecimal.valueOf(top1p));
        vo.setSimilarity(BigDecimal.valueOf(protoSim));
        vo.setMessage("根据外观推测，可能是" + (isBlank(breedCn) ? breed : breedCn));
        vo.setDisclaimer(isBlank(disclaimer) ? DEFAULT_DISCLAIMER : disclaimer);
        return vo;
    }

    private static boolean isBlank(String s) {
        return s == null || s.isBlank();
    }
}
