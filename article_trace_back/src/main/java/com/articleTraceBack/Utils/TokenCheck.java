package com.articleTraceBack.Utils;

import com.articleTraceBack.annotation.AllowAnonymous;
import com.articleTraceBack.annotation.RequireRole;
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
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.AsyncHandlerInterceptor;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 请求拦截器：只负责认证（JWT → Redis 令牌 → 库中身份），通过后写入 ThreadLocal。
 * 接口是否公开、需要什么角色由 Controller 方法上的注解决定：
 * 无注解 = 需要登录（不限角色），{@link AllowAnonymous} = 公开，{@link RequireRole} = 登录且角色在列表内。
 * 校验失败一律抛异常，由 GlobalExceptionHandler 输出 401/403 + Result JSON——拦截器里直接 setStatus 会得到空 body。
 */
@Component
public class TokenCheck implements AsyncHandlerInterceptor {

    private static final Logger log = LoggerFactory.getLogger(TokenCheck.class);
    /** 身份核对结果的短缓存：避免每个带 Cookie 的请求都查一次 user 表 */
    private static final long IDENTITY_CACHE_TTL_MILLIS = 60_000L;
    private static final int IDENTITY_CACHE_PRUNE_THRESHOLD = 1024;

    private final JwtUtil jwtUtil;
    private final StringRedisTemplate stringRedisTemplate;
    private final UserMapper userMapper;
    private final Map<String, CachedIdentity> identityCache = new ConcurrentHashMap<>();

    public TokenCheck(JwtUtil jwtUtil, StringRedisTemplate stringRedisTemplate, UserMapper userMapper) {
        this.jwtUtil = jwtUtil;
        this.stringRedisTemplate = stringRedisTemplate;
        this.userMapper = userMapper;
    }

    /** 令牌校验结果：OK 已还原身份；NONE 无令牌/签名无效；EXPIRED 过期或被撤销（401 + expired=true） */
    private enum AuthState {OK, NONE, EXPIRED}

    /** 缓存中的库身份（id / type），与 JWT 声明一致时才能省掉回表核对 */
    private record CachedIdentity(int id, int type, long expiresAt) {
        boolean matches(int id, int type) {
            return this.id == id && this.type == type;
        }

        boolean expired(long now) {
            return now >= expiresAt;
        }
    }

    @Override
    public boolean preHandle(HttpServletRequest request,
                             HttpServletResponse response, Object handler) {
        // 先清除上一次遗留的user信息
        ThreadLocalUtil.remove();
        // 令牌只认 Cookie：它是 HttpOnly 的，脚本拿不到；Authorization 头对同源 JS 完全可见，
        // 留着它就等于给 XSS 留了后门，所以不再兼容旧的头传方式。
        AuthState state = authenticate(CookieUtil.readToken(request));

        if (!(handler instanceof HandlerMethod method)) {
            return true;
        }
        if (method.hasMethodAnnotation(AllowAnonymous.class)) {
            // 公开接口：令牌无效/过期也按匿名放行，不能因为旧 Cookie 拦掉公开阅读
            return true;
        }
        CurrentUser.Session session = CurrentUser.optional();
        if (session == null) {
            if (state == AuthState.EXPIRED) {
                throw new SessionExpiredException();
            }
            throw new NotLoggedInException();
        }
        RequireRole requireRole = method.getMethodAnnotation(RequireRole.class);
        if (requireRole != null && !hasRole(requireRole.value(), session.type())) {
            // 身份有效，只是这个角色不允许访问：403，前端不该登出
            throw new ForbiddenException();
        }
        return true;
    }

    /**
     * 尝试认证：JWT 解析 → Redis 令牌比对 → 库中 id/type 核对，全部通过才写入 ThreadLocal。
     * 失败不抛异常，只返回状态供上层决定（公开接口按匿名，受保护接口按 401）。
     */
    private AuthState authenticate(String token) {
        if (token == null) {
            return AuthState.NONE;
        }
        Map<String, Object> userInfo;
        try {
            userInfo = jwtUtil.parseToken(token);
        } catch (TokenExpiredException e) {
            return AuthState.EXPIRED;
        } catch (Exception e) {
            // 签名不对 / 结构损坏：当作「未登录」，不是「过期」
            return AuthState.NONE;
        }
        Object name = userInfo.get("name");
        Object type = userInfo.get("type");
        if (name == null || !(type instanceof Number)) {
            return AuthState.NONE;
        }
        int userType = ((Number) type).intValue();
        // 未知角色一律拒（token 由服务端签发，正常到不了这里）
        if (userType != CurrentUser.ROLE_MASTER && userType != CurrentUser.ROLE_AUTHOR
                && userType != CurrentUser.ROLE_READER) {
            return AuthState.NONE;
        }
        String redisToken;
        try {
            redisToken = stringRedisTemplate.opsForValue().get(RedisKeys.loginToken(name.toString()));
        } catch (Exception e) {
            // Redis 故障时无法确认会话：按过期处理要求重登，避免误放行
            return AuthState.EXPIRED;
        }
        if (StringUtils.isBlank(redisToken) || !redisToken.equals(token)) {
            // 令牌被服务端清掉（登出 / 改密）或被其它设备顶掉：账号还在，会话没了
            return AuthState.EXPIRED;
        }
        Object rawId = userInfo.get("id");
        if (!(rawId instanceof Number)) {
            return AuthState.EXPIRED;
        }
        int userId = ((Number) rawId).intValue();
        String username = name.toString();
        long now = System.currentTimeMillis();
        CachedIdentity cached = identityCache.get(username);
        if (cached != null && !cached.expired(now) && cached.matches(userId, userType)) {
            ThreadLocalUtil.set(userInfo);
            return AuthState.OK;
        }
        // 签名与 Redis 都过了还要和库对一次：删号 / 改角色后旧令牌里的身份不可信，按会话过期处理
        boolean identityOk;
        try {
            identityOk = identityMatches(userInfo);
        } catch (Exception e) {
            // 数据库瞬时不可用：JWT 已验签且 Redis 令牌匹配，降级信任令牌身份，避免把在线用户判过期或公开页静默变匿名
            log.warn("identity lookup failed, fallback to token identity: username={}", username, e);
            cacheIdentity(username, userId, userType, now);
            ThreadLocalUtil.set(userInfo);
            return AuthState.OK;
        }
        if (!identityOk) {
            identityCache.remove(username);
            return AuthState.EXPIRED;
        }
        cacheIdentity(username, userId, userType, now);
        ThreadLocalUtil.set(userInfo);
        return AuthState.OK;
    }

    private void cacheIdentity(String username, int id, int type, long now) {
        if (identityCache.size() > IDENTITY_CACHE_PRUNE_THRESHOLD) {
            identityCache.entrySet().removeIf(entry -> entry.getValue().expired(now));
        }
        identityCache.put(username, new CachedIdentity(id, type, now + IDENTITY_CACHE_TTL_MILLIS));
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

    private static boolean hasRole(int[] allowed, int type) {
        for (int role : allowed) {
            if (role == type) {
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
