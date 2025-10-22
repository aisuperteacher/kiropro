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
 * MyBatis 拦截器 - 处理 SM4 加密解密：
 * <ul>
 *     <li>INSERT/UPDATE 时对配置的字段进行加密；</li>
 *     <li>SELECT 时对配置的字段进行解密；</li>
 *     <li>能够识别哪些 Mapper 需要加解密，并根据 Redis 中的开关动态控制行为。</li>
 * </ul>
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

    /**
     * 记录一次拦截流程中已经处理过的对象，避免循环引用或集合中重复对象导致的重复加解密。
     * <p>
     * MyBatis 拦截器通常是 Spring 容器中的单例 Bean，会被多个线程同时复用，因此这里必须使用线程安全的容器。
     * {@link ConcurrentMap} 提供了原子性的 {@link ConcurrentMap#putIfAbsent(Object, Object)} 等操作，能够保证并发线程之间互不干扰。
     * 如果改为普通的 {@link java.util.HashMap}，在高并发场景下会发生数据竞争，甚至抛出 {@link java.util.ConcurrentModificationException}。
     * 此外，字段类型声明为 {@code ConcurrentMap} 可以在编译期保证我们能够调用并发容器特有的原子方法；
     * 如果仅声明为 {@code Map<Object, Boolean>}，就无法直接调用 {@code putIfAbsent}，也就失去了并发安全措施。
     * </p>
     */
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
     * 处理参数加密 (INSERT / UPDATE)。
     * <p>ParameterHandler#setParameters 在 SQL 执行前被调用，我们可以在此处遍历参数对象并替换为密文。</p>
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

        // 每一次 SQL 调用都会重新清空状态，防止前一次调用的缓存污染本次处理。
        processedObjects.clear();
        encryptObject(parameterObject);
        return invocation.proceed();
    }

    /**
     * 处理结果解密 (SELECT)。ResultSetHandler#handleResultSets 在查询结果映射成对象后触发，我们可以在此阶段将密文转成明文。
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

    /**
     * 判断当前 MappedStatement 是否需要执行加解密逻辑：
     * <ul>
     *     <li>只处理 INSERT/UPDATE/SELECT；</li>
     *     <li>只处理在配置中声明为需要加密的 Mapper。</li>
     * </ul>
     */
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

    /**
     * 递归遍历入参对象，对字符串字段执行 SM4 加密。对象、集合、Map 均支持深度遍历。
     */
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

    /**
     * 递归遍历查询结果对象，对字符串字段执行 SM4 解密。
     */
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

    /**
     * 通过反射读取目标对象的私有字段，MyBatis 内部对象并未暴露对应的访问器，只能借助反射提取。
     */
    private Object getFieldValue(Object target, String fieldName) throws Exception {
        Field field = target.getClass().getDeclaredField(fieldName);
        field.setAccessible(true);
        return field.get(target);
    }

    /**
     * 从 statementId 中提取 Mapper 类名，格式一般为 "xxxMapper.method"，需要去掉方法名部分进行匹配。
     */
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
