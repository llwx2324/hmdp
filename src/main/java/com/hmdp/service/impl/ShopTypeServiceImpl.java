package com.hmdp.service.impl;



import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.hmdp.dto.Result;
import com.hmdp.entity.ShopType;
import com.hmdp.mapper.ShopTypeMapper;
import com.hmdp.service.IShopTypeService;
import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.concurrent.TimeUnit;

import static com.hmdp.utils.RedisConstants.CACHE_SHOP_TTL;
import static com.hmdp.utils.RedisConstants.TYPELIST_SHOP_KEY;

/**
 * <p>
 *  服务实现类
 * </p>
 *
 * @author 虎哥
 * @since 2021-12-22
 */
@Service
public class ShopTypeServiceImpl extends ServiceImpl<ShopTypeMapper, ShopType> implements IShopTypeService {

    @Autowired
    private StringRedisTemplate stringRedisTemplate;
    @Autowired
    private ObjectMapper objectMapper;


    /**
     * 查询商铺类型列表
     * @return 结果
     */
    @Override
    public Result queryTypeList() throws JsonProcessingException {
        // 1. 从redis查询商铺类型缓存
        String typeListJson = stringRedisTemplate.opsForValue().get(TYPELIST_SHOP_KEY);
        // 2. 判断是否存在
        if (typeListJson != null && !typeListJson.isEmpty()) {
            // 3. 存在，返回
            List<ShopType> typeList = objectMapper.readValue(typeListJson, new TypeReference<List<ShopType>>() {
            });
            return Result.ok(typeList);
        }

        // 4. 不存在，查询数据库
        var typeList = query().orderByAsc("sort").list();
        if(typeList == null || typeList.isEmpty()) {
            // 类型不存在，返回错误信息
            return Result.fail("商铺类型查询失败！");
        }
        // 5. 写入redis缓存
        stringRedisTemplate.opsForValue().set(TYPELIST_SHOP_KEY, objectMapper.writeValueAsString(typeList));
        // 6. 返回商铺类型列表
        return Result.ok(typeList);
    }
}
