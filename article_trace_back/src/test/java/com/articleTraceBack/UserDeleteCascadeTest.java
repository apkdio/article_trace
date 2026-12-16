package com.articleTraceBack;

import com.articleTraceBack.constant.RedisKeys;
import com.articleTraceBack.Service.UserService;
import com.articleTraceBack.mapper.AuthorApplyMapper;
import com.articleTraceBack.mapper.UserMapper;
import com.articleTraceBack.pojo.AuthorApply;
import com.articleTraceBack.pojo.User;
import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.UpdateWrapper;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.redis.core.StringRedisTemplate;

import java.time.LocalDateTime;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import com.articleTraceBack.constant.ApplyStatus;

/**
 * 注销用户时，其作者申请应被一并清理（否则会留下没有对应用户的悬挂记录）。
 *
 * <pre>mvn test -Dtest=UserDeleteCascadeTest</pre>
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.NONE,
        properties = "notification.mail.enabled=false")
public class UserDeleteCascadeTest {

    @Autowired
    private UserService userService;

    @Autowired
    private UserMapper userMapper;

    @Autowired
    private AuthorApplyMapper applyMapper;

    @Autowired
    private StringRedisTemplate stringRedisTemplate;

    @Test
    public void testDeleteUserRemovesAuthorApplies() {
        String username = "ud" + (System.currentTimeMillis() % 100000000L);
        User user = new User();
        user.setUsername(username);
        user.setNickname("注销测试");
        user.setPassword("x");
        user.setEmail(username + "@example.invalid");  // email 非空且唯一（uk_email）
        user.setType(2);
        user.setCreateTime(LocalDateTime.now());
        userMapper.insert(user);
        Integer userId = user.getId();

        // 造两条申请（一条待审、一条已拒绝）
        for (int status : new int[]{ApplyStatus.PENDING, ApplyStatus.REJECTED}) {
            AuthorApply apply = new AuthorApply();
            apply.setUserId(userId);
            apply.setReason("注销级联测试");
            apply.setStatus(status);
            apply.setCreateTime(LocalDateTime.now());
            applyMapper.insert(apply);
        }

        QueryWrapper<AuthorApply> countWrapper = new QueryWrapper<>();
        countWrapper.eq("user_id", userId);
        assertEquals(2L, applyMapper.selectCount(countWrapper).longValue(), "前置：应有 2 条申请");

        userService.deleteUser(userId);

        assertEquals(0L, applyMapper.selectCount(countWrapper).longValue(), "注销后其作者申请应一并删除");
    }

    /** 注销必须连带清掉 Redis 令牌，否则旧 Cookie 在 JWT 有效期内仍能通过双校验（bugs_report P0-6） */
    @Test
    public void testDeleteUserClearsRedisToken() {
        String username = "udt" + (System.currentTimeMillis() % 100000000L);
        User user = new User();
        user.setUsername(username);
        user.setNickname("注销清令牌测试");
        user.setPassword("x");
        user.setEmail(username + "@example.invalid");
        user.setType(2);
        user.setCreateTime(LocalDateTime.now());
        userMapper.insert(user);

        stringRedisTemplate.opsForValue().set(RedisKeys.loginToken(username), "token-to-be-cleared");

        userService.deleteUser(user.getId());
        assertNull(stringRedisTemplate.opsForValue().get(RedisKeys.loginToken(username)), "注销后 Redis 令牌应被清除");
    }

    /** DATA-2：注销按库中最新登录名清 Redis 令牌（调用方若先读到旧用户名也不会清错键） */
    @Test
    public void testDeleteUserClearsLatestUsernameToken() {
        String username = "udr" + (System.currentTimeMillis() % 100000000L);
        String newUsername = username + "n";
        User user = new User();
        user.setUsername(username);
        user.setNickname("注销改名测试");
        user.setPassword("x");
        user.setEmail(newUsername + "@example.invalid");
        user.setType(2);
        user.setCreateTime(LocalDateTime.now());
        userMapper.insert(user);

        UpdateWrapper<User> rename = new UpdateWrapper<>();
        rename.eq("id", user.getId()).set("username", newUsername);
        userMapper.update(null, rename);
        stringRedisTemplate.opsForValue().set(RedisKeys.loginToken(newUsername), "token-to-be-cleared");

        userService.deleteUser(user.getId());
        assertNull(userMapper.selectById(user.getId()));
        assertNull(stringRedisTemplate.opsForValue().get(RedisKeys.loginToken(newUsername)),
                "注销应按库中最新登录名清掉 Redis 令牌");
    }
}
