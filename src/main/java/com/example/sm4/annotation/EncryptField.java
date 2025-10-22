package com.example.sm4.annotation;

import java.lang.annotation.*;

/**
 * 字段加密注解 - 标记需要加密的字段
 * 用于实体类字段上，标识该字段需要进行SM4加密
 */
@Target(ElementType.FIELD)
@Retention(RetentionPolicy.RUNTIME)
@Documented
public @interface EncryptField {
    
    /**
     * 字段类型
     */
    FieldTypeEnum value() default FieldTypeEnum.OTHER;
    
    /**
     * 明文表字段名（如果与加密表字段名不同时指定）
     */
    String plaintextColumn() default "";
}
