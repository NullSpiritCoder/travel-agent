package com.demo.travel.service;

import com.baomidou.mybatisplus.spring.service.IService;
import com.demo.travel.entity.UserEntity;
import com.demo.travel.vo.UserVO;

/**
 * 用户业务接口。
 */
public interface UserService extends IService<UserEntity> {

    /**
     * 创建用户。
     *
     * @param username     用户名
     * @param passwordHash 密码哈希（哈希由认证层完成，此处只落库）
     * @param email        邮箱
     * @return 新建用户信息
     */
    UserVO create(String username, String passwordHash, String email);

    /**
     * 按用户名查询用户。
     *
     * @param username 用户名
     * @return 用户信息，不存在时返回 {@code null}
     */
    UserVO findByUsername(String username);
}
