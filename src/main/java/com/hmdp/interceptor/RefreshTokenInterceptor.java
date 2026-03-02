package com.hmdp.interceptor;

import cn.hutool.core.bean.BeanUtil;
import com.hmdp.dto.UserDTO;
import com.hmdp.utils.UserHolder;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.web.servlet.HandlerInterceptor;

import java.util.concurrent.TimeUnit;

import static com.hmdp.utils.RedisConstants.LOGIN_TOKEN_KEY;
import static com.hmdp.utils.RedisConstants.LOGIN_TOKEN_TTL;


/**
 * 刷新token有效期的拦截器: 拦截所有请求包括不需要验证登录状态的请求，为了防止下次有要验证登录状态的请求时，token过期
 */
public class RefreshTokenInterceptor implements HandlerInterceptor {

    private StringRedisTemplate stringRedisTemplate;

    public RefreshTokenInterceptor(StringRedisTemplate stringRedisTemplate) {
        this.stringRedisTemplate = stringRedisTemplate;
    }

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) throws Exception {
//        // 1. 获取用户
//        UserDTO user = (UserDTO) request.getSession().getAttribute("user");
//        // 2. 判断用户是否存在
//        if (user == null) {
//            // 3. 不存在，拦截，返回401状态码
//            response.setStatus(401);
//            return false;
//        }

        // 1. 获取请求头中的token
        String token = request.getHeader("authorization");
        if (token == null || token.isEmpty()) {
            return true;
        }
        // 3. token存在，从redis中获取用户
        String key = LOGIN_TOKEN_KEY + token;
        UserDTO user = BeanUtil.fillBeanWithMap(
                stringRedisTemplate.opsForHash().entries(key),
                new UserDTO(),
                false
        );
        if (user.getId() == null) {
            return true;
        }

        // 4. 存在，保存用户信息到ThreadLocal
        UserHolder.saveUser(user);

        // 5. 刷新token有效期
        stringRedisTemplate.expire(key,LOGIN_TOKEN_TTL, TimeUnit.MINUTES);

        // 6. 放行
        return true;
    }

    @Override
    public void afterCompletion(HttpServletRequest request, HttpServletResponse response, Object handler, Exception ex) throws Exception {
        // 移除用户
        UserHolder.removeUser();
    }
}
