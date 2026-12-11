package com.demo.travel.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.demo.travel.entity.ConversationEntity;
import org.apache.ibatis.annotations.Mapper;

/**
 * 会话表数据访问接口。
 */
@Mapper
public interface ConversationMapper extends BaseMapper<ConversationEntity> {
}
