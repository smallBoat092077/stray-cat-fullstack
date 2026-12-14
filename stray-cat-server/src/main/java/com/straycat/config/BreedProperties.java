package com.straycat.config;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;

/**
 * C 路线「家养/纯血猫 外观品种推测」独立服务配置。
 *
 * <p><b>阈值唯一口径</b>：门限 P / S 只在这里配置（可由 app.env 覆盖），
 * Python 服务只返回 top1p / proto_sim 原始观测量、不做判定。
 * 这是为了避免一期花纹识别踩过的「Java/Python 双阈值漂移」坑。
 *
 * <p>默认 enabled=false 灰度安全：生产未显式打开时，所有请求直接降级，不影响任何现有功能。
 */
@Data
@Component
@ConfigurationProperties(prefix = "breed")
public class BreedProperties {

    /** 内网独立品种识别服务根地址（与 1.4.3 花纹识别容器分离） */
    private String baseUrl = "http://breed:8001";

    /** 灰度开关：false 时所有转发短路降级 */
    private boolean enabled = false;

    private int connectTimeoutMs = 2000;

    /**
     * 单次请求整体超时（含模型推理）。POC 实测 P95 12.8ms，热态 0.3~2s；
     * 但 UAT 低配宿主机 swap 换页会让空闲后首次推理达到 8~15s，8s 会误判降级。
     * 默认放宽到 30s（与 application.yml 的 ${BREED_READ_TIMEOUT_MS:30000} 一致），可由 app.env 覆盖。
     */
    private int readTimeoutMs = 30000;

    /** 门限 P：softmax top1 概率下限（C 路线审定工作点 P=0.92 / S=0.80） */
    private BigDecimal probThreshold = new BigDecimal("0.92");

    /** 门限 S：原型余弦相似度下限（C 路线审定工作点 P=0.92 / S=0.80），与 P 为 AND 关系 */
    private BigDecimal protoSimThreshold = new BigDecimal("0.80");
}
