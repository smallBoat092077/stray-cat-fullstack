package com.straycat.controller;

import com.fasterxml.jackson.databind.JsonNode;
import com.straycat.client.BreedClient;
import com.straycat.common.PhotoValidator;
import com.straycat.common.Result;
import com.straycat.config.BreedProperties;
import com.straycat.service.ContentSecurityService;
import com.straycat.vo.BreedResultVO;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;

/**
 * C 路线「家养/纯血猫 外观品种推测」公开接口：游客可用、照片只在内存转发、不落盘不写库。
 *
 * <p>与 1.4.3 花纹识别（RecognizePublicController）完全平行、互不引用；
 * 复用同一套 PhotoValidator 与 ContentSecurityService 保证校验口径一致。
 *
 * <p><b>门限判定在本层</b>：Python 只回 top1p / proto_sim，这里按
 * breed.prob-threshold(P) 与 breed.proto-sim-threshold(S) 做 AND 判定，
 * 达标才 matched，否则 unmatched（诚实拒识）。阈值唯一口径在 BreedProperties。
 *
 * <p>任何识别侧异常都以 HTTP 200 + degraded 结果返回，绝不 500；
 * 图片内容安全命中 87014 时以 200 + rejected 结果返回。
 */
@Tag(name = "外观品种推测（C 路线）")
@Slf4j
@RestController
@RequestMapping("/breed/public")
@RequiredArgsConstructor
public class BreedPublicController {

    /** 微信 img_sec_check 的 media 上限 2M，超过直接让前端重拍 */
    private static final int MAX_IMAGE_BYTES = 2 * 1024 * 1024;

    private final BreedClient breedClient;

    private final BreedProperties breedProperties;

    private final ContentSecurityService contentSecurityService;

    @Operation(summary = "游客拍照推测外观品种（免登、不留痕、异常一律降级）")
    @PostMapping("/recognize")
    public Result<BreedResultVO> recognize(
            @RequestParam("photo") MultipartFile photo) {
        String invalid = PhotoValidator.validate(photo);
        if (invalid != null) {
            return Result.error(invalid);
        }
        byte[] bytes;
        try {
            bytes = photo.getBytes();
        } catch (IOException e) {
            log.warn("外观品种推测读取照片失败: {}", e.getMessage());
            return Result.error("照片读取失败，请重新上传");
        }
        if (bytes.length > MAX_IMAGE_BYTES) {
            return Result.error("图片过大（上限 2M），请重新拍摄");
        }

        // 内容安全：与一期同一策略，命中违规返回 rejected，接口自身异常 fail-open 放行
        try {
            if (!contentSecurityService.checkImage(bytes)) {
                return Result.success(BreedResultVO.rejected(
                        "content_risk", "图片未通过内容安全检查，请更换照片"));
            }
        } catch (Exception e) {
            log.warn("外观品种推测图片安全检查异常，放行并记录: {}", e.getMessage());
        }

        try {
            BreedClient.Outcome outcome = breedClient.call(bytes, photo.getOriginalFilename());
            if (outcome.timedOut()) {
                // 等待超过 breed.read-timeout-ms（默认 30s）：直接按「认不出」返回，前端停止转圈
                return Result.success(BreedResultVO.timeout());
            }
            JsonNode response = outcome.body();
            if (response == null || response.path("degraded").asBoolean(false)
                    || !response.path("success").asBoolean(false)) {
                return Result.success(BreedResultVO.degraded());
            }

            double top1p = response.path("top1p").asDouble(0.0);
            double protoSim = response.path("proto_sim").asDouble(0.0);
            double p = breedProperties.getProbThreshold().doubleValue();
            double s = breedProperties.getProtoSimThreshold().doubleValue();
            boolean matched = top1p >= p && protoSim >= s;

            String disclaimer = response.path("disclaimer").asText(null);
            if (!matched) {
                return Result.success(BreedResultVO.unmatched(
                        disclaimer,
                        response.path("unmatched_title").asText(null),
                        response.path("unmatched_desc").asText(null)));
            }
            return Result.success(BreedResultVO.matched(
                    response.path("pred_class").asText(""),
                    response.path("pred_cn").asText(""),
                    response.path("pred_intro").asText(""),
                    top1p, protoSim, disclaimer));
        } catch (Exception e) {
            log.warn("外观品种推测异常，返回降级结果: {}", e.getMessage());
            return Result.success(BreedResultVO.degraded());
        }
    }
}
