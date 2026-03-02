package com.hmdp;


import com.hmdp.entity.Shop;
import com.hmdp.service.impl.ShopServiceImpl;
import com.hmdp.utils.CacheClient;
import com.hmdp.utils.RedisConstants;
import com.hmdp.utils.RedisIDWorker;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.redis.connection.RedisGeoCommands;
import org.springframework.data.redis.core.StringRedisTemplate;


import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;

@SpringBootTest
class HmDianPingApplicationTests {

    @Autowired
    private ShopServiceImpl shopService;
    @Autowired
    private CacheClient cacheClient;
    @Autowired
    private RedisIDWorker redisIDWorker;
    @Autowired
    private StringRedisTemplate stringRedisTemplate;

    @Test
    void testSaveShopToRedis() throws Exception {
        cacheClient.saveToRedisWithLogicExpire(RedisConstants.CACHE_SHOP_KEY + 1L, shopService.getById(1L), 10L, TimeUnit.SECONDS);
    }

//    @Test
//    void testNextIdConcurrent() throws InterruptedException {
//        int threadCount = 100;
//        int totalTasks = 30000;
//        int perThread = totalTasks / threadCount;
//
//        // 线程池
//        ExecutorService executorService = Executors.newFixedThreadPool(threadCount);
//
//        // 计时
//        long start = System.currentTimeMillis();
//
//        // 门闩，用于等待线程都执行完
//        CountDownLatch latch = new CountDownLatch(threadCount);
//
//        for (int i = 0; i < threadCount; i++) {
//            executorService.submit(() -> {
//                try {
//                    for (int j = 0; j < perThread; j++) {
//                        long id = redisIDWorker.nextId("order");
//                        System.out.println("id = " + id);
//                    }
//                } finally {
//                    latch.countDown(); // 当前线程完成，计数器减1
//                }
//            });
//        }
//
//        // 等待所有线程执行完
//        latch.await();
//
//        long end = System.currentTimeMillis();
//        System.out.println("耗时：" + (end - start) / 1000.0 + " 秒");
//
//        executorService.shutdown();
//    }


    @Test
    void loadShopData(){
        // 将数据库的商铺信息存入redis的geo结构中

        // 1. 查询所有商铺并按商铺类型分类
        List<Shop> shopList = shopService.list();
        // 2. 分组存入redis的geo结构中
        Map<Long, List<Shop>> map = shopList.stream()
                .collect(Collectors.groupingBy(Shop::getTypeId));
        // 3. 存入redis
        for (Map.Entry<Long, List<Shop>> entry : map.entrySet()) {
            Long typeId = entry.getKey();
            String key = RedisConstants.SHOP_GEO_KEY + typeId;
            List<Shop> shops = entry.getValue();
            List<RedisGeoCommands.GeoLocation<String>> locations = shops.stream()
                    .map(shop -> new RedisGeoCommands.GeoLocation<>(
                            shop.getId().toString(),
                            new org.springframework.data.geo.Point(
                                    shop.getX(), shop.getY()
                            )
                    )).toList();
            stringRedisTemplate.opsForGeo().add(key, locations);
        }
    }

    @Test
    void testHyperLogLog() {
        String key = "hll:01";
        String[] values = new String[1000];
        int j = 0;
        for (int i = 1; i <= 1000000; i++) {
            // 分批添加
            values[j++] = "user_" + i;
            if (j == 999) {
                stringRedisTemplate.opsForHyperLogLog().add(key, values);
                j = 0;
            }
        }
        Long size = stringRedisTemplate.opsForHyperLogLog().size(key);
        System.out.println("size = " + size);
    }


}
