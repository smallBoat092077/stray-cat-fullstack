package com.straycat.util;

import org.junit.jupiter.api.Test;

import java.util.Base64;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 联系方式加密与掩码的核心行为验证（不依赖数据库）。
 */
class ContactCipherTest {

    private ContactCipher newCipher(String keyBase64) {
        ContactCipher cipher = new ContactCipher();
        // 与 Spring @Value 注入等价
        org.springframework.test.util.ReflectionTestUtils.setField(cipher, "keyBase64", keyBase64);
        cipher.init();
        return cipher;
    }

    private String key() {
        // 32 字节全 1 的测试密钥，仅用于单测
        return Base64.getEncoder().encodeToString(new byte[32]);
    }

    @Test
    void encryptThenDecrypt_roundTrip() {
        ContactCipher cipher = newCipher(key());
        assertTrue(cipher.available());

        String plain = "13812345678";
        String encrypted = cipher.encrypt(plain);
        assertNotNull(encrypted);
        // 密文不能包含明文
        assertNotEquals(plain, encrypted);
        assertTrue(encrypted.contains(":"));

        assertEquals(plain, cipher.decrypt(encrypted));
    }

    @Test
    void encrypt_isRandomized() {
        ContactCipher cipher = newCipher(key());
        String plain = "wxid_abc123";
        // 同一明文两次加密应产生不同密文（随机 IV）
        assertNotEquals(cipher.encrypt(plain), cipher.encrypt(plain));
    }

    @Test
    void decrypt_withBrokenData_returnsNull() {
        ContactCipher cipher = newCipher(key());
        assertEquals(null, cipher.decrypt("not-a-cipher"));
        assertEquals(null, cipher.decrypt("YWJj:ZGVm"));
    }

    @Test
    void encrypt_withoutKey_throws() {
        ContactCipher cipher = newCipher("");
        assertTrue(!cipher.available());
        assertThrows(IllegalStateException.class, () -> cipher.encrypt("13812345678"));
    }

    @Test
    void mask_phone() {
        assertEquals("138****5678", ContactCipher.mask("13812345678"));
    }

    @Test
    void mask_wechat() {
        assertEquals("ice***mm", ContactCipher.mask("ice_plmm"));
        assertEquals("***", ContactCipher.mask("abc"));
    }

    @Test
    void isPhone() {
        assertTrue(ContactCipher.isPhone("13812345678"));
        assertTrue(!ContactCipher.isPhone("23812345678"));
        assertTrue(!ContactCipher.isPhone("1381234567"));
        assertTrue(!ContactCipher.isPhone(null));
    }
}
