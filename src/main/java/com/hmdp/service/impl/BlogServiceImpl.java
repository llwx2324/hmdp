package com.hmdp.service.impl;

import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.hmdp.dto.Result;
import com.hmdp.dto.ScrollResult;
import com.hmdp.dto.UserDTO;
import com.hmdp.entity.Blog;
import com.hmdp.entity.Follow;
import com.hmdp.entity.User;
import com.hmdp.mapper.BlogMapper;
import com.hmdp.service.IBlogService;
import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import com.hmdp.service.IFollowService;
import com.hmdp.service.IUserService;
import com.hmdp.utils.RedisConstants;
import com.hmdp.utils.SystemConstants;
import com.hmdp.utils.UserHolder;
import jakarta.annotation.Resource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ZSetOperations;
import org.springframework.stereotype.Service;

import java.util.Collections;
import java.util.List;
import java.util.Objects;
import java.util.Set;

import static com.hmdp.utils.RedisConstants.BLOG_LIKED_KEY;
import static com.hmdp.utils.RedisConstants.FEED_KEY;

/**
 * <p>
 *  服务实现类
 * </p>
 *
 * @author 虎哥
 * @since 2021-12-22
 */
@Service
public class BlogServiceImpl extends ServiceImpl<BlogMapper, Blog> implements IBlogService {

    @Resource
    private IUserService userService;
    @Autowired
    private StringRedisTemplate stringRedisTemplate;
    @Autowired
    private IFollowService followService;

    /**
     * 查询热门博客
     * @param current 当前页
     * @return 热门博客列表
     */
    @Override
    public List<Blog> queryHotBlog(Integer current) {
        // 根据用户查询
        Page<Blog> page = query()
                .orderByDesc("liked")
                .page(new Page<>(current, SystemConstants.MAX_PAGE_SIZE));
        // 获取当前页数据
        List<Blog> records = page.getRecords();
        // 查询用户信息并查询用户有无点过赞
        records.forEach(blog -> {
            // 查询用户信息并赋值到Blog实体
            queryBlogUser(blog);
            // 查询用户是否已点赞
            isLiked(blog);
        });

        return records;
    }


    /**
     * 根据id查询博客详情
     * @param id 博客id
     * @return 博客详情
     */
    @Override
    public Blog queryBlogById(Long id) {
        Blog blog = getById(id);
        // 查询用户信息并赋值到Blog实体
        queryBlogUser(blog);
        // 查询用户是否已点赞
        isLiked(blog);
        return blog;
    }

    /**
     * 点赞博客
     * @param id 博客id
     */
    @Override
    public void likeBlog(Long id) {
        // 查询用户是否已点赞
        Long userId = UserHolder.getUser().getId();
        String key = BLOG_LIKED_KEY + id;
        Double score = stringRedisTemplate.opsForZSet().score(key, userId.toString());

        if (score != null) {
            // 已点赞，取消点赞
            boolean success = update().setSql("liked = liked - 1").eq("id", id).update();
            if (success) {
                stringRedisTemplate.opsForZSet().remove(key, userId.toString());
            }
        } else {
            // 未点赞，点赞
            boolean success = update().setSql("liked = liked + 1").eq("id", id).update();
            if (success) {
                stringRedisTemplate.opsForZSet().add(key, userId.toString(), System.currentTimeMillis());
            }
        }
    }

    /**
     * 根据 id 查询博客点赞排行榜前五用户
     * @param id 博客id
     * @return 点赞数量及状态
     */
    @Override
    public List<UserDTO> queryBlogLikesById(Long id) {
        String key = BLOG_LIKED_KEY + id;
        // 1. 查询top5的用户id
        Set<String> top5UserIds = stringRedisTemplate.opsForZSet().range(key, 0, 4);
        if (top5UserIds == null || top5UserIds.isEmpty()) {
            // 返回空集合
            return Collections.emptyList();
        }
        // 2. 根据用户id查询用户
        List<Long> userIds = top5UserIds.stream().map(Long::valueOf).toList();
        String idStr = String.join(",", top5UserIds);
        List<UserDTO> userDTOS = userService.query()
                .in("id", userIds).last("ORDER BY FIELD(id," + idStr + ")").list()
                .stream()
                .map(user -> {
                    UserDTO userDTO = new UserDTO();
                    userDTO.setId(user.getId());
                    userDTO.setNickName(user.getNickName());
                    userDTO.setIcon(user.getIcon());
                    return userDTO;
                }).toList();
        return userDTOS;
    }

