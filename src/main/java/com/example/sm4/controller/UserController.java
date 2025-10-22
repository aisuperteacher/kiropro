package com.example.sm4.controller;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.example.sm4.entity.User;
import com.example.sm4.service.UserService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDateTime;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 用户控制器 - 用于测试加密解密功能
 */
@Slf4j
@RestController
@RequestMapping("/api/user")
public class UserController {

    @Autowired
    private UserService userService;

    /**
     * 创建用户
     */
    @PostMapping
    public Map<String, Object> createUser(@RequestBody User user) {
        Map<String, Object> result = new HashMap<>();
        try {
            user.setCreateTime(LocalDateTime.now());
            user.setUpdateTime(LocalDateTime.now());
            boolean success = userService.save(user);
            result.put("success", success);
            result.put("message", success ? "User created successfully" : "Failed to create user");
            result.put("data", user);
        } catch (Exception e) {
            log.error("Failed to create user", e);
            result.put("success", false);
            result.put("message", "Failed to create user: " + e.getMessage());
        }
        return result;
    }

    /**
     * 更新用户
     */
    @PutMapping("/{id}")
    public Map<String, Object> updateUser(@PathVariable Long id, @RequestBody User user) {
        Map<String, Object> result = new HashMap<>();
        try {
            user.setId(id);
            user.setUpdateTime(LocalDateTime.now());
            boolean success = userService.updateById(user);
            result.put("success", success);
            result.put("message", success ? "User updated successfully" : "Failed to update user");
            result.put("data", user);
        } catch (Exception e) {
            log.error("Failed to update user", e);
            result.put("success", false);
            result.put("message", "Failed to update user: " + e.getMessage());
        }
        return result;
    }

    /**
     * 查询用户
     */
    @GetMapping("/{id}")
    public Map<String, Object> getUser(@PathVariable Long id) {
        Map<String, Object> result = new HashMap<>();
        try {
            User user = userService.getById(id);
            result.put("success", true);
            result.put("data", user);
        } catch (Exception e) {
            log.error("Failed to get user", e);
            result.put("success", false);
            result.put("message", "Failed to get user: " + e.getMessage());
        }
        return result;
    }

    /**
     * 查询所有用户
     */
    @GetMapping
    public Map<String, Object> listUsers() {
        Map<String, Object> result = new HashMap<>();
        try {
            List<User> users = userService.list();
            result.put("success", true);
            result.put("data", users);
            result.put("count", users.size());
        } catch (Exception e) {
            log.error("Failed to list users", e);
            result.put("success", false);
            result.put("message", "Failed to list users: " + e.getMessage());
        }
        return result;
    }

    /**
     * 根据手机号查询用户
     */
    @GetMapping("/phone/{phone}")
    public Map<String, Object> getUserByPhone(@PathVariable String phone) {
        Map<String, Object> result = new HashMap<>();
        try {
            QueryWrapper<User> queryWrapper = new QueryWrapper<>();
            queryWrapper.eq("phone", phone);
            User user = userService.getOne(queryWrapper);
            result.put("success", true);
            result.put("data", user);
        } catch (Exception e) {
            log.error("Failed to get user by phone", e);
            result.put("success", false);
            result.put("message", "Failed to get user by phone: " + e.getMessage());
        }
        return result;
    }

    /**
     * 删除用户
     */
    @DeleteMapping("/{id}")
    public Map<String, Object> deleteUser(@PathVariable Long id) {
        Map<String, Object> result = new HashMap<>();
        try {
            boolean success = userService.removeById(id);
            result.put("success", success);
            result.put("message", success ? "User deleted successfully" : "Failed to delete user");
        } catch (Exception e) {
            log.error("Failed to delete user", e);
            result.put("success", false);
            result.put("message", "Failed to delete user: " + e.getMessage());
        }
        return result;
    }
}
