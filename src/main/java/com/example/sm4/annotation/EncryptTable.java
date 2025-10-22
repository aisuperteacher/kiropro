package com.example.sm4.annotation;

import java.lang.annotation.*;

/**
 * 表加密注解 - 标记需要加密的实体类
 * 用于标识该实体类对应的表需要进行字段加密
 */
@Target(ElementType.TYPE)
@Retention(RetentionPolicy.RUNTIME)
@Documented
public @interface EncryptTable {
    
    /**
     * 表名（可选，默认使用实体类名对应的表名）
     */
    String value() default "";
    
    /**
     * 明文表名（当加密开关关闭时，SELECT查询此表）
     */
    String plaintextTable() default "";
}
