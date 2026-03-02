-- 判断是否能够购买秒杀优惠券的脚本

local voucherId = ARGV[1]
local userId = ARGV[2]
local orderId = ARGV[3]

local stock_key = "seckill:stock:" .. voucherId
local order_key = "seckill:order:" .. voucherId

local stock = tonumber(redis.call("get", stock_key))
-- 库存不足
if stock <= 0 then
    return 1
end
-- 用户已经购买过
if redis.call("sismember", order_key, userId) == 1 then
    return 2
end
-- 扣减库存
redis.call("decr", stock_key)
-- 记录用户
redis.call("sadd", order_key, userId)
-- 向stream.orders队列发送消息：voucherId, userId, orderId
redis.call("xadd", "stream.orders", "*", "voucherId", voucherId, "userId", userId, "id", orderId)
return 0