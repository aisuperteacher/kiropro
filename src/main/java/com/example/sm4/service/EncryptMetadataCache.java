package com.example.sm4.service;

import com.baomidou.mybatisplus.annotation.TableName;
import com.example.sm4.annotation.EncryptField;
import com.example.sm4.annotation.EncryptTable;
import com.example.sm4.annotation.FieldTypeEnum;
import com.example.sm4.config.EncryptionProperties;
import com.example.sm4.util.SM4Util;
import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import lombok.Getter;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.InitializingBean;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;
import org.springframework.util.CollectionUtils;
import org.springframework.util.StringUtils;

import java.lang.reflect.Field;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * 加密元数据缓存：缓存加密开关状态、实体字段元数据、表映射信息等。
 */
@Slf4j
@Component
public class EncryptMetadataCache implements InitializingBean {

    private final EncryptionProperties properties;
    private final StringRedisTemplate redisTemplate;

    private final AtomicBoolean toggle = new AtomicBoolean(true);

    /**
     * 缓存实体类对应的加密字段信息
     */
    @Getter
    private final Map<Class<?>, List<FieldMetadata>> encryptFieldCache = new ConcurrentHashMap<>();

    /**
     * Mapper类信息缓存
     */
    @Getter
    private final Set<String> encryptMapperClassNames = Collections.newSetFromMap(new ConcurrentHashMap<>());

    /**
     * Entity -> 表元数据
     */
    @Getter
    private final Map<Class<?>, TableMetadata> tableMetadataCache = new ConcurrentHashMap<>();

    /**
     * entityClass -> table config
     */
    private final Map<Class<?>, EncryptionProperties.TableConfig> tableConfigMap = new ConcurrentHashMap<>();

    /**
     * 加密表 -> 明文表映射
     */
    private final Map<String, String> encryptPlainTableMap = new ConcurrentHashMap<>();

    /**
     * 明文表缓存（entity class name -> plaintext table）
     */
    private final Cache<String, String> plaintextTableCache = Caffeine.newBuilder()
            .maximumSize(1000)
            .expireAfterAccess(Duration.ofMinutes(30))
            .build();

    @Autowired
    public EncryptMetadataCache(EncryptionProperties properties, StringRedisTemplate redisTemplate) {
        this.properties = properties;
        this.redisTemplate = redisTemplate;
    }

    @Override
    public void afterPropertiesSet() {
        if (properties == null) {
            log.warn("Encryption properties is null, skip initialization");
            return;
        }
        if (!StringUtils.hasText(properties.getSm4Key())) {
            throw new IllegalArgumentException("app.security.sm4-key must not be empty");
        }
        SM4Util.init(properties.getSm4Key());

        if (!CollectionUtils.isEmpty(properties.getTables())) {
            preloadMetadata();
        } else {
            log.warn("No encryption table configuration found. Add app.security.tables settings if encryption is required.");
        }

        refreshToggle();
    }

    /**
     * 预加载元数据
     */
    private void preloadMetadata() {
        properties.getTables().stream()
                .filter(Objects::nonNull)
                .forEach(tableConfig -> {
                    try {
                        Class<?> entityClass = Class.forName(tableConfig.getEntityClassName());
                        tableConfigMap.put(entityClass, tableConfig);

                        // 解析字段配置
                        List<FieldMetadata> fieldMetadataList = buildFieldMetadata(entityClass, tableConfig);
                        if (!fieldMetadataList.isEmpty()) {
                            encryptFieldCache.put(entityClass, fieldMetadataList);
                            log.debug("Loaded {} encrypt fields for entity {}", fieldMetadataList.size(), entityClass.getName());
                        }

                        if (StringUtils.hasText(tableConfig.getMapperClassName())) {
                            encryptMapperClassNames.add(tableConfig.getMapperClassName());
                        }

                        String encryptTableName = resolveEncryptTableName(entityClass, tableConfig);
                        String plaintextTableName = resolvePlaintextTableName(entityClass, tableConfig);

                        TableMetadata tableMetadata = TableMetadata.builder()
                                .encryptTableName(encryptTableName)
                                .plaintextTableName(plaintextTableName)
                                .mapperClassName(tableConfig.getMapperClassName())
                                .build();
                        tableMetadataCache.put(entityClass, tableMetadata);

                        if (StringUtils.hasText(encryptTableName) && StringUtils.hasText(plaintextTableName)) {
                            encryptPlainTableMap.put(encryptTableName, plaintextTableName);
                        }
                        if (StringUtils.hasText(plaintextTableName)) {
                            plaintextTableCache.put(entityClass.getName(), plaintextTableName);
                        }

                    } catch (ClassNotFoundException e) {
                        log.error("Failed to preload entity class: {}", tableConfig.getEntityClassName(), e);
                    }
                });
    }

