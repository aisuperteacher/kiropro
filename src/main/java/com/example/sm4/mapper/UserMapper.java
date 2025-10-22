package com.example.sm4.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.example.sm4.entity.User;
import org.apache.ibatis.annotations.Mapper;
import org.springframework.stereotype.Repository;

/**
 * 用户Mapper
 */
@Mapper
@Repository
public interface UserMapper extends BaseMapper<User> {

}
