package com.hmdp.service.impl;

import cn.hutool.json.JSONUtil;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.hmdp.dto.Result;
import com.hmdp.entity.Shop;
import com.hmdp.mapper.ShopMapper;
import com.hmdp.service.IShopService;
import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import com.hmdp.utils.CacheClient;
import com.hmdp.utils.RedisConstants;
import com.hmdp.utils.RedisData;
import com.hmdp.utils.SystemConstants;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.geo.Distance;
import org.springframework.data.geo.GeoResult;
import org.springframework.data.geo.GeoResults;
import org.springframework.data.redis.connection.RedisGeoCommands;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.domain.geo.GeoReference;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;
import java.util.concurrent.*;

import static com.hmdp.utils.RedisConstants.*;

/**
 * <p>
 *  服务实现类
 * </p>
 *
 * @author 虎哥
 * @since 2021-12-22
 */
@Service
public class ShopServiceImpl extends ServiceImpl<ShopMapper, Shop> implements IShopService {

    @Autowired
    private StringRedisTemplate stringRedisTemplate;
    @Autowired
    private ObjectMapper objectMapper;
    @Autowired
    private CacheClient cacheClient;

    // 线程池: 用于缓存重建时的异步操作
    private final ExecutorService threadPool = new ThreadPoolExecutor(3, 10,
            60L, TimeUnit.SECONDS,
            new LinkedBlockingQueue<>(1000),
            Executors.defaultThreadFactory(), new ThreadPoolExecutor.AbortPolicy());


    /**
     * 根据id查询商铺信息
     * @param id 商铺id
     * @return 结果
     */
    @Override
    public Result queryShopById(Long id){
//        // 缓存穿透
//        Shop shop = null;
//        try {
//            shop = cacheClient.queryFromRedisWithPassThrough(RedisConstants.CACHE_SHOP_KEY, id, Shop.class, this::getById,
//                    RedisConstants.CACHE_SHOP_TTL, TimeUnit.MINUTES);
//        } catch (Exception e) {
//            throw new RuntimeException(e);
//        }

//        // 缓存击穿：互斥锁
//        Shop shop = queryWithMutex(id);

        // 缓存击穿：逻辑过期
        // 注意：缓存必须提前填充
        Shop shop = null;
        try {
            shop = cacheClient.queryFromRedisWithLogicExpire(CACHE_SHOP_KEY, LOCK_SHOP_KEY,
                    id, Shop.class, this::getById, CACHE_SHOP_TTL, TimeUnit.MINUTES);
        } catch (Exception e) {
            throw new RuntimeException(e);
        }

        if(shop == null) {
            return Result.fail("商铺不存在！");
        }
        // 返回商铺信息
        return Result.ok(shop);

    }

    /**
     * 缓存穿透方案查询商铺信息
     * @param id 商铺id
     * @return 结果
     */
//    private Shop queryWithPassThrough(Long id) {
//        // 1. 从redis查询商铺缓存
//        String shopJson = stringRedisTemplate.opsForValue().get(CACHE_SHOP_KEY + id);
//        // 2. 判断是否存在
//        if (shopJson != null && !shopJson.isEmpty()) {
//            // 3. 存在，直接返回
//            return JSONUtil.toBean(shopJson, Shop.class);
//        }
//
//        if(shopJson != null) {
//            // 命中的是空值，返回商铺不存在
//            return null;
//        }
//
//        // 4. 不存在，根据id查询数据库
//        Shop shop = getById(id);
//        // 5. 判断商铺是否存在
//        if (shop == null) {
//            // 6. 不存在，将空值写入缓存
//            stringRedisTemplate.opsForValue().set(CACHE_SHOP_KEY + id, "",
//                    CACHE_SHOP_NULL_TTL, TimeUnit.MINUTES);
//            return null;
//        }
//        // 7. 存在，写入redis缓存
//        stringRedisTemplate.opsForValue().set(CACHE_SHOP_KEY + id, JSONUtil.toJsonStr(shop),
//                CACHE_SHOP_TTL, TimeUnit.MINUTES);
//
//        // 8. 返回商铺信息
//        return shop;
//    }


