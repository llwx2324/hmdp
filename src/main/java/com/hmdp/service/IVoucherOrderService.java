package com.hmdp.service;

import com.hmdp.dto.Result;
import com.hmdp.entity.VoucherOrder;
import com.baomidou.mybatisplus.extension.service.IService;

/**
 * <p>
 *  服务类
 * </p>
 *
 * @author 虎哥
 * @since 2021-12-22
 */
public interface IVoucherOrderService extends IService<VoucherOrder> {

    /**
     * 处理秒杀优惠券的请求
     * @param voucherId 优惠券id
     * @return 处理结果
     */
    Result seckillVoucher(Long voucherId);

    /**
     * 处理异步创建订单请求：扣减库存，创建订单
     * @param voucherOrder 优惠券订单信息
     */
    void handleVoucherOrder(VoucherOrder voucherOrder);

//    /**
//     * 创建优惠券订单
//     * @param voucherId 优惠券id
//     * @param userId 用户id
//     * @return 订单创建结果
//     */
//    Result createVoucherOrder(Long voucherId, Long userId);
}
