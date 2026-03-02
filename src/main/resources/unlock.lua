
-- 释放锁lua脚本
-- KEYS[1] 锁的主人线程的标识
-- ARGV[1] 当前线程的标识
if redis.call("get", KEYS[1]) == ARGV[1] then
    return redis.call("del", KEYS[1])
else
    return 0
end