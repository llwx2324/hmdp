package com.hmdp.service.impl;

import cn.hutool.core.bean.BeanUtil;
import cn.hutool.core.lang.UUID;
import cn.hutool.core.util.RandomUtil;
import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import com.hmdp.dto.LoginFormDTO;
import com.hmdp.dto.Result;
import com.hmdp.dto.UserDTO;
import com.hmdp.entity.User;
import com.hmdp.mapper.UserMapper;
import com.hmdp.service.IUserService;
import com.hmdp.utils.RegexUtils;
import com.hmdp.utils.SystemConstants;
import com.hmdp.utils.UserHolder;
import jakarta.servlet.http.HttpSession;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.redis.connection.BitFieldSubCommands;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.concurrent.TimeUnit;

import static com.hmdp.utils.RedisConstants.*;
import static com.hmdp.utils.SystemConstants.USER_NICK_NAME_PREFIX;

/**
 * <p>
 * 服务实现类
 * </p>
 *
 * @author 虎哥
 * @since 2021-12-22
 */
@Service
@Slf4j
public class UserServiceImpl extends ServiceImpl<UserMapper, User> implements IUserService {

    @Autowired
    private StringRedisTemplate stringRedisTemplate;

    /**
     * 发送手机验证码
     * @param phone 手机号
     * @param session 会话
     * @return
     */
    @Override
    public Result sendCode(String phone, HttpSession session) {
        // 1. 校验手机号
        if(RegexUtils.isPhoneInvalid(phone)){
            return Result.fail("手机号格式错误！");
        }
        // 2. 生成验证码
        String code = RandomUtil.randomNumbers(6);
//        // 3. 保存验证码到session
//        session.setAttribute("code",code);
        // 3.保存验证码到redis并设置有效期
        stringRedisTemplate.opsForValue().set(LOGIN_CODE_KEY + phone, code, LOGIN_CODE_TTL, TimeUnit.MINUTES);
        // 4. 发送验证码
        log.debug("发送短信验证码成功，验证码：{}",code);
        // 返回ok
        return Result.ok();
    }

    /**
     * 登录功能
     *
     * @param loginForm 登录参数，包含手机号、验证码；或者手机号、密码
     * @param session   会话
     * @return 结果
     */
    @Override
    public Result login(LoginFormDTO loginForm, HttpSession session) {
        // 1. 校验手机号
        String phone = loginForm.getPhone();
        if(RegexUtils.isPhoneInvalid(phone)) {
            return Result.fail("手机号格式错误！");
        }
//        // 2. 校验验证码（从session中获取）
//        Object cacheCode = session.getAttribute("code");
//        String code = loginForm.getCode();
//        if(cacheCode == null || !cacheCode.toString().equals(code)) {
//            return Result.fail("验证码错误！");
//        }

        // 2. 校验验证码（从redis中获取）
        String cacheCode = stringRedisTemplate.opsForValue().get(LOGIN_CODE_KEY + phone);
        String code = loginForm.getCode();
        if(cacheCode == null || !cacheCode.equals(code)) {
            return Result.fail("验证码错误！");
        }

        // 3. 查询用户
        User user = query().eq("phone", phone).one();
        // 4. 用户不存在，创建新用户并保存到数据库
        if(user == null) {
            user = createUserWithPhone(phone);
        }
//        // 5. 保存用户到session
//        session.setAttribute("user", BeanUtil.copyProperties(user, UserDTO.class));
//        // 6. 返回登录成功
//        return Result.ok();

        // 5. 保存用户到redis中
        UserDTO userDTO = BeanUtil.copyProperties(user, UserDTO.class);
        // 5.1 生成token作为登录令牌
        String token = UUID.randomUUID().toString(true); // true 参数表示生成的字符串是无连字符的格式
        // 5.2 将UserDTO转为HashMap存储
        String userKey = LOGIN_TOKEN_KEY + token;
        // 5.3 存储
        stringRedisTemplate.opsForHash().put(userKey, "id", userDTO.getId().toString());
        stringRedisTemplate.opsForHash().put(userKey, "nickName", userDTO.getNickName());
        // 5.4 设置token有效期
        stringRedisTemplate.expire(userKey, LOGIN_TOKEN_TTL, TimeUnit.MINUTES);
        // 6. 返回token
        return Result.ok(token);
    }

    /**
     * 签到功能
     */
    @Override
    public void sign() {
        // 获取当前用户id
        Long userId = UserHolder.getUser().getId();
        // 获取当前日期
        LocalDateTime now = LocalDateTime.now();
        // 一个用户的一个月的签到作为一个key
        String keySuffix = now.format(DateTimeFormatter.ofPattern("yyyyMM"));
        // 拼接key
        String key = USER_SIGN_KEY + userId + ":" + keySuffix;
        // 获取今天是本月的第几天
        int dayOfMonth = now.getDayOfMonth();
        // 写入Redis的bitMap中，设置对应位置为1
        stringRedisTemplate.opsForValue().setBit(key, dayOfMonth - 1, true);

    }

    /**
     * 统计连续签到天数
     * @return 连续签到天数
     */
    @Override
    public Integer signCount() {
        // 获取当前用户id
        Long userId = UserHolder.getUser().getId();
        // 获取当前日期
        LocalDateTime now = LocalDateTime.now();
        // 一个用户的一个月的签到作为一个key
        String keySuffix = now.format(DateTimeFormatter.ofPattern("yyyyMM"));
        // 拼接key
        String key = USER_SIGN_KEY + userId + ":" + keySuffix;
        // 获取今天是本月的第几天
        int dayOfMonth = now.getDayOfMonth();
        // 获取本月截止今天为止的所有签到记录，返回的是一个十进制数字
        List<Long> result = stringRedisTemplate.opsForValue().bitField(key,
                // 从第0位开始，获取dayOfMonth位
                BitFieldSubCommands.create()
                        .get(BitFieldSubCommands.BitFieldType.unsigned(dayOfMonth)).valueAt(0));
        if (result == null || result.isEmpty()) {
            return 0;
        }
        // 解析结果
        Long num = result.get(0);
        if (num == null || num == 0) {
            return 0;
        }
        // 统计连续签到天数
        int count = 0;
        while (true) {
            // 让数字与1做与运算，判断最后一位是否为0
            if ((num & 1) == 0) {
                // 如果为0，说明未签到，结束
                break;
            } else {
                // 如果为1，说明已签到，计数器+1
                count++;
            }
            // 把数字右移一位，继续判断下一位
            num >>>= 1;
        }
        return count;
    }

    private User createUserWithPhone(String phone) {
        User user = new User();
        user.setPhone(phone);
        user.setNickName(USER_NICK_NAME_PREFIX + RandomUtil.randomString(10));
        user.setCreateTime(LocalDateTime.now());
        user.setUpdateTime(LocalDateTime.now());
        save(user);
        return user;
    }
}
