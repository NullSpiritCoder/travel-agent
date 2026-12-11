package com.demo.travel.security;

import org.springframework.stereotype.Component;

import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.PBEKeySpec;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.security.spec.InvalidKeySpecException;
import java.util.Base64;

/**
 * 密码哈希工具：PBKDF2-HmacSHA256 加盐哈希，存储格式 pbkdf2$迭代次数$盐(Base64)$哈希(Base64)。
 */
@Component
public class PasswordHasher {

    /** 哈希算法。 */
    private static final String ALGORITHM = "PBKDF2WithHmacSHA256";

    /** 迭代次数。 */
    private static final int ITERATIONS = 120_000;

    /** 盐字节数。 */
    private static final int SALT_BYTES = 16;

    /** 派生密钥位数。 */
    private static final int KEY_BITS = 256;

    /** 存储格式前缀。 */
    private static final String PREFIX = "pbkdf2";

    /** 盐分隔符（正则转义）。 */
    private static final String SEPARATOR = "\\$";

    /** 存储分隔符。 */
    private static final String SEPARATOR_RAW = "$";

    /**
     * 生成加盐哈希。
     *
     * @param rawPassword 明文密码
     * @return 可直接落库的哈希串
     */
    public String encode(String rawPassword) {
        byte[] salt = new byte[SALT_BYTES];
        new SecureRandom().nextBytes(salt);
        byte[] hash = pbkdf2(rawPassword, salt, ITERATIONS);
        return PREFIX + SEPARATOR_RAW + ITERATIONS + SEPARATOR_RAW
                + Base64.getEncoder().encodeToString(salt) + SEPARATOR_RAW
                + Base64.getEncoder().encodeToString(hash);
    }

    /**
     * 校验明文密码与存储哈希是否匹配。
     *
     * @param rawPassword 明文密码
     * @param stored      落库的哈希串
     * @return 匹配返回 true；格式非法或不匹配返回 false
     */
    public boolean matches(String rawPassword, String stored) {
        if (rawPassword == null || stored == null) {
            return false;
        }
        String[] parts = stored.split(SEPARATOR);
        if (parts.length != 4 || !PREFIX.equals(parts[0])) {
            return false;
        }
        try {
            int iterations = Integer.parseInt(parts[1]);
            byte[] salt = Base64.getDecoder().decode(parts[2]);
            byte[] expected = Base64.getDecoder().decode(parts[3]);
            return MessageDigest.isEqual(expected, pbkdf2(rawPassword, salt, iterations));
        } catch (IllegalArgumentException e) {
            return false;
        }
    }

    /**
     * PBKDF2 派生密钥。
     *
     * @param rawPassword 明文密码
     * @param salt        盐
     * @param iterations  迭代次数
     * @return 派生密钥字节
     */
    private byte[] pbkdf2(String rawPassword, byte[] salt, int iterations) {
        PBEKeySpec spec = new PBEKeySpec(rawPassword.toCharArray(), salt, iterations, KEY_BITS);
        try {
            return SecretKeyFactory.getInstance(ALGORITHM).generateSecret(spec).getEncoded();
        } catch (NoSuchAlgorithmException | InvalidKeySpecException e) {
            throw new IllegalStateException("PBKDF2 计算失败", e);
        } finally {
            spec.clearPassword();
        }
    }
}
