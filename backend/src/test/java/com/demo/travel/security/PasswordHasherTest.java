package com.demo.travel.security;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * PasswordHasher 单元测试：加盐哈希往返校验与非法输入。
 */
class PasswordHasherTest {

    /** 被测哈希工具。 */
    private final PasswordHasher hasher = new PasswordHasher();

    /**
     * 正确密码可校验通过。
     */
    @Test
    void encodeThenMatches() {
        String stored = hasher.encode("secret123");

        assertTrue(stored.startsWith("pbkdf2$"));
        assertTrue(hasher.matches("secret123", stored));
    }

    /**
     * 错误密码校验不通过。
     */
    @Test
    void wrongPasswordDoesNotMatch() {
        String stored = hasher.encode("secret123");

        assertFalse(hasher.matches("secret124", stored));
    }

    /**
     * 相同明文两次哈希结果不同（随机盐）。
     */
    @Test
    void saltsMakeHashesUnique() {
        assertNotEquals(hasher.encode("secret123"), hasher.encode("secret123"));
    }

    /**
     * 非法或缺失的存储值校验返回 false，不抛异常。
     */
    @Test
    void malformedStoredValueReturnsFalse() {
        assertFalse(hasher.matches("secret123", "plain-text"));
        assertFalse(hasher.matches("secret123", "pbkdf2$abc$xx$yy"));
        assertFalse(hasher.matches(null, hasher.encode("secret123")));
        assertFalse(hasher.matches("secret123", null));
    }
}
