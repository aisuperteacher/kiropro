package com.example.sm4.interceptor;

import com.baomidou.mybatisplus.core.toolkit.PluginUtils;
import com.example.sm4.service.EncryptMetadataCache;
import com.example.sm4.util.SM4Util;
import lombok.extern.slf4j.Slf4j;
import org.apache.ibatis.executor.parameter.ParameterHandler;
import org.apache.ibatis.executor.resultset.ResultSetHandler;
import org.apache.ibatis.mapping.BoundSql;
import org.apache.ibatis.mapping.MappedStatement;
import org.apache.ibatis.mapping.SqlCommandType;
import org.apache.ibatis.plugin.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;
import org.springframework.util.CollectionUtils;
import org.springframework.util.StringUtils;

import java.lang.reflect.Field;
import java.sql.PreparedStatement;
import java.sql.Statement;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import java.util.Properties;

/**
 * MyBatis拦截器 - 处理SM4加密解密
 * 1. INSERT/UPDATE时对配置的字段进行加密
 * 2. SELECT时对配置的字段进行解密
 * 3. 根据Redis开关状态决定是否进行加密解密
 */
@Slf4j
@Component
@Intercepts({
        @Signature(type = ParameterHandler.class, method = "setParameters", args = {PreparedStatement.class}),
        @Signature(type = ResultSetHandler.class, method = "handleResultSets", args = {Statement.class})
})
public class EncryptDecryptInterceptor implements Interceptor {

    @Autowired
    private EncryptMetadataCache metadataCache;

    private final ConcurrentMap<Object, Boolean> processedObjects = new ConcurrentHashMap<>();

    @Override
    public Object intercept(Invocation invocation) throws Throwable {
        Object target = invocation.getTarget();

        if (target instanceof ParameterHandler) {
            return handleParameterEncryption(invocation);
        } else if (target instanceof ResultSetHandler) {
            return handleResultDecryption(invocation);
        }
        return invocation.proceed();
    }

    /**
     * 处理参数加密 (INSERT/UPDATE)
     */
    private Object handleParameterEncryption(Invocation invocation) throws Throwable {
        ParameterHandler parameterHandler = (ParameterHandler) PluginUtils.realTarget(invocation.getTarget());

        BoundSql boundSql = (BoundSql) getFieldValue(parameterHandler, "boundSql");
        MappedStatement mappedStatement = (MappedStatement) getFieldValue(parameterHandler, "mappedStatement");

        if (!shouldProcess(mappedStatement)) {
            return invocation.proceed();
        }

        SqlCommandType sqlCommandType = mappedStatement.getSqlCommandType();
        if (sqlCommandType != SqlCommandType.INSERT && sqlCommandType != SqlCommandType.UPDATE) {
            return invocation.proceed();
        }

        Object parameterObject = boundSql.getParameterObject();
        if (parameterObject == null) {
            return invocation.proceed();
        }

        if (!metadataCache.isToggleOn()) {
            log.debug("Encryption toggle is OFF, skip encryption for mappedStatement: {}", mappedStatement.getId());
            return invocation.proceed();
        }

        processedObjects.clear();
        encryptObject(parameterObject);
        return invocation.proceed();
    }

    /**
     * 处理结果解密 (SELECT)
     */
    private Object handleResultDecryption(Invocation invocation) throws Throwable {
        ResultSetHandler resultSetHandler = (ResultSetHandler) PluginUtils.realTarget(invocation.getTarget());
        MappedStatement mappedStatement = (MappedStatement) getFieldValue(resultSetHandler, "mappedStatement");

        if (!shouldProcess(mappedStatement)) {
            return invocation.proceed();
        }

        Object result = invocation.proceed();
        if (!metadataCache.isToggleOn() || result == null) {
            return result;
        }

        processedObjects.clear();
        decryptObject(result);
        return result;
    }

