package com.example.sm4.util;

import cn.hutool.core.codec.Base64;
import cn.hutool.core.util.HexUtil;
import cn.hutool.core.util.StrUtil;
import cn.hutool.crypto.Mode;
import cn.hutool.crypto.Padding;
import cn.hutool.crypto.symmetric.SM4;
import lombok.extern.slf4j.Slf4j;

import java.nio.charset.StandardCharsets;

/**
 * SM4加密解密工具类
 * 使用ECB模式，PKCS5Padding填充
 */
@Slf4j
public class SM4Util {

    private static volatile SM4 sm4;

    /**
     * 初始化SM4实例
     *
     * @param key 16字节密钥或32位十六进制密钥
     */
    public static synchronized void init(String key) {
        if (StrUtil.isBlank(key)) {
            throw new IllegalArgumentException("SM4 key cannot be empty");
        }
        try {
            byte[] keyBytes = resolveKey(key);
            sm4 = new SM4(Mode.ECB, Padding.PKCS5Padding, keyBytes);
            log.info("SM4 initialized successfully");
        } catch (Exception e) {
            log.error("Failed to initialize SM4", e);
            throw new RuntimeException("SM4 initialization failed", e);
        }
    }

    /**
     * 加密
     *
     * @param plaintext 明文
     * @return Base64编码的密文
     */
    public static String encrypt(String plaintext) {
        if (StrUtil.isBlank(plaintext)) {
            return plaintext;
        }
        if (sm4 == null) {
            throw new IllegalStateException("SM4 not initialized");
        }
        try {
            byte[] encrypted = sm4.encrypt(plaintext.getBytes(StandardCharsets.UTF_8));
            return Base64.encode(encrypted);
        } catch (Exception e) {
            log.error("SM4 encryption failed for text: {}", plaintext, e);
            throw new RuntimeException("SM4 encryption failed", e);
        }
    }

    /**
     * 解密
     *
     * @param ciphertext Base64编码的密文
     * @return 明文
     */
    public static String decrypt(String ciphertext) {
        if (StrUtil.isBlank(ciphertext)) {
            return ciphertext;
        }
        if (sm4 == null) {
            throw new IllegalStateException("SM4 not initialized");
        }
        try {
            byte[] decoded = Base64.decode(ciphertext);
            byte[] decrypted = sm4.decrypt(decoded);
            return new String(decrypted, StandardCharsets.UTF_8);
        } catch (Exception e) {
            log.error("SM4 decryption failed for text: {}", ciphertext, e);
            // 解密失败时返回原文，避免影响业务
            return ciphertext;
        }
    }

    public static String[] encryptBatch(String... plaintexts) {
        if (plaintexts == null || plaintexts.length == 0) {
            return plaintexts;
        }
        String[] result = new String[plaintexts.length];
        for (int i = 0; i < plaintexts.length; i++) {
            result[i] = encrypt(plaintexts[i]);
        }
        return result;
    }

    public static String[] decryptBatch(String... ciphertexts) {
        if (ciphertexts == null || ciphertexts.length == 0) {
            return ciphertexts;
        }
        String[] result = new String[ciphertexts.length];
        for (int i = 0; i < ciphertexts.length; i++) {
            result[i] = decrypt(ciphertexts[i]);
        }
        return result;
    }

    private static byte[] resolveKey(String key) {
        String trimmed = key.trim();
        if (trimmed.matches("^[0-9a-fA-F]{32}$")) {
            return HexUtil.decodeHex(trimmed);
        }
        byte[] bytes = trimmed.getBytes(StandardCharsets.UTF_8);
        if (bytes.length != 16) {
            throw new IllegalArgumentException("SM4 key must be 16 bytes (or 32 hex characters)");
        }
        return bytes;
    }
}
