package com.example.sm4.config;

import lombok.Getter;
import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * 加密配置属性
 */
@Getter
@Setter
@Component
@ConfigurationProperties(prefix = "app.security")
public class EncryptionProperties {

    /**
     * SM4秘钥（16字节，32位16进制）
     */
    private String sm4Key;

    /**
     * 是否启用全局加密（默认true）
     */
    private boolean enabled = true;

    /**
     * 启动时加载缓存标志
     */
    private boolean preLoad = true;

    /**
     * 加密表配置
     */
    private List<TableConfig> tables;

    /**
     * 明文开关缓存Key
     */
    private String toggleCacheKey = "sm4:encrypt:toggle";

    @Getter
    @Setter
    public static class TableConfig {
        /**
         * 实体类全限定名
         */
        private String entityClassName;

        /**
         * Mapper全限定名
         */
        private String mapperClassName;

        /**
         * 要加密的字段列表
         */
        private List<String> encryptFields;

        /**
         * 明文表名（当开关关闭时SELECT使用）
         */
        private String plaintextTableName;

        /**
         * 原表（加密表）名称
         */
        private String encryptTableName;
    }
}
