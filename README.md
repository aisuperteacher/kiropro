# MyBatis SM4加密解密拦截器

基于 SpringBoot + MyBatis-Plus + TiDB 的数据库字段加密解密解决方案，使用SM4国密算法对敏感字段（身份证号、手机号）进行加密保护。

## 功能特性

### 核心功能
- ✅ 基于MyBatis拦截器实现透明加密解密
- ✅ 支持INSERT/UPDATE自动加密敏感字段
- ✅ 支持SELECT自动解密敏感字段
- ✅ 使用SM4国密算法（ECB模式）
- ✅ 支持Redis开关控制加密解密
- ✅ 开关关闭时自动切换到明文表查询
- ✅ 高性能内存缓存（Caffeine）
- ✅ 启动时预加载元数据

### 安全特性
- 🔐 SM4国密算法加密
- 🔐 支持灵活的密钥配置
- 🔐 加密字段类型标记（身份证、手机号）
- 🔐 容灾降级策略（明文表备份）

### 性能优化
- ⚡ 内存缓存加密开关状态
- ⚡ 内存缓存实体类元数据
- ⚡ 启动时预加载配置
- ⚡ 使用Caffeine高性能缓存

## 技术栈

- JDK 8
- SpringBoot 2.7.18
- MyBatis-Plus 3.5.3.1
- TiDB (MySQL 8.0.33 driver)
- Redis
- Hutool 5.8.22（SM4加密）
- BouncyCastle 1.70
- Caffeine Cache
- Maven

## 项目结构

```
src/main/java/com/example/sm4/
├── annotation/                    # 注解包
│   ├── EncryptField.java         # 字段加密注解
│   ├── EncryptTable.java         # 表加密注解
│   └── FieldTypeEnum.java        # 字段类型枚举
├── config/                        # 配置包
│   ├── EncryptionProperties.java # 加密配置属性
│   └── MyBatisPluginConfig.java  # MyBatis插件配置
├── controller/                    # 控制器包
│   ├── EncryptionController.java # 加密管理接口
│   └── UserController.java       # 用户接口（示例）
├── entity/                        # 实体类包
│   └── User.java                 # 用户实体（示例）
├── interceptor/                   # 拦截器包
│   ├── EncryptDecryptInterceptor.java # 加密解密拦截器
│   └── TableSwitchInterceptor.java    # 表切换拦截器
├── mapper/                        # Mapper包
│   └── UserMapper.java           # 用户Mapper（示例）
├── service/                       # 服务包
│   ├── EncryptMetadataCache.java # 元数据缓存服务
│   ├── UserService.java          # 用户服务接口
│   └── impl/
│       └── UserServiceImpl.java  # 用户服务实现
└── util/                          # 工具包
    └── SM4Util.java              # SM4加密工具类
```

## 快速开始

### 1. 配置数据库和Redis

修改 `application.yml`：

```yaml
spring:
  datasource:
    url: jdbc:mysql://localhost:4000/your_database
    username: root
    password: your_password
  
  redis:
    host: localhost
    port: 6379
    password: your_password
```

### 2. 配置SM4密钥和加密表

```yaml
app:
  security:
    sm4-key: "your-16-byte-key!"  # 16字节密钥，请使用强密钥
    enabled: true
    pre-load: true
    tables:
      - entity-class-name: com.example.sm4.entity.User
        mapper-class-name: com.example.sm4.mapper.UserMapper
        encrypt-table-name: t_user
        plaintext-table-name: t_user_plaintext
        encrypt-fields:
          - idCard
          - phone
```

### 3. 创建数据库表

