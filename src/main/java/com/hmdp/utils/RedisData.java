package com.hmdp.utils;

import lombok.Data;

import java.time.LocalDateTime;

/**
 * 采用逻辑过期方案解决缓存击穿问题专门设置的实体类
 */
@Data
public class RedisData {
    private LocalDateTime expireTime;
    private Object data;
}
