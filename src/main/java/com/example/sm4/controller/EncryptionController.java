package com.example.sm4.controller;

import com.example.sm4.service.EncryptMetadataCache;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.bind.annotation.*;

import java.util.HashMap;
import java.util.Map;

/**
 * 加密管理控制器
 * 用于运行时管理加密开关和元数据
 */
@Slf4j
@RestController
@RequestMapping("/api/encryption")
public class EncryptionController {

    @Autowired
    private EncryptMetadataCache metadataCache;

    /**
     * 获取当前加密开关状态
     */
    @GetMapping("/toggle")
    public Map<String, Object> getToggle() {
        Map<String, Object> result = new HashMap<>();
        result.put("success", true);
        result.put("toggleOn", metadataCache.isToggleOn());
        return result;
    }

    /**
     * 更新加密开关状态
     */
    @PostMapping("/toggle")
    public Map<String, Object> updateToggle(@RequestParam boolean enable) {
        Map<String, Object> result = new HashMap<>();
        try {
            metadataCache.updateToggle(enable);
            result.put("success", true);
            result.put("message", "Toggle updated successfully");
            result.put("toggleOn", enable);
        } catch (Exception e) {
            log.error("Failed to update toggle", e);
            result.put("success", false);
            result.put("message", "Failed to update toggle: " + e.getMessage());
        }
        return result;
    }

    /**
     * 刷新加密开关状态（从Redis重新加载）
     */
    @PostMapping("/toggle/refresh")
    public Map<String, Object> refreshToggle() {
        Map<String, Object> result = new HashMap<>();
        try {
            metadataCache.refreshToggle();
            result.put("success", true);
            result.put("message", "Toggle refreshed successfully");
            result.put("toggleOn", metadataCache.isToggleOn());
        } catch (Exception e) {
            log.error("Failed to refresh toggle", e);
            result.put("success", false);
            result.put("message", "Failed to refresh toggle: " + e.getMessage());
        }
        return result;
    }

    /**
     * 刷新元数据缓存
     */
    @PostMapping("/metadata/refresh")
    public Map<String, Object> refreshMetadata() {
        Map<String, Object> result = new HashMap<>();
        try {
            metadataCache.refresh();
            result.put("success", true);
            result.put("message", "Metadata refreshed successfully");
        } catch (Exception e) {
            log.error("Failed to refresh metadata", e);
            result.put("success", false);
            result.put("message", "Failed to refresh metadata: " + e.getMessage());
        }
        return result;
    }

    /**
     * 获取加密元数据信息
     */
    @GetMapping("/metadata")
    public Map<String, Object> getMetadata() {
        Map<String, Object> result = new HashMap<>();
        result.put("success", true);
        result.put("encryptEntityCount", metadataCache.getEncryptFieldCache().size());
        result.put("encryptMapperCount", metadataCache.getEncryptMapperClassNames().size());
        result.put("tableMetadataCount", metadataCache.getTableMetadataCache().size());
        result.put("toggleOn", metadataCache.isToggleOn());
        return result;
    }
}
