package com.hmdp.utils;


import cn.hutool.json.JSONUtil;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.hmdp.entity.Shop;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;
import java.util.concurrent.*;
import java.util.function.Function;

import static com.hmdp.utils.RedisConstants.*;

/**
 * 缓存工具类
 */
@Slf4j
@Component
public class CacheClient {

    @Autowired
    private StringRedisTemplate stringRedisTemplate;
    @Autowired
    private ObjectMapper objectMapper;
    // 线程池: 用于缓存重建时的异步操作
    private final ExecutorService threadPool = new ThreadPoolExecutor(3, 10,
            60L, TimeUnit.SECONDS,
            new LinkedBlockingQueue<>(1000),
            Executors.defaultThreadFactory(), new ThreadPoolExecutor.AbortPolicy());

    /**
     * 将任意对象存入Redis并且设置TTL过期时间
     * @param key 键
     * @param value 值
     * @param time TTL过期时间
     * @param unit 时间单位
     * @throws Exception 异常
     */
    public void saveToRedisWithTTL(String key, Object value, Long time, TimeUnit unit) throws Exception{
        stringRedisTemplate.opsForValue().set(key, objectMapper.writeValueAsString(value), time, unit);
    }


    /**
     * 将任意对象存入Redis并且设置逻辑过期时间
     * @param key 键
     * @param value 值
     * @param time 逻辑过期时间
     * @param unit 时间单位
     * @throws Exception 异常
     */
    public void saveToRedisWithLogicExpire(String key, Object value, Long time, TimeUnit unit) throws Exception{
        RedisData redisData = new RedisData();
        redisData.setData(value);
        // 设置逻辑过期时间
        redisData.setExpireTime(LocalDateTime.now().plusSeconds(unit.toSeconds(time)));
        // 存入Redis
        stringRedisTemplate.opsForValue().set(key, objectMapper.writeValueAsString(redisData));
    }

    /**
     * 根据指定的key查询缓存，并反序列化为指定类型，利用缓存空值的方式解决缓存穿透问题
     * @param keyPre key前缀
     * @param id id
     * @param type 反序列化类型
     * @param function 数据库查询函数
     * @param time TTL过期时间
     * @param unit 时间单位
     * @param <R> 反序列化类型泛型
     * @param <ID> id类型泛型
     * @return 结果对象
     * @throws Exception 异常
     */
    public <R, ID> R queryFromRedisWithPassThrough(String keyPre, ID id,
                                                   Class<R> type, Function<ID, R> function,
                                                   Long time, TimeUnit unit) throws Exception {
        // 1. 从redis查询对象缓存
        String json = stringRedisTemplate.opsForValue().get(keyPre + id);
        // 2. 判断是否存在
        if (json != null && !json.isEmpty()) {
            // 3. 存在，直接返回
            return objectMapper.readValue(json, type);
        }

        if (json != null) {
            // 命中的是空值，返回空对象
            return null;
        }

        // 4. 不存在，重建缓存
        // 根据id查询数据库
        R r = function.apply(id);
        // 5. 判断对象是否存在
        if (r == null) {
            // 6. 不存在，将空值写入缓存
            stringRedisTemplate.opsForValue().set(keyPre + id, "", CACHE_NULL_TTL
                    , TimeUnit.MINUTES);
            return null;
        }
        // 7. 存在，写入redis缓存
        saveToRedisWithTTL(keyPre + id, r, time, unit);

        // 8. 返回对象信息
        return r;
    }

    /**
     * 根据指定的key查询缓存，并反序列化为指定类型，利用逻辑过期的方式解决缓存击穿问题
     * @param keyPre key前缀
     * @param lockKeyPre 锁key前缀
     * @param id id
     * @param type 反序列化类型
     * @param function 数据库查询函数
     * @param time 逻辑过期时间
     * @param unit 时间单位
     * @param <R> 反序列化类型泛型
     * @param <ID> id类型泛型
     * @return 结果对象
     * @throws Exception 异常
     */
    public <R, ID> R queryFromRedisWithLogicExpire(String keyPre, String lockKeyPre, ID id,
                                                   Class<R> type, Function<ID, R> function,
                                                   Long time, TimeUnit unit) throws Exception {
        String key = keyPre + id;
        String json = stringRedisTemplate.opsForValue().get(key);
        if (json == null || json.isEmpty()) {
            return null;
        }

        // 反序列化 RedisData，只做一次
        RedisData redisData = objectMapper.readValue(json, RedisData.class);
        R r = objectMapper.convertValue(redisData.getData(), type);
        LocalDateTime expireTime = redisData.getExpireTime();

        // 未过期直接返回
        if (expireTime.isAfter(LocalDateTime.now())) {
            return r;
        }

        String lockKey = lockKeyPre + id;
        boolean isLock = false;

        try {
            isLock = tryLock(lockKey);

            if (!isLock) {
                // 获取锁失败，直接返回旧值
                return r;
            }

            // 重新检查缓存是否被其它线程刷新了
            json = stringRedisTemplate.opsForValue().get(key);
            if (json != null && !json.isEmpty()) {
                redisData = objectMapper.readValue(json, RedisData.class);
                expireTime = redisData.getExpireTime();
                if (expireTime.isAfter(LocalDateTime.now())) {
                    return objectMapper.convertValue(redisData.getData(), type);
                }
            }

            // 异步重建缓存
            threadPool.submit(() -> {
                try {
                    R fresh = function.apply(id);
                    saveToRedisWithLogicExpire(key, fresh, time, unit);
                } catch (Exception e) {
                    log.error("重建缓存异常", e);
                } finally {
                    unlock(lockKey);
                }
            });

        } catch (Exception e) {
            throw new RuntimeException("逻辑过期缓存查询失败", e);
        }

        return r;
    }



    /**
     * 尝试获取互斥锁
     * @param lockKey 锁key
     * @return 是否获取成功
     */
    private boolean tryLock(String lockKey) {
        Boolean flag = stringRedisTemplate.opsForValue().setIfAbsent(lockKey, "1", LOCK_TTL, TimeUnit.SECONDS);
        return Boolean.TRUE.equals(flag);
    }

    /**
     * 释放锁
     * @param lockKey 锁key
     */
    private void unlock(String lockKey) {
        stringRedisTemplate.delete(lockKey);
    }
}
