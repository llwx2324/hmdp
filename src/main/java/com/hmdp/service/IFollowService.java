package com.hmdp.service;

import com.hmdp.dto.UserDTO;
import com.hmdp.entity.Follow;
import com.baomidou.mybatisplus.extension.service.IService;

import java.util.List;

/**
 * <p>
 *  服务类
 * </p>
 *
 * @author 虎哥
 * @since 2021-12-22
 */
public interface IFollowService extends IService<Follow> {

    /**
     * 关注或取关用户
     * @param followUserId 被关注用户id
     * @param isFollow 是否关注
     */
    void follow(Long followUserId, Boolean isFollow);

    /**
     * 查询当前用户是否关注了该用户
     * @param followUserId 被关注用户id
     * @return 是否已关注
     */
    Boolean isFollow(Long followUserId);

    /**
     * 查询与当前用户共同关注的人
     * @param otherUserId 其他用户id
     * @return 共同关注的用户列表
     */
    List<UserDTO> commonFollow(Long otherUserId);
}
