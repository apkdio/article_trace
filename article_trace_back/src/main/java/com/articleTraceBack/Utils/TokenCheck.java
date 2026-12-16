package com.articleTraceBack.Utils;

import com.articleTraceBack.constant.RedisKeys;
import com.articleTraceBack.exception.ForbiddenException;
import com.articleTraceBack.exception.NotLoggedInException;
import com.articleTraceBack.exception.SessionExpiredException;
import com.articleTraceBack.mapper.UserMapper;
import com.articleTraceBack.pojo.User;
import com.auth0.jwt.exceptions.TokenExpiredException;
import io.micrometer.common.util.StringUtils;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;
import org.springframework.util.AntPathMatcher;
import org.springframework.web.servlet.AsyncHandlerInterceptor;

import java.util.*;

@Component
// 请求拦截器
// 校验失败一律抛 NotLoggedInException，由 GlobalExceptionHandler 输出 401 + Result JSON——
// 拦截器里直接 setStatus(401) 会得到空 body，前端与调用方要维护两套解析
public class TokenCheck implements AsyncHandlerInterceptor {
    // 规则按 Ant 通配符语义匹配（配置里写 /xxx/**），字面 contains 对带通配符的规则恒不命中
    private static final AntPathMatcher MATCHER = new AntPathMatcher();
    @Value("${spring.tokenCheck.notAllowUrl.writer}")
    private String[] writerNotAllow;
    @Value("${spring.tokenCheck.notAllowUrl.reader}")
    private String[] readerNotAllow;
    /** /reader 下必须登录的接口：评论与点赞 / 收藏；其余 /reader 匿名可读，登录则带上身份 */
    @Value("${spring.tokenCheck.readerLoginUrls}")
    private String[] readerLoginUrls;
    private final JwtUtil jwtUtil;
    private final StringRedisTemplate stringRedisTemplate;
    private final UserMapper userMapper;

    public TokenCheck(JwtUtil jwtUtil, StringRedisTemplate stringRedisTemplate, UserMapper userMapper) {
        this.jwtUtil = jwtUtil;
        this.stringRedisTemplate = stringRedisTemplate;
        this.userMapper = userMapper;
    }

    @Override
    public boolean preHandle(HttpServletRequest request,
                             HttpServletResponse response, Object handler) {
        String uri = request.getRequestURI();
        // 令牌只认 Cookie：它是 HttpOnly 的，脚本拿不到；Authorization 头对同源 JS 完全可见，
        // 留着它就等于给 XSS 留了后门，所以不再兼容旧的头传方式。
        String token = CookieUtil.readToken(request);
        if (uri.matches("/reader/.*")) {
            // 先清除上一次遗留的user信息
            ThreadLocalUtil.remove();
            // 针对 添加评论 、 删除评论 、 点赞 / 收藏  需要登录；其余放行并尽量还原登录身份
            if (!matchesAny(readerLoginUrls, uri)) {
                // 避免登录用户的信息被忽略；令牌身份与库对不上时按匿名处理，不能因为旧 Cookie 拦掉公开阅读
                try {
                    Map<String, Object> userInfo = jwtUtil.parseToken(token);
                    if (userInfo.get("type") != null && identityMatches(userInfo)) {
                        ThreadLocalUtil.set(userInfo);
                    }
                } catch (Exception ignored) {
                }
                return true;
            }
        }
        if (token == null) {
            throw new NotLoggedInException();
        }
        Map<String, Object> userInfo;
        try {
            userInfo = jwtUtil.parseToken(token);
        } catch (TokenExpiredException e) {
            throw new SessionExpiredException();
        } catch (Exception e) {
            // 签名不对 / 结构损坏：当作「未登录」，不是「过期」
            throw new NotLoggedInException();
        }
        if (userInfo.get("type") == null) {
            throw new NotLoggedInException();
        }
        int type = (int) userInfo.get("type");
        // 未知角色一律拒（token 由服务端签发，正常到不了这里）
        if (type != 0 && type != 1 && type != 2) {
            throw new NotLoggedInException();
        }
        if (blocked(uri, type, writerNotAllow, readerNotAllow)) {
            // 身份有效，只是这个角色不允许访问：403，前端不该登出
            throw new ForbiddenException();
        }
        String redisToken;
        try {
            redisToken = stringRedisTemplate.opsForValue().get(RedisKeys.loginToken(userInfo.get("name").toString()));
        } catch (Exception e) {
            // Redis 故障时无法确认会话：按过期处理要求重登，避免误放行
            throw new SessionExpiredException();
        }
        if (StringUtils.isBlank(redisToken) || !redisToken.equals(token)) {
            // 令牌被服务端清掉或被其它设备顶掉：账号还在，会话没了
            throw new SessionExpiredException();
        }
        // 签名与 Redis 都过了还要和库对一次：删号 / 改角色后旧令牌里的身份不可信，按会话过期处理
        boolean identityOk;
        try {
            identityOk = identityMatches(userInfo);
        } catch (Exception e) {
            throw new SessionExpiredException();
        }
        if (!identityOk) {
            throw new SessionExpiredException();
        }
        ThreadLocalUtil.set(userInfo);
        return true;
    }

    /** JWT 里的 id / type 是否与库中当前用户一致（name 即登录名，Redis 令牌键也是按它存的） */
    private boolean identityMatches(Map<String, Object> userInfo) {
        Object name = userInfo.get("name");
        Object id = userInfo.get("id");
        Object type = userInfo.get("type");
        if (name == null || !(id instanceof Number) || !(type instanceof Number)) {
            return false;
        }
        User user = userMapper.findAuthIdentityByUsername(name.toString());
        if (user == null || user.getId() == null) {
            return false;
        }
        return user.getId().intValue() == ((Number) id).intValue()
                && user.getType() == ((Number) type).intValue();
    }

    /**
     * 角色拦截判定（纯函数以便矩阵用例直测）：作者只被作者表拦，读者被两张表的并集拦，站长不拦。
     * 前端 router/index.js 的 beforeEach（meta.roles）维护着同一份入口分级——改这里或 notAllowUrl 时
     * 必须同步前端 meta 与 TokenCheckTest 矩阵，三处口径一致，否则出现「页面放行、接口 401」或反向闪跳。
     */
    static boolean blocked(String uri, int type, String[] writerNotAllow, String[] readerNotAllow) {
        if (type == 1) {
            return matchesAny(writerNotAllow, uri);
        }
        if (type == 2) {
            return matchesAny(writerNotAllow, uri) || matchesAny(readerNotAllow, uri);
        }
        return false;
    }

    private static boolean matchesAny(String[] patterns, String uri) {
        for (String pattern : patterns) {
            if (MATCHER.match(pattern, uri)) {
                return true;
            }
        }
        return false;
    }

    // 异步（SSE 等）请求开始并发处理后及时清理，避免 ThreadLocal 随线程回池悬挂
    @Override
    public void afterConcurrentHandlingStarted(HttpServletRequest request,
                                               HttpServletResponse response, Object handler) {
        ThreadLocalUtil.remove();
    }

    // 完成会话后销毁ThreadLocalUtil存储的变量
    @Override
    public void afterCompletion(HttpServletRequest request,
                                HttpServletResponse response, Object handler, Exception ex) {
        ThreadLocalUtil.remove();
    }
}