    /**
     * 缓存击穿方案：互斥锁（其实感觉也结合了缓存穿透的思路）
     * @param id 商铺id
     * @return 商铺对象
     */
//    private Shop queryWithMutex(Long id) {
//        // 1. 从redis查询商铺缓存
//        String shopJson = stringRedisTemplate.opsForValue().get(CACHE_SHOP_KEY + id);
//        // 2. 判断是否存在
//        if (shopJson != null && !shopJson.isEmpty()) {
//            // 3. 存在，直接返回
//            return JSONUtil.toBean(shopJson, Shop.class);
//        }
//        if(shopJson != null) {
//            // 命中的是空值，返回商铺不存在
//            return null;
//        }
//        // 4. 商铺缓存不存在，实现缓存重建
//        // 4.1 获取互斥锁
//        String lockKey = LOCK_SHOP_KEY + id;
//        Shop shop = null;
//        try {
//            boolean isLock = tryLock(lockKey);
//            // 4.2 判断是否获取成功
//            if (!isLock) {
//                // 4.3 获取失败，休眠并重试
//                Thread.sleep(50);
//                return queryWithMutex(id);
//            }
//            // 4.4 获取成功，再次检查缓存是否存在，因为有可能是其他线程已经加载到缓存中了
//            shopJson = stringRedisTemplate.opsForValue().get(CACHE_SHOP_KEY + id);
//            if (shopJson != null && !shopJson.isEmpty()) {
//                // 存在，直接返回
//                return JSONUtil.toBean(shopJson, Shop.class);
//            }
//            if (shopJson != null) {
//                // 命中的是空值，返回商铺不存在
//                return null;
//            }
//            // 4.5 不存在，根据id查询数据库
//            shop = getById(id);
//            // 模拟重建缓存延时
//            Thread.sleep(200);
//            // 4.6 判断商铺是否存在
//            if (shop == null) {
//                // 4.7 不存在，将空值写入缓存
//                stringRedisTemplate.opsForValue().set(CACHE_SHOP_KEY + id, "",
//                        CACHE_SHOP_NULL_TTL, TimeUnit.MINUTES);
//                return null;
//            }
//            // 4.8 存在，写入redis缓存
//            stringRedisTemplate.opsForValue().set(CACHE_SHOP_KEY + id, JSONUtil.toJsonStr(shop),
//                    CACHE_SHOP_TTL, TimeUnit.MINUTES);
//        }
//        catch (InterruptedException e) {
//            throw new RuntimeException(e);
//        } finally {
//            // 5. 释放锁
//            unlock(lockKey);
//        }
//        // 6. 返回商铺信息
//        return shop;
//    }

    /**
     * 缓存击穿方案：逻辑过期
     * @param id 商铺id
     * @return 商铺对象
     */
//    private Shop queryWithLogicExpire(Long id) throws JsonProcessingException {
//        // 1. 从redis查询商铺缓存
//        String shopJson = stringRedisTemplate.opsForValue().get(CACHE_SHOP_KEY + id);
//        // 2. 判断是否存在
//        if (shopJson == null || shopJson.isEmpty()) {
//            // 3. 不存在，直接返回null
//            return null;
//        }
//        // 4. 命中，先把json反序列化为对象
//        RedisData redisData = objectMapper.readValue(shopJson, RedisData.class);
//        Shop shop = objectMapper.convertValue(redisData.getData(), Shop.class);
//        LocalDateTime expireTime = redisData.getExpireTime();
//        // 5. 判断是否过期
//        if (expireTime.isAfter(LocalDateTime.now())) {
//            // 5.1 未过期，直接返回店铺信息
//            return shop;
//        }
//        // 5.2 已过期，需要缓存重建
//        // 6. 获取互斥锁
//        String lockKey = LOCK_SHOP_KEY + id;
//        try {
//            boolean isLock = tryLock(lockKey);
//            // 7. 判断是否获取成功
//            if (!isLock) {
//                // 7.1 获取失败，直接返回过期的店铺信息
//                return shop;
//            }
//            // 7.2 获取成功，先判断现在获取到的缓存是否过期
//            shopJson = stringRedisTemplate.opsForValue().get(CACHE_SHOP_KEY + id);
//            redisData = objectMapper.readValue(shopJson, RedisData.class);
//            shop = objectMapper.convertValue(redisData.getData(), Shop.class);
//            expireTime = redisData.getExpireTime();
//            if (expireTime.isAfter(LocalDateTime.now())) {
//                // 若未过期，返回店铺信息
//                return shop;
//            }
//            // 若过期，开启独立线程，实现缓存重建
//            threadPool.submit(() -> {
//                try {
//                    // 重建缓存
//                    saveShopToRedis(id, CACHE_SHOP_TTL);
//                } catch (Exception e) {
//                    throw new RuntimeException(e);
//                } finally {
//                    // 释放锁
//                    unlock(lockKey);
//                }
//            });
//        } catch (Exception e) {
//            throw new RuntimeException(e);
//        }
//        // 8. 返回过期的店铺信息
//        return shop;
//    }

