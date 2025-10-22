package com.example.sm4.config;

import com.example.sm4.interceptor.EncryptDecryptInterceptor;
import com.example.sm4.interceptor.TableSwitchInterceptor;
import org.apache.ibatis.session.Configuration;
import org.mybatis.spring.boot.autoconfigure.ConfigurationCustomizer;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Configuration;

/**
 * MyBatis插件配置
 */
@Configuration
public class MyBatisPluginConfig implements ConfigurationCustomizer {

    private final EncryptDecryptInterceptor encryptDecryptInterceptor;
    private final TableSwitchInterceptor tableSwitchInterceptor;

    @Autowired
    public MyBatisPluginConfig(EncryptDecryptInterceptor encryptDecryptInterceptor,
                               TableSwitchInterceptor tableSwitchInterceptor) {
        this.encryptDecryptInterceptor = encryptDecryptInterceptor;
        this.tableSwitchInterceptor = tableSwitchInterceptor;
    }

    @Override
    public void customize(Configuration configuration) {
        configuration.addInterceptor(encryptDecryptInterceptor);
        configuration.addInterceptor(tableSwitchInterceptor);
    }
}
