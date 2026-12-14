package com.straycat.util;

import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import jakarta.annotation.PostConstruct;
import javax.crypto.Cipher;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.util.Base64;

/**
 * 联系方式 / 详细地址的对称加密。
 *
 * 密钥来源：环境变量 HOME_FEED_CONTACT_KEY（Base64 编码的 32 字节 AES 密钥）。
 * 生成方式：openssl rand -base64 32
 *
 * 安全约定：
 * - 未配置密钥时 encrypt 直接抛异常，宁可让发布失败，也绝不明文落库。
 * - decrypt 失败只返回 null 并告警，不让列表页因历史脏数据整体崩溃。
 * - 本类的任何方法都不打印明文。
 */
@Slf4j
@Component
public class ContactCipher {

    private static final String TRANSFORMATION = "AES/GCM/NoPadding";
    private static final int IV_LENGTH = 12;
    private static final int TAG_BITS = 128;
    private static final String SEPARATOR = ":";

    @Value("${home-feeding.contact-key:}")
    private String keyBase64;

    private SecretKey key;

    private final SecureRandom random = new SecureRandom();

    @PostConstruct
    void init() {
        if (keyBase64 == null || keyBase64.trim().isEmpty()) {
            log.warn("未配置 home-feeding.contact-key，上门喂养订单将拒绝发布（避免明文落库）");
            return;
        }
        try {
            byte[] raw = Base64.getDecoder().decode(keyBase64.trim());
            if (raw.length != 16 && raw.length != 24 && raw.length != 32) {
                log.error("home-feeding.contact-key 长度非法({}字节)，应为 16/24/32", raw.length);
                return;
            }
            this.key = new SecretKeySpec(raw, "AES");
            log.info("上门喂养联系方式加密已就绪");
        } catch (Exception e) {
            log.error("home-feeding.contact-key 解析失败: {}", e.getMessage());
        }
    }

    public boolean available() {
        return key != null;
    }

    /**
     * 加密，返回 Base64(iv):Base64(cipher)。
     */
    public String encrypt(String plain) {
        if (plain == null) {
            return null;
        }
        if (key == null) {
            throw new IllegalStateException("联系方式加密密钥未配置，拒绝写入明文");
        }
        try {
            byte[] iv = new byte[IV_LENGTH];
            random.nextBytes(iv);
            Cipher cipher = Cipher.getInstance(TRANSFORMATION);
            cipher.init(Cipher.ENCRYPT_MODE, key, new GCMParameterSpec(TAG_BITS, iv));
            byte[] encrypted = cipher.doFinal(plain.getBytes(StandardCharsets.UTF_8));
            Base64.Encoder enc = Base64.getEncoder();
            return enc.encodeToString(iv) + SEPARATOR + enc.encodeToString(encrypted);
        } catch (Exception e) {
            throw new IllegalStateException("联系方式加密失败", e);
        }
    }

    /**
     * 解密。失败返回 null，不抛出，避免拖垮列表查询。
     */
    public String decrypt(String cipherText) {
        if (cipherText == null || cipherText.isEmpty() || key == null) {
            return null;
        }
        int idx = cipherText.indexOf(SEPARATOR);
        if (idx <= 0) {
            log.warn("联系方式密文格式非法，跳过解密");
            return null;
        }
        try {
            Base64.Decoder dec = Base64.getDecoder();
            byte[] iv = dec.decode(cipherText.substring(0, idx));
            byte[] data = dec.decode(cipherText.substring(idx + 1));
            Cipher cipher = Cipher.getInstance(TRANSFORMATION);
            cipher.init(Cipher.DECRYPT_MODE, key, new GCMParameterSpec(TAG_BITS, iv));
            return new String(cipher.doFinal(data), StandardCharsets.UTF_8);
        } catch (Exception e) {
            log.warn("联系方式解密失败（密钥可能已更换）: {}", e.getClass().getSimpleName());
            return null;
        }
    }

    /**
     * 生成展示用掩码。
     * 手机号（11 位数字）：138****1234
     * 其他（微信号）：前 3 后 2，中间 ***
     */
    public static String mask(String value) {
        if (value == null || value.isEmpty()) {
            return "";
        }
        String v = value.trim();
        if (v.matches("^1\\d{10}$")) {
            return v.substring(0, 3) + "****" + v.substring(7);
        }
        if (v.length() <= 4) {
            return "***";
        }
        if (v.length() <= 6) {
            return v.charAt(0) + "***" + v.charAt(v.length() - 1);
        }
        return v.substring(0, 3) + "***" + v.substring(v.length() - 2);
    }

    /** 手机号粗校验（仅用于 contactType=2 时的入参校验） */
    public static boolean isPhone(String value) {
        return value != null && value.trim().matches("^1\\d{10}$");
    }
}