    /**
     * 尝试获取互斥锁
     * @param lockKey 锁key
     * @return 是否获取成功
     */
//    private boolean tryLock(String lockKey) {
//        Boolean flag = stringRedisTemplate.opsForValue().setIfAbsent(lockKey, "1", LOCK_SHOP_TTL, TimeUnit.SECONDS);
//        return Boolean.TRUE.equals(flag);
//    }

    /**
     * 释放锁
     * @param lockKey 锁key
     */
//    private void unlock(String lockKey) {
//        stringRedisTemplate.delete(lockKey);
//    }


    /**
     * 将店铺信息保存到Redis
     * @param id 店铺id
     * @param DurationSeconds 逻辑持续时间，单位：秒
     */
//    public void saveShopToRedis(Long id, Long DurationSeconds) throws Exception {
//        // 1. 查询店铺数据
//        Shop shop = getById(id);
//        // 模拟延时
//        Thread.sleep(2000);
//        // 2. 封装逻辑过期时间
//        RedisData redisData = new RedisData();
//        redisData.setData(shop);
//        redisData.setExpireTime(LocalDateTime.now().plusSeconds(DurationSeconds));
//        // 3. 写入redis
//        stringRedisTemplate.opsForValue().set(CACHE_SHOP_KEY + id, objectMapper.writeValueAsString(redisData));
//    }


    /**
     * 更新商铺信息
     * @param shop 商铺数据
     * @return 结果
     */
    @Override
    @Transactional(rollbackFor = Exception.class) // 确保数据库与缓存的操作原子性
    public Result updateShop(Shop shop) {
        // 判断店铺是否为空
        if (shop.getId() == null) {
            return Result.fail("店铺id为空！");
        }
        // 1. 更新数据库
        updateById(shop);
        // 2. 删除旧缓存
        stringRedisTemplate.delete(CACHE_SHOP_KEY + shop.getId());
        return Result.ok();
    }

    /**
     * 根据商铺类型分页查询商铺信息
     * @param typeId 商铺类型
     * @param current 页码
     * @param x 经度
     * @param y 纬度
     * @return 商铺列表
     */
    @Override
    public List<Shop> queryShopByType(Integer typeId, Integer current, Double x, Double y) {
        // 判断是否需要根据坐标查询
        if (x == null || y == null) {
            // 不需要坐标查询，按数据库查询
            // 根据类型分页查询
            Page<Shop> page = query()
                    .eq("type_id", typeId)
                    .page(new Page<>(current, SystemConstants.DEFAULT_PAGE_SIZE));
            // 获取当前页数据
            return page.getRecords();
        }

        // 需要坐标查询，使用redis GEO定位
        // 计算分页参数
        int from = (current - 1) * SystemConstants.DEFAULT_PAGE_SIZE;
        int end = current * SystemConstants.DEFAULT_PAGE_SIZE;
        // 查询redis，按照距离排序，分页。结果：shopId、distance
        String key = SHOP_GEO_KEY + typeId;
        // results 包含 shopId 和 distance
        GeoResults<RedisGeoCommands.GeoLocation<String>> results = stringRedisTemplate.opsForGeo().search(
                key,
                GeoReference.fromCoordinate(x, y), // 中心坐标
                new Distance(5000), // 半径：5km
                RedisGeoCommands.GeoSearchCommandArgs.newGeoSearchArgs().includeDistance().limit(end) // 包含距离以及限制查询条数
        );

        // 判断是否有结果
        if (results == null) {
            return List.of();
        }

        // 解析出id和距离
        List<GeoResult<RedisGeoCommands.GeoLocation<String>>> list = results.getContent();

        if (list.size() <= from) {
            // 没有下一页
            return List.of();
        }

        List<Long> shopIds = new CopyOnWriteArrayList<>();
        // map：shopId -> distance
        ConcurrentHashMap<Long, Distance> distanceMap = new ConcurrentHashMap<>();
        list.stream().skip(from).forEach(result -> {
            // 获取店铺id
            Long shopId = Long.parseLong(result.getContent().getName());
            shopIds.add(shopId);
            // 获取距离
            Distance distance = result.getDistance();
            distanceMap.put(shopId, distance);
        });

        // 根据id查询店铺
        String idsStr = shopIds.stream().map(String::valueOf).reduce((a, b) -> a + "," + b).orElse("");
        List<Shop> shops = query().in("id", shopIds).last("ORDER BY FIELD(id," + idsStr + ")").list();

        // 设置距离
        for (Shop shop : shops) {
            shop.setDistance(distanceMap.get(shop.getId()).getValue());
        }

        return shops;


    }
}
