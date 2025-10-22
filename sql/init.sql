-- ====================================
-- SM4加密数据库初始化脚本
-- ====================================

-- 创建数据库
CREATE DATABASE IF NOT EXISTS sm4_encrypt_db DEFAULT CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci;

USE sm4_encrypt_db;

-- ====================================
-- 1. 加密表（主表）
-- ====================================
CREATE TABLE IF NOT EXISTS t_user (
    id BIGINT PRIMARY KEY AUTO_INCREMENT COMMENT '主键ID',
    username VARCHAR(50) NOT NULL COMMENT '用户名',
    id_card VARCHAR(200) COMMENT '身份证号（加密存储，Base64编码）',
    phone VARCHAR(200) COMMENT '手机号（加密存储，Base64编码）',
    email VARCHAR(100) COMMENT '邮箱',
    create_time DATETIME COMMENT '创建时间',
    update_time DATETIME COMMENT '更新时间',
    INDEX idx_username (username),
    INDEX idx_create_time (create_time)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='用户表（加密表）';

-- ====================================
-- 2. 明文表（备份表，用于容灾降级）
-- ====================================
CREATE TABLE IF NOT EXISTS t_user_plaintext (
    id BIGINT PRIMARY KEY COMMENT '主键ID（与主表一致）',
    username VARCHAR(50) NOT NULL COMMENT '用户名',
    id_card VARCHAR(18) COMMENT '身份证号（明文）',
    phone VARCHAR(11) COMMENT '手机号（明文）',
    email VARCHAR(100) COMMENT '邮箱',
    create_time DATETIME COMMENT '创建时间',
    update_time DATETIME COMMENT '更新时间',
    INDEX idx_username (username),
    INDEX idx_id_card (id_card),
    INDEX idx_phone (phone),
    INDEX idx_create_time (create_time)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='用户表（明文备份表）';

-- ====================================
-- 3. 插入测试数据（明文）
-- ====================================
INSERT INTO t_user_plaintext (id, username, id_card, phone, email, create_time, update_time) VALUES
(1, 'zhangsan', '110101199001011234', '13800138000', 'zhangsan@example.com', NOW(), NOW()),
(2, 'lisi', '110101199002022345', '13900139000', 'lisi@example.com', NOW(), NOW()),
(3, 'wangwu', '110101199003033456', '13700137000', 'wangwu@example.com', NOW(), NOW());

-- ====================================
-- 4. 数据迁移说明
-- ====================================
-- 上线前需要执行的数据加密迁移步骤：
-- 
-- 步骤1: 备份原始数据到明文表
-- INSERT INTO t_user_plaintext SELECT * FROM t_user;
--
-- 步骤2: 启动应用，开启加密开关
-- curl -X POST http://localhost:8080/api/encryption/toggle?enable=true
--
-- 步骤3: 使用应用程序接口批量读取和更新数据，完成加密
-- 建议分批处理，每批1000条记录，避免长时间锁表
--
-- 步骤4: 验证数据一致性
-- 比对t_user和t_user_plaintext的记录数
-- SELECT COUNT(*) FROM t_user;
-- SELECT COUNT(*) FROM t_user_plaintext;
--
-- 步骤5: 生产环境监控
-- 监控加密开关状态
-- 监控两张表的数据一致性
-- 定期演练开关切换流程

-- ====================================
-- 5. Redis开关初始化
-- ====================================
-- 在Redis中设置开关（使用redis-cli）:
-- SET sm4:encrypt:toggle true
-- 
-- 查询开关状态:
-- GET sm4:encrypt:toggle

-- ====================================
-- 6. 索引优化建议
-- ====================================
-- 注意：加密字段不适合建立索引，因为密文无法进行范围查询和模糊匹配
-- 建议：
-- 1. 主要查询条件使用主键ID或非加密字段
-- 2. 如需根据手机号、身份证号查询，考虑以下方案：
--    a) 使用哈希索引（存储字段的哈希值）
--    b) 使用令牌化（Token）方案
--    c) 在明文表建立索引，开关关闭时使用

-- ====================================
-- 7. 查询示例
-- ====================================
-- 主表查询（加密数据）:
-- SELECT * FROM t_user WHERE id = 1;
-- 
-- 明文表查询（容灾降级）:
-- SELECT * FROM t_user_plaintext WHERE phone = '13800138000';

-- ====================================
-- 8. 数据清理
-- ====================================
-- 清空测试数据:
-- TRUNCATE TABLE t_user;
-- TRUNCATE TABLE t_user_plaintext;
--
-- 删除表:
-- DROP TABLE IF EXISTS t_user;
-- DROP TABLE IF EXISTS t_user_plaintext;
