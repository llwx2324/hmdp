package com.hmdp.service.impl;

import cn.hutool.core.bean.BeanUtil;
import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.hmdp.dto.UserDTO;
import com.hmdp.entity.Follow;
import com.hmdp.entity.User;
import com.hmdp.mapper.FollowMapper;
import com.hmdp.service.IFollowService;
import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import com.hmdp.service.IUserService;
import com.hmdp.utils.UserHolder;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;

import java.util.Collections;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * <p>
 *  服务实现类
 * </p>
 *
 * @author 虎哥
 * @since 2021-12-22
 */
@Service
public class FollowServiceImpl extends ServiceImpl<FollowMapper, Follow> implements IFollowService {

    @Autowired
    private StringRedisTemplate stringRedisTemplate;
    @Autowired
    private IUserService userService;

    /**
     * 关注与取关
     * @param followUserId 被关注用户id
     * @param isFollow 是否关注
     */
    @Override
    public void follow(Long followUserId, Boolean isFollow) {
        // 获取当前用户
        UserDTO user = UserHolder.getUser();
        String key = "follows:" + user.getId();
        if(isFollow){
            // 关注，新增数据
            Follow follow = new Follow();
            follow.setUserId(user.getId());
            follow.setFollowUserId(followUserId);
            save(follow);

            // 存入redis集合
            stringRedisTemplate.opsForSet().add(key, followUserId.toString());
        }else {
            // 取关，删除数据
            remove(new QueryWrapper<Follow>()
                    .eq("user_id", user.getId())
                    .eq("follow_user_id", followUserId));

            // 从redis集合中移除
            stringRedisTemplate.opsForSet().remove(key, followUserId.toString());
        }

    }

    /**
     * 查询是否关注
     * @param followUserId 被关注用户id
     * @return 是否关注
     */
    @Override
    public Boolean isFollow(Long followUserId) {
        // 获取当前用户
        UserDTO user = UserHolder.getUser();
        Integer count = Math.toIntExact(count(new QueryWrapper<Follow>()
                .eq("user_id", user.getId())
                .eq("follow_user_id", followUserId)));
        // 返回是否关注
        return count > 0;
    }

    /**
     * 查询共同关注
     * @param otherUserId 其他用户id
     * @return 共同关注列表
     */
    @Override
    public List<UserDTO> commonFollow(Long otherUserId) {
        // 获取当前用户
        Long userId = UserHolder.getUser().getId();
        String key = "follows:" + userId;
        String otherKey = "follows:" + otherUserId;
        // 求交集
        Set<String> intersect = stringRedisTemplate.opsForSet().intersect(key, otherKey);
        if(intersect == null || intersect.isEmpty()){
            return Collections.emptyList();
        }
        // 解析id集合
        List<Long> ids = intersect.stream().map(Long::valueOf).collect(Collectors.toList());
        // 查询用户
        List<User> users = userService.listByIds(ids);
        // 转换为DTO
        return users.stream()
                .map(user -> BeanUtil.copyProperties(user, UserDTO.class))
                .collect(Collectors.toList());
    }
}
