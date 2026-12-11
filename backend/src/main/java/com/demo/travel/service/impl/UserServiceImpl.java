package com.demo.travel.service.impl;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.baomidou.mybatisplus.spring.service.impl.ServiceImpl;
import com.demo.travel.entity.UserEntity;
import com.demo.travel.mapper.UserMapper;
import com.demo.travel.service.UserService;
import com.demo.travel.vo.UserVO;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;

/**
 * 用户业务实现。
 */
@Slf4j
@Service
public class UserServiceImpl extends ServiceImpl<UserMapper, UserEntity> implements UserService {

    /**
     * 创建用户，默认启用。
     *
     * @param username     用户名
     * @param passwordHash 密码哈希（哈希由认证层完成，此处只落库）
     * @param email        邮箱
     * @return 新建用户信息
     */
    @Override
    @Transactional
    public UserVO create(String username, String passwordHash, String email) {
        UserEntity entity = new UserEntity();
        entity.setUsername(username);
        entity.setPassword(passwordHash);
        entity.setEmail(email);
        entity.setEnabled(true);
        entity.setCreatedAt(LocalDateTime.now());
        save(entity);
        log.debug("user created, id={}, username={}", entity.getId(), entity.getUsername());
        return toVO(entity);
    }

    /**
     * 按用户名查询用户。
     *
     * @param username 用户名
     * @return 用户信息，不存在时返回 {@code null}
     */
    @Override
    public UserVO findByUsername(String username) {
        UserEntity entity = getOne(
                Wrappers.<UserEntity>lambdaQuery().eq(UserEntity::getUsername, username), false);
        return entity == null ? null : toVO(entity);
    }

    /**
     * 转换为视图对象，剔除密码字段。
     *
     * @param entity 用户实体
     * @return 用户视图对象
     */
    private UserVO toVO(UserEntity entity) {
        return new UserVO(entity.getId(), entity.getUsername(), entity.getEmail(),
                entity.getEnabled(), entity.getCreatedAt());
    }
}