    /**
     * 根据实体类构建字段元数据
     */
    private List<FieldMetadata> buildFieldMetadata(Class<?> entityClass, EncryptionProperties.TableConfig tableConfig) {
        List<FieldMetadata> metadataList = new ArrayList<>();
        Set<String> processed = new HashSet<>();

        if (tableConfig != null && !CollectionUtils.isEmpty(tableConfig.getEncryptFields())) {
            for (String definition : tableConfig.getEncryptFields()) {
                ParsedFieldDefinition parsed = parseFieldDefinition(definition);
                if (parsed == null || !StringUtils.hasText(parsed.getFieldName())) {
                    continue;
                }

                Field field = findField(entityClass, parsed.getFieldName());
                if (field == null) {
                    log.warn("Field {} not found in entity {}", parsed.getFieldName(), entityClass.getName());
                    continue;
                }

                EncryptField annotation = field.getAnnotation(EncryptField.class);
                FieldTypeEnum fieldType = parsed.getFieldType();
                String plaintextColumn = parsed.getPlaintextColumn();

                if (annotation != null) {
                    if (fieldType == null || fieldType == FieldTypeEnum.OTHER) {
                        fieldType = annotation.value();
                    }
                    if (!StringUtils.hasText(plaintextColumn) && StringUtils.hasText(annotation.plaintextColumn())) {
                        plaintextColumn = annotation.plaintextColumn();
                    }
                }

                if (fieldType == null || fieldType == FieldTypeEnum.OTHER) {
                    fieldType = inferFieldType(field.getName());
                }

                metadataList.add(FieldMetadata.builder()
                        .field(field)
                        .fieldType(fieldType)
                        .plaintextColumn(plaintextColumn)
                        .build());
                processed.add(field.getName());
            }
        }

        // 处理注解标记但未在配置中显式声明的字段
        for (Field field : getAllFields(entityClass)) {
            if (!field.isAnnotationPresent(EncryptField.class)) {
                continue;
            }
            if (processed.contains(field.getName())) {
                continue;
            }
            EncryptField annotation = field.getAnnotation(EncryptField.class);
            metadataList.add(FieldMetadata.builder()
                    .field(field)
                    .fieldType(annotation.value())
                    .plaintextColumn(annotation.plaintextColumn())
                    .build());
        }

        return metadataList;
    }

    /**
     * 刷新开关状态
     */
    public void refreshToggle() {
        try {
            String value = redisTemplate.opsForValue().get(properties.getToggleCacheKey());
            if (StringUtils.hasText(value)) {
                toggle.set(Boolean.parseBoolean(value));
            } else {
                toggle.set(properties.isEnabled());
            }
        } catch (Exception e) {
            log.error("Failed to load toggle from redis", e);
            toggle.set(properties.isEnabled());
        }
        log.info("Encryption toggle is now: {}", toggle.get());
    }

    /**
     * 获取当前开关状态
     */
    public boolean isToggleOn() {
        return toggle.get();
    }

    /**
     * 更新开关状态
     */
    public void updateToggle(boolean enable) {
        toggle.set(enable);
        try {
            redisTemplate.opsForValue().set(properties.getToggleCacheKey(), String.valueOf(enable));
        } catch (Exception e) {
            log.error("Failed to persist toggle to redis", e);
        }
    }

    /**
     * 获取实体类的加密字段元数据
     */
    public List<FieldMetadata> getEncryptFields(Class<?> entityClass) {
        List<FieldMetadata> cached = encryptFieldCache.get(entityClass);
        if (cached != null) {
            return cached;
        }
        EncryptionProperties.TableConfig tableConfig = tableConfigMap.get(entityClass);
        List<FieldMetadata> metadataList = buildFieldMetadata(entityClass, tableConfig);
        if (!metadataList.isEmpty()) {
            encryptFieldCache.put(entityClass, metadataList);
        }
        return metadataList;
    }

    /**
     * 判断Mapper是否需要加密
     */
    public boolean isEncryptMapper(String mapperClassName) {
        if (!StringUtils.hasText(mapperClassName)) {
            return false;
        }
        return encryptMapperClassNames.contains(mapperClassName);
    }

    /**
     * 获取明文表名
     */
    public String getPlaintextTableName(Class<?> entityClass) {
        TableMetadata metadata = tableMetadataCache.get(entityClass);
        if (metadata != null) {
            return metadata.getPlaintextTableName();
        }
        return plaintextTableCache.getIfPresent(entityClass.getName());
    }

    /**
     * 获取加密表到明文表的映射
     */
    public Map<String, String> getEncryptPlainTableMap() {
        return encryptPlainTableMap;
    }

