package com.example.sm4.interceptor;

import com.baomidou.mybatisplus.core.toolkit.PluginUtils;
import com.example.sm4.service.EncryptMetadataCache;
import lombok.extern.slf4j.Slf4j;
import org.apache.ibatis.executor.statement.StatementHandler;
import org.apache.ibatis.mapping.BoundSql;
import org.apache.ibatis.mapping.MappedStatement;
import org.apache.ibatis.mapping.SqlCommandType;
import org.apache.ibatis.plugin.*;
import org.apache.ibatis.reflection.MetaObject;
import org.apache.ibatis.reflection.SystemMetaObject;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

import java.sql.Connection;
import java.util.Map;
import java.util.Properties;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 表切换拦截器：当开关关闭时，将SELECT语句中的表名切换为明文表
 */
@Slf4j
@Component
@Intercepts({
        @Signature(type = StatementHandler.class, method = "prepare", args = {Connection.class, Integer.class})
})
public class TableSwitchInterceptor implements Interceptor {

    @Autowired
    private EncryptMetadataCache metadataCache;

    @Override
    public Object intercept(Invocation invocation) throws Throwable {
        StatementHandler statementHandler = (StatementHandler) PluginUtils.realTarget(invocation.getTarget());
        MetaObject metaObject = SystemMetaObject.forObject(statementHandler);

        MappedStatement mappedStatement = (MappedStatement) metaObject.getValue("delegate.mappedStatement");
        if (mappedStatement == null || mappedStatement.getSqlCommandType() != SqlCommandType.SELECT) {
            return invocation.proceed();
        }

        String mapperClass = extractMapperClass(mappedStatement.getId());
        if (!metadataCache.isEncryptMapper(mapperClass)) {
            return invocation.proceed();
        }

        if (metadataCache.isToggleOn()) {
            return invocation.proceed();
        }

        BoundSql boundSql = (BoundSql) metaObject.getValue("delegate.boundSql");
        String originalSql = boundSql.getSql();
        String modifiedSql = replaceTableNames(originalSql);

        if (!originalSql.equals(modifiedSql)) {
            metaObject.setValue("delegate.boundSql.sql", modifiedSql);
            log.debug("Table switched for mapper [{}]. Original SQL: [{}], Modified SQL: [{}]",
                    mapperClass, originalSql, modifiedSql);
        }

        return invocation.proceed();
    }

    private String replaceTableNames(String sql) {
        if (!StringUtils.hasText(sql)) {
            return sql;
        }
        Map<String, String> tableMap = metadataCache.getEncryptPlainTableMap();
        if (tableMap == null || tableMap.isEmpty()) {
            return sql;
        }

        String modifiedSql = sql;
        for (Map.Entry<String, String> entry : tableMap.entrySet()) {
            String encryptTable = entry.getKey();
            String plainTable = entry.getValue();
            if (!StringUtils.hasText(encryptTable) || !StringUtils.hasText(plainTable)) {
                continue;
            }
            if (!containsIgnoreCase(modifiedSql, encryptTable)) {
                continue;
            }
            modifiedSql = replaceSingleTable(modifiedSql, encryptTable, plainTable);
        }
        return modifiedSql;
    }

    private String replaceSingleTable(String sql, String encryptTable, String plainTable) {
        String tablePattern = escapeRegex(encryptTable);
        String replacement = plainTable;

        // FROM / JOIN 关键字
        sql = replaceWithPattern(sql,
                "(?i)(from|join)(\\s+)`?" + tablePattern + "`?(?=\\s|,|$)",
                replacement,
                true);

        // 多表查询中的逗号或括号
        sql = replaceWithPattern(sql,
                "(?i)(,|\\()(\\s*)`?" + tablePattern + "`?(?=\\s|,|\\))",
                replacement,
                false);

        return sql;
    }

    private String replaceWithPattern(String sql, String regex, String replacementTable, boolean ensureTrailingSpace) {
        Pattern pattern = Pattern.compile(regex);
        Matcher matcher = pattern.matcher(sql);
        StringBuffer sb = new StringBuffer();
        boolean modified = false;

        while (matcher.find()) {
            String prefix = matcher.group(1);
            String spaces = matcher.groupCount() >= 2 ? matcher.group(2) : " ";
            if (!StringUtils.hasText(spaces)) {
                spaces = ensureTrailingSpace ? " " : "";
            }
            String replacement = prefix + spaces + replacementTable;
            matcher.appendReplacement(sb, Matcher.quoteReplacement(replacement));
            modified = true;
        }
        if (modified) {
            matcher.appendTail(sb);
            return sb.toString();
        }
        return sql;
    }

    private String escapeRegex(String input) {
        return input.replaceAll("([\\\\^$.|?*+()\\[\\]{}])", "\\\\$1");
    }

    private boolean containsIgnoreCase(String text, String search) {
        return text.toLowerCase().contains(search.toLowerCase());
    }

    private String extractMapperClass(String statementId) {
        if (!StringUtils.hasText(statementId)) {
            return null;
        }
        int idx = statementId.lastIndexOf('.')
                ;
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
