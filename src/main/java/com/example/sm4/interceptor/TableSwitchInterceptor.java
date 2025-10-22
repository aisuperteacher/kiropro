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
 * 表切换拦截器：当开关关闭时，将 SELECT 语句中的表名切换为明文表。
 * <p>
 * 本拦截器拦截 StatementHandler#prepare 方法，在 SQL 实际发送给数据库前对其内容进行替换，
 * 从而根据配置的"加密表-明文表"映射关系来动态切换查询目标表。
 * 这样可以在不更改业务代码的前提下，通过运行时开关决定读取加密表还是明文表。
 * </p>
 */
@Slf4j
@Component
@Intercepts({
        @Signature(type = StatementHandler.class, method = "prepare", args = {Connection.class, Integer.class})
})
public class TableSwitchInterceptor implements Interceptor {

    @Autowired
    private EncryptMetadataCache metadataCache;

    /**
     * 拦截 StatementHandler#prepare 方法，在 SQL 执行前动态替换表名。
     */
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

        // 仅当开关关闭时才进行表切换；开关开启时则查询加密表，无需切换。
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

    /**
     * 遍历配置的加密表-明文表映射关系，逐个替换 SQL 中出现的表名。
     */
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
            // 先做大小写不敏感的快速检查，避免无谓的正则替换。
            if (!containsIgnoreCase(modifiedSql, encryptTable)) {
                continue;
            }
            modifiedSql = replaceSingleTable(modifiedSql, encryptTable, plainTable);
        }
        return modifiedSql;
    }

    /**
     * 对单个表名进行 SQL 级替换。为了避免误替换列名或别名，使用正则匹配确保替换的是真正的表名上下文。
     */
    private String replaceSingleTable(String sql, String encryptTable, String plainTable) {
        String tablePattern = escapeRegex(encryptTable);
        String replacement = plainTable;

        // FROM / JOIN 关键字后的表名。
        // (?i) 表示忽略大小写，(?=\\s|,|$) 表示后面是空格、逗号或行尾，避免误匹配到列名。
        sql = replaceWithPattern(sql,
                "(?i)(from|join)(\\s+)`?" + tablePattern + "`?(?=\\s|,|$)",
                replacement,
                true);

        // 多表查询中的逗号或括号场景，例如 FROM (table1, table2) 或 FROM table1, table2。
        sql = replaceWithPattern(sql,
                "(?i)(,|\\()(\\s*)`?" + tablePattern + "`?(?=\\s|,|\\))",
                replacement,
                false);

        return sql;
    }

    /**
     * 根据正则表达式替换 SQL 中的表名，同时保留原有的空格和前缀关键字。
     *
     * @param sql                  原始 SQL
     * @param regex                匹配表名的正则
     * @param replacementTable     要替换成的表名
     * @param ensureTrailingSpace  是否在替换时确保表名后面有空格（FROM / JOIN 时需要）
     */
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

    /**
     * 转义正则表达式特殊字符，防止表名中包含的特殊符号被误当作正则元字符。
     */
    private String escapeRegex(String input) {
        return input.replaceAll("([\\\\^$.|?*+()\\[\\]{}])", "\\\\$1");
    }

    /**
     * 大小写不敏感的快速字符串包含判断。
     */
    private boolean containsIgnoreCase(String text, String search) {
        return text.toLowerCase().contains(search.toLowerCase());
    }

    /**
     * 从 statementId 中提取 Mapper 类名，格式一般为 "xxxMapper.method"，需要去掉方法名部分进行匹配。
     */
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
