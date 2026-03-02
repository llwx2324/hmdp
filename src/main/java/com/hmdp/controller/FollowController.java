package com.hmdp.controller;


import com.hmdp.dto.Result;
import com.hmdp.service.IFollowService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.bind.annotation.*;

/**
 * <p>
 *  前端控制器
 * </p>
 *
 * @author 虎哥
 * @since 2021-12-22
 */
@RestController
@RequestMapping("/follow")
public class FollowController {

    @Autowired
    private IFollowService followService;

    /**
     * 关注或取关用户
     * @param followUserId 被关注用户id
     * @param isFollow 是否关注
     * @return 操作结果
     */
    @PutMapping("/{followUserId}/{isFollow}")
    public Result follow(@PathVariable Long followUserId, @PathVariable Boolean isFollow) {
        followService.follow(followUserId, isFollow);
        return Result.ok();
    }

    /**
     * 查询是否关注某用户
     * @param followUserId 被关注用户id
     * @return 是否关注
     */
    @GetMapping("/or/not/{followUserId}")
    public Result isFollow(@PathVariable Long followUserId) {
        return Result.ok(followService.isFollow(followUserId));
    }

    /**
     * 查询共同关注的人
     * @param otherUserId 其他用户id
     * @return 共同关注的人列表
     */
    @GetMapping("/common/{otherUserId}")
    public Result commonFollow(@PathVariable Long otherUserId) {
        return Result.ok(followService.commonFollow(otherUserId));
    }

}