    /**
     * 新增博文
     * @param blog 博文信息
     */
    @Override
    public void saveBlog(Blog blog) {
        // 获取登录用户
        UserDTO user = UserHolder.getUser();
        // 设置博客用户id
        blog.setUserId(user.getId());
        // 保存博客
        boolean isSuccess = save(blog);
        if (!isSuccess) {
            throw new RuntimeException("新增博文失败");
        }
        // 推送博客到粉丝收件箱
        // 获取粉丝id列表
        List<Long> fanIds = followService.query().eq("follow_user_id", user.getId()).list()
                .stream().map(Follow::getUserId).toList();
        // 推送博客id到收件箱
        for (Long fanId : fanIds) {
            String key = FEED_KEY + fanId;
            stringRedisTemplate.opsForZSet().add(key, blog.getId().toString(), System.currentTimeMillis());
        }
    }

    /**
     * 查询关注用户的博文
     * @param minScore 上次查询的最小时间戳
     * @param offset 偏移量
     * @return 结果
     */
    @Override
    public Object queryBlogOfFollow(Long minScore, Integer offset) {
        // 获取当前用户
        Long userId = UserHolder.getUser().getId();
        String key = FEED_KEY + userId;
        // 查询收件箱 ZREVRANGEBYSCORE key max min LIMIT offset count
        // 上次查询的最小分数就是这次查询的最大分数
        Set<ZSetOperations.TypedTuple<String>> typedTuples = stringRedisTemplate.opsForZSet().reverseRangeByScoreWithScores(key, 0, minScore, offset, 2);
        if (typedTuples == null || typedTuples.isEmpty()) {
            return null;
        }
        // 解析数据：blogId、minTime、offset
        List<Long> blogIds = typedTuples.stream().map(tuple -> Long.valueOf(Objects.requireNonNull(tuple.getValue()))).toList();
        // 最小时间戳
        long minTime = 0L;
        // 计算偏移量
        int os = 1;;
        for (ZSetOperations.TypedTuple<String> tuple : typedTuples) {
            long time = Objects.requireNonNull(tuple.getScore()).longValue();
            if (time == minScore) {
                os++;
            } else {
                minTime = time;
                os = 1;
            }
        }

        // 根据blogId查询博客
        String idStr = blogIds.stream().map(String::valueOf).reduce((a, b) -> a + "," + b).orElse("");
        List<Blog> blogs = query().in("id", blogIds)
                .last("ORDER BY FIELD(id," + idStr + ")").list();

        // 查询用户信息和是否点赞
        blogs.forEach(blog -> {
            // 查询用户信息并赋值到Blog实体
            queryBlogUser(blog);
            // 查询用户是否已点赞
            isLiked(blog);
        });
        // 封装并返回结果
        return new ScrollResult(blogs, minTime, os);
    }

    /**
     * 查询博客对应的用户信息并赋值到Blog实体
     * @param blog 博客实体
     */
    private void queryBlogUser(Blog blog) {
        Long userId = blog.getUserId();
        User user = userService.getById(userId);
        blog.setName(user.getNickName());
        blog.setIcon(user.getIcon());
    }

    /**
     * 查询当前登录用户是否点赞过该博客
     * @param blog 博客实体
     */
    private void isLiked(Blog blog) {
        UserDTO user = UserHolder.getUser();
        if (user != null) {
            String key = BLOG_LIKED_KEY + blog.getId();
            Double score = stringRedisTemplate.opsForZSet().score(key, user.getId().toString());
            blog.setIsLike(score != null);
        }
    }
}
