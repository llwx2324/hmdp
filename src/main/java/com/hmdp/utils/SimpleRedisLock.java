package com.hmdp.utils;


import cn.hutool.core.lang.UUID;
import org.springframework.core.io.ClassPathResource;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;

import java.util.Collections;
import java.util.concurrent.TimeUnit;

/**
 * 简单的分布式锁实现
 */
public class SimpleRedisLock implements ILock{

    // 锁的名称
    private String name;
    private StringRedisTemplate stringRedisTemplate;
    // 锁的前缀
    private static final String KEY_PREFIX = "lock:";
    // 锁的标识前缀，用于防止误删别人的锁
    private static final String ID_PREFIX = UUID.randomUUID() + "-";

    public SimpleRedisLock(String name, StringRedisTemplate stringRedisTemplate) {
        this.name = name;
        this.stringRedisTemplate = stringRedisTemplate;
    }


    // 1. 最简单版
//    /**
//     * 尝试获取锁
//     * @param timeoutSec 锁的过期时间，单位：秒
//     * @return 是否获取成功
//     */
//    @Override
//    public boolean tryLock(long timeoutSec) {
//        Boolean success = stringRedisTemplate.opsForValue().
//                setIfAbsent(KEY_PREFIX + name, Thread.currentThread().getName(), timeoutSec, TimeUnit.SECONDS);
//
//        return Boolean.TRUE.equals(success);
//    }
//
//    /**
//     * 释放锁
//     */
//    @Override
//    public void unlock() {
//        stringRedisTemplate.delete(KEY_PREFIX + name);
//    }


    // 2. 防止误删别人的锁 版
//    /**
//     * 尝试获取锁
//     * @param timeoutSec 锁的过期时间，单位：秒
//     * @return 是否获取成功
//     */
//    @Override
//    public boolean tryLock(long timeoutSec) {
//        String lockValue = ID_PREFIX + Thread.currentThread().getId();
//        Boolean success = stringRedisTemplate.opsForValue().
//                setIfAbsent(KEY_PREFIX + name, lockValue, timeoutSec, TimeUnit.SECONDS);
//
//        return Boolean.TRUE.equals(success);
//    }
//
//    /**
//     * 释放锁
//     */
//    @Override
//    public void unlock() {
//        // 获取当前的锁的标识
//        String lockValue = stringRedisTemplate.opsForValue().get(KEY_PREFIX + name);
//        // 获取自己的锁的标识
//        String currentLockValue = ID_PREFIX + Thread.currentThread().getId();
//        // 判断是否相等
//        if (currentLockValue.equals(lockValue)) {
//            // 相等则删除锁
//            stringRedisTemplate.delete(KEY_PREFIX + name);
//        }
//
//    }


    // 3. 使用Lua脚本保证释放锁时的原子性 版

    // 释放锁的Lua脚本
    private static final DefaultRedisScript<Long> redisScript = new DefaultRedisScript<>();
    static {
        redisScript.setLocation(new ClassPathResource("unlock.lua"));
        redisScript.setResultType(Long.class);
    }

    /**
     * 尝试获取锁
     * @param timeoutSec 锁的过期时间，单位：秒
     * @return 是否获取成功
     */
    @Override
    public boolean tryLock(long timeoutSec) {
        String lockValue = ID_PREFIX + Thread.currentThread().getId();
        Boolean success = stringRedisTemplate.opsForValue().
                setIfAbsent(KEY_PREFIX + name, lockValue, timeoutSec, TimeUnit.SECONDS);

        return Boolean.TRUE.equals(success);
    }

    /**
     * 释放锁
     */
    @Override
    public void unlock() {
        // 使用Lua脚本实现释放锁的原子操作
        String lockKey = KEY_PREFIX + name;
        String lockValue = ID_PREFIX + Thread.currentThread().getId();
        stringRedisTemplate.execute(redisScript, Collections.singletonList(lockKey), lockValue);
    }
}
