package com.example.sm4.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import com.example.sm4.annotation.EncryptField;
import com.example.sm4.annotation.EncryptTable;
import com.example.sm4.annotation.FieldTypeEnum;
import lombok.Data;

import java.io.Serializable;
import java.time.LocalDateTime;

/**
 * 用户实体类 - 示例
 * 演示如何使用加密注解
 */
@Data
@TableName("t_user")
@EncryptTable(plaintextTable = "t_user_plaintext")
public class User implements Serializable {

    private static final long serialVersionUID = 1L;

    @TableId(value = "id", type = IdType.AUTO)
    private Long id;

    /**
     * 用户名
     */
    private String username;

    /**
     * 身份证号 - 需要加密
     */
    @EncryptField(value = FieldTypeEnum.ID_CARD)
    private String idCard;

    /**
     * 手机号 - 需要加密
     */
    @EncryptField(value = FieldTypeEnum.PHONE)
    private String phone;

    /**
     * 邮箱
     */
    private String email;

    /**
     * 创建时间
     */
    private LocalDateTime createTime;

    /**
     * 更新时间
     */
    private LocalDateTime updateTime;
}
