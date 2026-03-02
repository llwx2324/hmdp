package com.hmdp.service.impl;

import cn.hutool.core.bean.BeanUtil;
import com.hmdp.dto.Result;
import com.hmdp.entity.VoucherOrder;

import com.hmdp.mapper.VoucherOrderMapper;
import com.hmdp.service.ISeckillVoucherService;
import com.hmdp.service.IVoucherOrderService;
import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import com.hmdp.utils.RedisIDWorker;
import com.hmdp.utils.UserHolder;
import jakarta.annotation.PostConstruct;
import jakarta.annotation.PreDestroy;
import lombok.extern.slf4j.Slf4j;
import org.redisson.api.RedissonClient;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationContext;
import org.springframework.core.io.ClassPathResource;
import org.springframework.data.redis.connection.stream.*;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.concurrent.*;



/**
 * <p>
 *  服务实现类
 * </p>
 *
 */
@Slf4j
@Service
public class VoucherOrderServiceImpl extends ServiceImpl<VoucherOrderMapper, VoucherOrder> implements IVoucherOrderService {

    @Autowired
    private ISeckillVoucherService seckillVoucherService;
    @Autowired
    private RedisIDWorker redisIDWorker;
    // 用于实现一人一单：一个用户id对应一个锁对象
    private final Map<Long, Object> userLocks = new ConcurrentHashMap<>();
    @Autowired
    private StringRedisTemplate stringRedisTemplate;
    // 线程池，用于异步处理订单
    private final ExecutorService threadPool = Executors.newSingleThreadExecutor();
    // 导入seckill.lua脚本
    private static final DefaultRedisScript<Long> SECKILL_SCRIPT = new DefaultRedisScript<>();
    static {
        SECKILL_SCRIPT.setLocation(new ClassPathResource("seckill.lua"));
        SECKILL_SCRIPT.setResultType(Long.class);
    }
    @Autowired
    private ApplicationContext applicationContext;

    // 阻塞队列，用于存储待处理的订单
//    private final BlockingQueue<VoucherOrder> voucherOrderQueue = new ArrayBlockingQueue<>(1024 * 1024);

    // 启动时开启异步处理订单的线程
    @PostConstruct
    private void init() {
        threadPool.submit(new VoucherOrderHandler());
    }

    /** 容器关闭时，停止订单处理线程 */
    @PreDestroy
    public void shutdown() {
        log.info("Spring 容器关闭，停止订单处理线程");
        threadPool.shutdownNow();
    }


    // 内部类：用于异步处理订单
    private class VoucherOrderHandler implements Runnable {
        @Override
        public void run() {
            while (!Thread.currentThread().isInterrupted()) {
//            while (true) {
                try {
                    // 从Redis Stream队列中获取订单信息
                    List<MapRecord<String, Object, Object>> records = stringRedisTemplate.opsForStream().read(
                            Consumer.from("g1", "c1"),
                            StreamReadOptions.empty().count(1).block(Duration.ofSeconds(2)),
                            StreamOffset.create("stream.orders", ReadOffset.lastConsumed())
                    );
                    // 处理订单
                    if (records == null || records.isEmpty()) {
                        // 如果没有消息，继续下一次循环
                        continue;
                    }
                    MapRecord<String, Object, Object> record = records.get(0);
                    Map<Object, Object> value = record.getValue();
                    VoucherOrder voucherOrder = BeanUtil.fillBeanWithMap(value, new VoucherOrder(), true);
                    // 当前servcie的代理对象
                    IVoucherOrderService proxy = applicationContext.getBean(IVoucherOrderService.class);
                    proxy.handleVoucherOrder(voucherOrder);
                    // 手动确认消息已处理
                    stringRedisTemplate.opsForStream().acknowledge("stream.orders", "g1", record.getId());
                } catch (Exception e) {
                    log.error("处理订单异常：", e);
                    // 处理异常消息
                    handlePendingList();
                }
            }
        }
    }

