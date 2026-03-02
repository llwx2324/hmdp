package com.hmdp.config;

import com.hmdp.interceptor.LoginInterceptor;
import com.hmdp.interceptor.RefreshTokenInterceptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

@Configuration
public class MVCConfig implements WebMvcConfigurer {

    @Autowired
    private StringRedisTemplate stringRedisTemplate;

    /**
     * 添加拦截器，使拦截器生效
     * @param registry
     */
    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        // order表示拦截器的执行顺序，数值越小优先级越高: 先执行刷新token拦截器，再执行登录拦截器
        registry.addInterceptor(new RefreshTokenInterceptor(stringRedisTemplate)).addPathPatterns("/**").order(0);
        registry.addInterceptor(new LoginInterceptor())
                .excludePathPatterns(
                        "/user/code",    // 获取验证码
                        "/user/login",   // 登录
                        "/shop/**",      // 店铺相关接口
                        "/voucher/**",   // 代金券相关接口
                        "/upload/**",    // 上传相关接口
                        "/blog/hot",     // 热门博客
                        "/blog/{id}",    // 根据id查询博客
                        "/shop-type/**", // 店铺类型相关接口
                        "/voucher-order/**" // 订单相关接口
                ) // 排除不需要拦截的路径
                .addPathPatterns("/**").order(1); // 拦截所有路径
    }
}