```sql
-- 加密表（主表）
CREATE TABLE t_user (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    username VARCHAR(50) NOT NULL,
    id_card VARCHAR(200),        -- 存储加密后的身份证号（Base64编码）
    phone VARCHAR(200),           -- 存储加密后的手机号（Base64编码）
    email VARCHAR(100),
    create_time DATETIME,
    update_time DATETIME
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

-- 明文表（备份表，用于容灾降级）
CREATE TABLE t_user_plaintext (
    id BIGINT PRIMARY KEY,        -- 与主表保持一致的ID
    username VARCHAR(50) NOT NULL,
    id_card VARCHAR(18),          -- 明文身份证号
    phone VARCHAR(11),            -- 明文手机号
    email VARCHAR(100),
    create_time DATETIME,
    update_time DATETIME
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
```

### 4. 在实体类上使用注解

```java
@Data
@TableName("t_user")
@EncryptTable(plaintextTable = "t_user_plaintext")
public class User implements Serializable {
    
    @TableId(value = "id", type = IdType.AUTO)
    private Long id;
    
    private String username;
    
    @EncryptField(value = FieldTypeEnum.ID_CARD)
    private String idCard;  // 自动加密/解密
    
    @EncryptField(value = FieldTypeEnum.PHONE)
    private String phone;   // 自动加密/解密
    
    private String email;
    
    private LocalDateTime createTime;
    private LocalDateTime updateTime;
}
```

### 5. 启动应用

```bash
mvn spring-boot:run
```

## 使用说明

### 开关管理

#### 查询当前开关状态
```bash
curl http://localhost:8080/api/encryption/toggle
```

#### 开启加密（默认）
```bash
curl -X POST http://localhost:8080/api/encryption/toggle?enable=true
```

开启后：
- INSERT/UPDATE：自动加密身份证号和手机号，存入`t_user`表
- SELECT：从`t_user`表查询，自动解密身份证号和手机号

#### 关闭加密（容灾降级）
```bash
curl -X POST http://localhost:8080/api/encryption/toggle?enable=false
```

关闭后：
- INSERT/UPDATE：明文直接存入`t_user`表
- SELECT：自动切换查询`t_user_plaintext`明文表

#### 刷新开关状态（从Redis重新加载）
```bash
curl -X POST http://localhost:8080/api/encryption/toggle/refresh
```

#### 刷新元数据缓存
```bash
curl -X POST http://localhost:8080/api/encryption/metadata/refresh
```

### 业务接口示例

#### 创建用户
```bash
curl -X POST http://localhost:8080/api/user \
  -H "Content-Type: application/json" \
  -d '{
    "username": "zhangsan",
    "idCard": "110101199001011234",
    "phone": "13800138000",
    "email": "zhangsan@example.com"
  }'
```

#### 查询用户
```bash
curl http://localhost:8080/api/user/1
```

#### 更新用户
```bash
curl -X PUT http://localhost:8080/api/user/1 \
  -H "Content-Type: application/json" \
  -d '{
    "username": "zhangsan",
    "idCard": "110101199001019999",
    "phone": "13900139000",
    "email": "zhangsan@example.com"
  }'
```

## 工作原理

### 加密流程（开关开启）

```
INSERT/UPDATE请求
    ↓
EncryptDecryptInterceptor拦截
    ↓
检测到INSERT/UPDATE操作
    ↓
检查开关状态（开启）
    ↓
获取实体类加密字段元数据
    ↓
对标记@EncryptField的字段进行SM4加密
    ↓
Base64编码加密结果
    ↓
写入数据库t_user表
```

### 解密流程（开关开启）

```
SELECT请求
    ↓
执行SQL查询t_user表
    ↓
EncryptDecryptInterceptor拦截结果
    ↓
检测到SELECT操作
    ↓
检查开关状态（开启）
    ↓
获取实体类加密字段元数据
    ↓
对标记@EncryptField的字段进行Base64解码
    ↓
SM4解密
    ↓
返回明文数据
```

### 容灾降级流程（开关关闭）

```
SELECT请求
    ↓
TableSwitchInterceptor拦截SQL
    ↓
检查开关状态（关闭）
    ↓
替换SQL中的表名：t_user → t_user_plaintext
    ↓
执行修改后的SQL
    ↓
查询明文表t_user_plaintext
    ↓
返回明文数据（无需解密）
```

