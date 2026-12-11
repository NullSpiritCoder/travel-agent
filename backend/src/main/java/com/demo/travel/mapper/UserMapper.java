package com.demo.travel.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.demo.travel.entity.UserEntity;
import org.apache.ibatis.annotations.Mapper;

/**
 * 用户表数据访问接口。
 */
@Mapper
public interface UserMapper extends BaseMapper<UserEntity> {
}