    private boolean shouldProcess(MappedStatement mappedStatement) {
        if (mappedStatement == null) {
            return false;
        }
        SqlCommandType sqlCommandType = mappedStatement.getSqlCommandType();
        if (sqlCommandType != SqlCommandType.INSERT &&
                sqlCommandType != SqlCommandType.UPDATE &&
                sqlCommandType != SqlCommandType.SELECT) {
            return false;
        }
        String mapperClass = extractMapperClass(mappedStatement.getId());
        return metadataCache.isEncryptMapper(mapperClass);
    }

    private void encryptObject(Object obj) {
        if (obj == null || processedObjects.putIfAbsent(obj, Boolean.TRUE) != null) {
            return;
        }

        if (obj instanceof Collection) {
            for (Object item : (Collection<?>) obj) {
                encryptObject(item);
            }
            return;
        }

        if (obj instanceof Map) {
            for (Object value : ((Map<?, ?>) obj).values()) {
                encryptObject(value);
            }
            return;
        }

        Class<?> clazz = obj.getClass();
        List<EncryptMetadataCache.FieldMetadata> fieldMetadataList = metadataCache.getEncryptFields(clazz);
        if (CollectionUtils.isEmpty(fieldMetadataList)) {
            return;
        }

        for (EncryptMetadataCache.FieldMetadata metadata : fieldMetadataList) {
            Field field = metadata.getField();
            try {
                field.setAccessible(true);
                Object value = field.get(obj);
                if (value instanceof String) {
                    String plaintext = (String) value;
                    if (StringUtils.hasText(plaintext)) {
                        field.set(obj, SM4Util.encrypt(plaintext));
                        log.debug("Encrypted field: {}.{}", clazz.getSimpleName(), field.getName());
                    }
                }
            } catch (Exception e) {
                log.error("Failed to encrypt field {}.{}", clazz.getName(), field.getName(), e);
            }
        }
    }

    private void decryptObject(Object obj) {
        if (obj == null || processedObjects.putIfAbsent(obj, Boolean.TRUE) != null) {
            return;
        }

        if (obj instanceof Collection) {
            for (Object item : (Collection<?>) obj) {
                decryptObject(item);
            }
            return;
        }

        if (obj instanceof Map) {
            for (Object value : ((Map<?, ?>) obj).values()) {
                decryptObject(value);
            }
            return;
        }

        Class<?> clazz = obj.getClass();
        List<EncryptMetadataCache.FieldMetadata> fieldMetadataList = metadataCache.getEncryptFields(clazz);
        if (CollectionUtils.isEmpty(fieldMetadataList)) {
            return;
        }

        for (EncryptMetadataCache.FieldMetadata metadata : fieldMetadataList) {
            Field field = metadata.getField();
            try {
                field.setAccessible(true);
                Object value = field.get(obj);
                if (value instanceof String) {
                    String ciphertext = (String) value;
                    if (StringUtils.hasText(ciphertext)) {
                        field.set(obj, SM4Util.decrypt(ciphertext));
                        log.debug("Decrypted field: {}.{}", clazz.getSimpleName(), field.getName());
                    }
                }
            } catch (Exception e) {
                log.error("Failed to decrypt field {}.{}", clazz.getName(), field.getName(), e);
            }
        }
    }

    private Object getFieldValue(Object target, String fieldName) throws Exception {
        Field field = target.getClass().getDeclaredField(fieldName);
        field.setAccessible(true);
        return field.get(target);
    }

    private String extractMapperClass(String statementId) {
        if (!StringUtils.hasText(statementId)) {
            return null;
        }
        int idx = statementId.lastIndexOf('.');
        if (idx <= 0) {
            return statementId;
        }
        return statementId.substring(0, idx);
    }

    @Override
    public Object plugin(Object target) {
        return Plugin.wrap(target, this);
    }

    @Override
    public void setProperties(Properties properties) {
        // ignore
    }
}
