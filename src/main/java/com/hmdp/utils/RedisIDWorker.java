package com.hmdp.utils;



import jakarta.annotation.Resource;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;

@Component
public class RedisIDWorker {


    @Resource
    private StringRedisTemplate stringRedisTemplate;

    // 自定义一个起始时间戳（秒）
    private static final long BEGIN_TIMESTAMP;

    static {
        LocalDateTime beginTime = LocalDateTime.of(2025, 12, 1, 0, 0, 0);
        BEGIN_TIMESTAMP = beginTime.toEpochSecond(ZoneOffset.UTC);
    }

    private static final DateTimeFormatter DATE_FORMATTER =
            DateTimeFormatter.ofPattern("yyyy:MM:dd");

    /**
     * 生成全局唯一ID（时间戳 + 每日自增序列）
     * @param keyPrefix 业务前缀，例如 "order"
     * @return 64位 long 型ID
     */
    public long nextId(String keyPrefix) {
        // 1. 生成时间戳（相对秒数）
        long nowSecond = LocalDateTime.now().toEpochSecond(ZoneOffset.UTC);
        long timestamp = nowSecond - BEGIN_TIMESTAMP;

        // 2. 生成当天自增序列
        String today = LocalDate.now().format(DATE_FORMATTER);
        String redisKey = "icr:" + keyPrefix + ":" + today;
        Long seq = stringRedisTemplate.opsForValue().increment(redisKey);
        if (seq == null) {
            throw new IllegalStateException("生成ID失败，Redis返回null");
        }

        // 3. 拼成 64 位 ID（高 32 位时间戳，低 32 位序列号）
        return (timestamp << 32) | (seq & 0xFFFFFFFFL);
    }


}