    /**
     * 处理pending-list中的异常消息
     */
    private void handlePendingList() {
        while (!Thread.currentThread().isInterrupted()) {
//        while (true) {
            try {
                // 从Redis Stream队列的pending-list中获取订单信息
                List<MapRecord<String, Object, Object>> records = stringRedisTemplate.opsForStream().read(
                        Consumer.from("g1", "c1"),
                        StreamReadOptions.empty().count(1),
                        StreamOffset.create("stream.orders", ReadOffset.from("0"))
                );
                // 处理订单
                if (records == null || records.isEmpty()) {
                    // 如果没有异常消息，结束循环
                    break;
                }
                MapRecord<String, Object, Object> record = records.get(0);
                Map<Object, Object> value = record.getValue();
                VoucherOrder voucherOrder = BeanUtil.fillBeanWithMap(value, new VoucherOrder(), true);
                // 当前servcie的代理对象
                IVoucherOrderService proxy = applicationContext.getBean(IVoucherOrderService.class);
                proxy.handleVoucherOrder(voucherOrder);
                // 手动确认消息已处理
                stringRedisTemplate.opsForStream().acknowledge("stream.orders", "g1", record.getId());
            } catch (Exception e) {
                log.error("处理pending-list订单异常：", e);
                try {
                    Thread.sleep(200);
                } catch (InterruptedException ex) {
                    throw new RuntimeException(ex);
                }
            }
        }
    }

    @Transactional
    public void handleVoucherOrder(VoucherOrder voucherOrder) {
        // 1. 扣减库存（基于 voucher_id，且判断 stock > 0）
        boolean success = seckillVoucherService.update()
                .setSql("stock = stock - 1")
                .eq("voucher_id", voucherOrder.getVoucherId())
                .gt("stock", 0)
                .update();
        if (!success) {
            // 扣减库存失败，抛异常，整个事务回滚，订单不会落库
            throw new RuntimeException("扣减库存失败，库存不足");
        }
        // 2. 创建订单
        save(voucherOrder);
    }