    /**
     * 刷新缓存
     */
    public synchronized void refresh() {
        encryptFieldCache.clear();
        encryptMapperClassNames.clear();
        tableMetadataCache.clear();
        tableConfigMap.clear();
        encryptPlainTableMap.clear();
        plaintextTableCache.invalidateAll();

        if (!CollectionUtils.isEmpty(properties.getTables())) {
            preloadMetadata();
        }
    }

    /**
     * 解析字段配置：支持以下格式
     * fieldName
     * fieldName:PHONE
     * fieldName:PHONE:plaintext_column
     */
    private ParsedFieldDefinition parseFieldDefinition(String definition) {
        if (!StringUtils.hasText(definition)) {
            return null;
        }
        String[] parts = definition.split(":");
        String fieldName = parts[0].trim();
        FieldTypeEnum fieldType = null;
        String plaintextColumn = null;

        if (parts.length > 1 && StringUtils.hasText(parts[1])) {
            try {
                fieldType = FieldTypeEnum.valueOf(parts[1].trim().toUpperCase());
            } catch (IllegalArgumentException ex) {
                log.warn("Invalid field type {} in definition {}", parts[1], definition);
            }
        }
        if (parts.length > 2 && StringUtils.hasText(parts[2])) {
            plaintextColumn = parts[2].trim();
        }
        return new ParsedFieldDefinition(fieldName, fieldType, plaintextColumn);
    }

    private Field findField(Class<?> clazz, String fieldName) {
        for (Field field : getAllFields(clazz)) {
            if (Objects.equals(field.getName(), fieldName)) {
                field.setAccessible(true);
                return field;
            }
        }
        return null;
    }

    private List<Field> getAllFields(Class<?> clazz) {
        List<Field> fields = new ArrayList<>();
        Class<?> current = clazz;
        while (current != null && current != Object.class) {
            fields.addAll(Arrays.asList(current.getDeclaredFields()));
            current = current.getSuperclass();
        }
        return fields;
    }

    private FieldTypeEnum inferFieldType(String fieldName) {
        if (!StringUtils.hasText(fieldName)) {
            return FieldTypeEnum.OTHER;
        }
        String lower = fieldName.toLowerCase(Locale.ENGLISH);
        if (lower.contains("idcard") || lower.contains("id_card") || lower.contains("identity")) {
            return FieldTypeEnum.ID_CARD;
        }
        if (lower.contains("phone") || lower.contains("mobile") || lower.contains("tel")) {
            return FieldTypeEnum.PHONE;
        }
        return FieldTypeEnum.OTHER;
    }

    private String resolveEncryptTableName(Class<?> entityClass, EncryptionProperties.TableConfig tableConfig) {
        if (tableConfig != null && StringUtils.hasText(tableConfig.getEncryptTableName())) {
            return tableConfig.getEncryptTableName();
        }
        EncryptTable encryptTable = entityClass.getAnnotation(EncryptTable.class);
        if (encryptTable != null && StringUtils.hasText(encryptTable.value())) {
            return encryptTable.value();
        }
        TableName tableName = entityClass.getAnnotation(TableName.class);
        if (tableName != null && StringUtils.hasText(tableName.value())) {
            return tableName.value();
        }
        return entityClass.getSimpleName();
    }

    private String resolvePlaintextTableName(Class<?> entityClass, EncryptionProperties.TableConfig tableConfig) {
        if (tableConfig != null && StringUtils.hasText(tableConfig.getPlaintextTableName())) {
            return tableConfig.getPlaintextTableName();
        }
        EncryptTable encryptTable = entityClass.getAnnotation(EncryptTable.class);
        if (encryptTable != null && StringUtils.hasText(encryptTable.plaintextTable())) {
            return encryptTable.plaintextTable();
        }
        return null;
    }

    @Getter
    @lombok.Builder
    public static class FieldMetadata {
        private final Field field;
        private final FieldTypeEnum fieldType;
        private final String plaintextColumn;
    }

    @Getter
    @lombok.Builder
    public static class TableMetadata {
        private final String encryptTableName;
        private final String plaintextTableName;
        private final String mapperClassName;
    }

    private static class ParsedFieldDefinition {
        private final String fieldName;
        private final FieldTypeEnum fieldType;
        private final String plaintextColumn;

        ParsedFieldDefinition(String fieldName, FieldTypeEnum fieldType, String plaintextColumn) {
            this.fieldName = fieldName;
            this.fieldType = fieldType;
            this.plaintextColumn = plaintextColumn;
        }

        public String getFieldName() {
            return fieldName;
        }

        public FieldTypeEnum getFieldType() {
            return fieldType;
        }

        public String getPlaintextColumn() {
            return plaintextColumn;
        }
    }
}
