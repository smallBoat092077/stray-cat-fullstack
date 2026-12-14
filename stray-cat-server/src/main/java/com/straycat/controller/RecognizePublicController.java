package com.straycat.controller;

import com.straycat.common.PhotoValidator;
import com.straycat.common.Result;
import com.straycat.service.ContentSecurityService;
import com.straycat.service.RecognitionService;
import com.straycat.vo.RecognizeResultVO;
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
 * 首页「识别流浪猫」公开接口：游客可用、图片只在内存转发、不落盘不写库。
 *
 * <p>任何识别侧异常都以 HTTP 200 + degraded 结果返回，绝不 500；
 * 图片内容安全命中 87014 时以 200 + rejected 结果返回，前端提示更换照片。
 */
@Tag(name = "公开识别")
@Slf4j
@RestController
@RequestMapping("/recognize/public")
@RequiredArgsConstructor
public class RecognizePublicController {

    /** 微信 img_sec_check 的 media 上限 2M，超过直接让前端重拍 */
    private static final int MAX_IMAGE_BYTES = 2 * 1024 * 1024;

    private final RecognitionService recognitionService;

    private final ContentSecurityService contentSecurityService;

    @Operation(summary = "游客拍照比对花纹（免登、不留痕、异常一律降级）")
    @PostMapping("/match")
    public Result<RecognizeResultVO> match(
            @RequestParam("photo") MultipartFile photo,
            @RequestParam(required = false) Integer topK) {
        String invalid = PhotoValidator.validate(photo);
        if (invalid != null) {
            return Result.error(invalid);
        }
        byte[] bytes;
        try {
            bytes = photo.getBytes();
        } catch (IOException e) {
            log.warn("公开识别读取照片失败: {}", e.getMessage());
            return Result.error("照片读取失败，请重新上传");
        }
        if (bytes.length > MAX_IMAGE_BYTES) {
            return Result.error("图片过大（上限 2M），请重新拍摄");
        }

        try {
            if (!contentSecurityService.checkImage(bytes)) {
                return Result.success(RecognizeResultVO.rejected(
                        "content_risk", "图片未通过内容安全检查，请更换照片"));
            }
        } catch (Exception e) {
            // 安全接口自身异常按 fail-open 处理，不阻断正常游客
            log.warn("公开识别图片安全检查异常，放行并记录: {}", e.getMessage());
        }

        try {
            return Result.success(recognitionService.recognizePublic(
                    bytes, photo.getOriginalFilename(), topK));
        } catch (Exception e) {
            log.warn("公开识别异常，返回降级结果: {}", e.getMessage());
            return Result.success(RecognizeResultVO.degraded());
        }
    }
}
