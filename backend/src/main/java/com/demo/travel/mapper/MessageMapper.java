package com.demo.travel.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.demo.travel.entity.MessageEntity;
import org.apache.ibatis.annotations.Mapper;

/**
 * 消息表数据访问接口。
 */
@Mapper
public interface MessageMapper extends BaseMapper<MessageEntity> {
}
