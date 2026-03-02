package com.hmdp.service;

import com.hmdp.dto.Result;
import com.hmdp.dto.UserDTO;
import com.hmdp.entity.Blog;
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
public interface IBlogService extends IService<Blog> {

    /**
     * 查询热门博客
     * @param current 当前页
     * @return 热门博客列表
     */
    List<Blog> queryHotBlog(Integer current);

    /**
     * 根据 id 查询博客详情
     * @param id 博客id
     * @return 结果
     */
    Blog queryBlogById(Long id);

    /**
     * 点赞博客
     * @param id 博客id
     */
    void likeBlog(Long id);

    /**
     * 根据id查询博客点赞排行榜前五用户
     * @param id 博客id
     * @return 点赞数量及状态
     */
    List<UserDTO> queryBlogLikesById(Long id);

    /**
     * 保存博文
     * @param blog 博文信息
     * @return 博文id
     */
    void saveBlog(Blog blog);

    /**
     * 查询关注用户的博文
     * @param minScore 上次查询的最小时间戳
     * @param offset 偏移量
     * @return 结果
     */
    Object queryBlogOfFollow(Long minScore, Integer offset);
}