```
INSERT/UPDATE请求
    ↓
EncryptDecryptInterceptor拦截
    ↓
检查开关状态（关闭）
    ↓
跳过加密，直接使用明文
    ↓
写入数据库t_user表
```

## 性能优化

### 1. 内存缓存
- 使用`AtomicBoolean`缓存开关状态，避免频繁访问Redis
- 使用`ConcurrentHashMap`缓存实体类元数据
- 使用Caffeine缓存表映射关系

### 2. 预加载
- 启动时预加载所有配置的实体类和Mapper
- 预加载加密字段元数据
- 预加载表映射关系

### 3. 反射优化
- 启动时一次性反射获取字段信息
- 运行时直接从缓存获取，避免重复反射

## 安全建议

### 1. 密钥管理
- ❌ 不要将密钥硬编码在代码中
- ✅ 使用环境变量或配置中心管理密钥
- ✅ 定期更换密钥
- ✅ 密钥长度至少16字节

### 2. 加密字段长度
- 加密后的数据会比原始数据长（Base64编码）
- 建议数据库字段长度设置为原始数据的2-3倍
- 身份证号(18字节) → 加密后约48字节 → 建议字段长度200
- 手机号(11字节) → 加密后约32字节 → 建议字段长度200

### 3. 数据迁移
上线前的数据加密迁移：

```sql
-- 步骤1: 备份原始数据到明文表
INSERT INTO t_user_plaintext 
SELECT * FROM t_user;

-- 步骤2: 使用应用程序批量加密更新t_user表
-- 建议使用批处理脚本，避免一次性处理大量数据
```

### 4. 容灾演练
- 定期测试开关切换功能
- 确保明文表数据与主表同步
- 监控两张表的数据一致性

## 扩展配置

### 添加新的加密实体

1. 在实体类上添加注解：

```java
@EncryptTable(plaintextTable = "t_order_plaintext")
public class Order {
    @EncryptField(value = FieldTypeEnum.PHONE)
    private String contactPhone;
}
```

2. 在`application.yml`中添加配置：

```yaml
app:
  security:
    tables:
      - entity-class-name: com.example.sm4.entity.Order
        mapper-class-name: com.example.sm4.mapper.OrderMapper
        encrypt-table-name: t_order
        plaintext-table-name: t_order_plaintext
        encrypt-fields:
          - contactPhone
```

3. 刷新元数据缓存：

```bash
curl -X POST http://localhost:8080/api/encryption/metadata/refresh
```

## 监控和日志

### 日志级别配置

```yaml
logging:
  level:
    com.example.sm4.interceptor: DEBUG  # 拦截器详细日志
    com.example.sm4.service: DEBUG      # 服务层日志
```

### 关键日志

- `Encrypted field`: 字段加密成功
- `Decrypted field`: 字段解密成功
- `Table switched for SELECT`: SELECT语句表切换成功
- `Encryption toggle is now`: 开关状态变更

## 常见问题

### Q1: 加密后查询不到数据？
A: 检查是否对查询条件中的加密字段进行了加密。建议使用主键或非加密字段作为查询条件。

### Q2: 开关切换后数据显示异常？
A: 确保明文表与加密表的数据同步。可以先测试小范围数据。

### Q3: 性能影响如何？
A: 
- 加密解密操作在纳秒级别
- 主要性能影响来自网络IO和数据库IO
- 建议配置数据库连接池和Redis连接池
- 预加载和内存缓存大幅减少性能开销

### Q4: 如何支持更多字段类型？
A: 扩展`FieldTypeEnum`枚举，添加新的字段类型标识。

## 测试

项目包含完整的REST API用于测试：

1. 启动应用
2. 开启加密开关
3. 创建用户（数据自动加密）
4. 查询用户（数据自动解密）
5. 关闭加密开关
6. 再次查询用户（自动从明文表查询）

## License

MIT License

## 联系方式

如有问题或建议，请提交Issue或Pull Request。