    /**
     * 处理秒杀优惠券的请求
     * @param voucherId 优惠券id
     * @return 处理结果
     */
    @Override
    public Result seckillVoucher(Long voucherId) {
        // 获取用户id
        Long userId = UserHolder.getUser().getId();
        long orderID = redisIDWorker.nextId("order");
        // 执行lua脚本 -- 已经将订单信息发送到Redis Stream队列
        Long result = stringRedisTemplate.execute(
                SECKILL_SCRIPT, Collections.emptyList(), voucherId.toString(), userId.toString(), Long.toString(orderID));
        // 判断结果是否为 0
        int r = result.intValue();
        if (r != 0) {
            // 不为0，代表没有购买资格
            return Result.fail(r == 1 ? "库存不足" : "您已购买过，不能重复下单");
        }

        return Result.ok(orderID);
    }


//    // 内部类：用于异步处理订单
//    private class VoucherOrderHandler implements Runnable {
//        @Override
//        public void run() {
//            while (true) {
//                try {
//                    // 从阻塞队列中获取订单信息
//                    VoucherOrder voucherOrder = voucherOrderQueue.take();
//                    // 处理订单
//                    // 当前servcie的代理对象
//                    IVoucherOrderService proxy = applicationContext.getBean(IVoucherOrderService.class);
//                    proxy.handleVoucherOrder(voucherOrder);
//                } catch (Exception e) {
//                    log.error("处理订单异常：", e);
//                }
//            }
//        }
//    }
//
//    @Transactional
//    public void handleVoucherOrder(VoucherOrder voucherOrder) {
//        // 1. 扣减库存（基于 voucher_id，且判断 stock > 0）
//        boolean success = seckillVoucherService.update()
//                .setSql("stock = stock - 1")
//                .eq("voucher_id", voucherOrder.getVoucherId())
//                .gt("stock", 0)
//                .update();
//        if (!success) {
//            // 扣减库存失败，抛异常，整个事务回滚，订单不会落库
//            throw new RuntimeException("扣减库存失败，库存不足");
//        }
//        // 2. 创建订单
//        save(voucherOrder);
//    }
//
//    /**
//     * 处理秒杀优惠券的请求
//     * @param voucherId 优惠券id
//     * @return 处理结果
//     */
//    @Override
//    public Result seckillVoucher(Long voucherId) {
//        // 获取用户id
//        Long userId = UserHolder.getUser().getId();
//        // 执行lua脚本
//        Long result = stringRedisTemplate.execute(
//                SECKILL_SCRIPT, Collections.emptyList(), voucherId.toString(), userId.toString());
//        // 判断结果是否为 0
//        int r = result.intValue();
//        if (r != 0) {
//            // 不为0，代表没有购买资格
//            return Result.fail(r == 1 ? "库存不足" : "您已购买过，不能重复下单");
//        }
//        long orderID = redisIDWorker.nextId("order");
//
//        // 将订单信息保存到阻塞队列
//        VoucherOrder voucherOrder = new VoucherOrder();
//        voucherOrder.setId(orderID);
//        voucherOrder.setUserId(userId);
//        voucherOrder.setVoucherId(voucherId);
//        voucherOrderQueue.add(voucherOrder);
//
//        return Result.ok(orderID);
//    }


//    /**
//     * 处理秒杀优惠券的请求
//     * @param voucherId 优惠券id
//     * @return 处理结果
//     */
//    @Override
//    public Result seckillVoucher(Long voucherId) {
//        Long userId = UserHolder.getUser().getId();
////        // 1. Synchronized获取锁
////        // 事务要在锁内开启，否则另一个线程还是可能会穿插开启一另一个事务，若此时有一个创建订单的事务还未提交
////        // 那么这个穿插进来的事务还是会可能查询到count为0从而又出现一个用户下多单的问题
////        synchronized (userLocks.computeIfAbsent(userId, k -> new Object())) {
////            // 通过代理对象调用带事务的方法
////            IVoucherOrderService proxy = (IVoucherOrderService) AopContext.currentProxy();
////            return proxy.createVoucherOrder(voucherId, userId);
////        }
//
//        // 2. 简单的Redis锁来实现分布式锁
//        String lockKey = COUPON_ORDER_KEY + userId;
////        SimpleRedisLock lock = new SimpleRedisLock(lockKey, stringRedisTemplate);
//        RLock lock = redissonClient.getLock(lockKey);
//        try {
//            // 获取锁
//            // 等待时间5秒；过期时间30秒，且自动续期
//            boolean isLock = lock.tryLock(5, TimeUnit.SECONDS);
//            if (!isLock) {
//                // 获取锁失败，返回错误或重试
//                return Result.fail("请勿重复下单");
//            }
//            // 通过代理对象调用带事务的方法
//            IVoucherOrderService proxy = (IVoucherOrderService) AopContext.currentProxy();
//            return proxy.createVoucherOrder(voucherId, userId);
//        } catch (InterruptedException e) {
//            throw new RuntimeException(e);
//        } finally {
//            // 释放锁
//            lock.unlock();
//        }
//    }
//
//    @Transactional
//    public Result createVoucherOrder(Long voucherId, Long userId) {
//
//        // 判断是否已下过单
//        int count = Math.toIntExact(query()
//                .eq("user_id", userId)
//                .eq("voucher_id", voucherId)
//                .count());
//        if (count > 0) {
//            return Result.fail("您已购买过，不能重复下单");
//        }
//
//        // 秒杀时间检查
//        LocalDateTime now = LocalDateTime.now();
//        SeckillVoucher seckillVoucher = seckillVoucherService.getById(voucherId);
//        if (now.isBefore(seckillVoucher.getBeginTime())) {
//            return Result.fail("秒杀尚未开始");
//        }
//        if (now.isAfter(seckillVoucher.getEndTime())) {
//            return Result.fail("秒杀已经结束");
//        }
//
//        // 判断库存是否充足
//        if (seckillVoucher.getStock() < 1) {
//            return Result.fail("库存不足");
//        }
//
//        // 扣减库存
//        boolean success = seckillVoucherService.update()
//                .setSql("stock = stock - 1")
//                .eq("voucher_id", voucherId)
//                .gt("stock", 0)
//                .update();
//
//        if (!success) {
//            return Result.fail("库存不足");
//        }
//
//        // 创建订单
//        VoucherOrder voucherOrder = new VoucherOrder();
//        long orderID = redisIDWorker.nextId(COUPON_ORDER_KEY);
//        voucherOrder.setId(orderID);
//        voucherOrder.setUserId(userId);
//        voucherOrder.setVoucherId(voucherId);
//        save(voucherOrder);
//
//        return Result.ok(orderID);
//    }

}
