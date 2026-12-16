package com.articleTraceBack.Utils;

import com.articleTraceBack.Controller.ArticleController;
import com.articleTraceBack.Controller.UserController;
import com.articleTraceBack.annotation.AllowAnonymous;
import com.articleTraceBack.annotation.RequireRole;
import com.articleTraceBack.constant.RedisKeys;
import com.articleTraceBack.exception.ForbiddenException;
import com.articleTraceBack.exception.NotLoggedInException;
import com.articleTraceBack.exception.SessionExpiredException;
import com.articleTraceBack.mapper.UserMapper;
import com.articleTraceBack.pojo.Comment;
import com.articleTraceBack.pojo.User;
import com.auth0.jwt.exceptions.TokenExpiredException;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.web.method.HandlerMethod;

import java.time.Instant;
import java.util.HashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

/**
 * 拦截规则：默认需要登录，@AllowAnonymous 公开放行，@RequireRole 校验角色；
 * 认证按 JWT → Redis 令牌 → 库中身份三层，任一层失效都按会话过期（公开接口降级匿名）。
 */
class TokenCheckTest {

    /** 测试用控制器：只用来提供带注解的方法元数据 */
    static class DemoController {
        @AllowAnonymous
        public void publicEndpoint() {
        }

        public void loginEndpoint() {
        }

        @RequireRole(CurrentUser.ROLE_MASTER)
        public void masterEndpoint() {
        }

        @RequireRole({CurrentUser.ROLE_MASTER, CurrentUser.ROLE_AUTHOR})
        public void authorEndpoint() {
        }
    }

    @AfterEach
    void clearThreadLocal() {
        ThreadLocalUtil.remove();
    }

    // ---------- 默认需要登录 / @AllowAnonymous ----------

    @Test
    void protectedEndpointsRequireLoginByDefault() {
        TokenCheck check = new TokenCheck(null, null, mock(UserMapper.class));
        for (String method : new String[]{"loginEndpoint", "masterEndpoint", "authorEndpoint"}) {
            assertThrows(NotLoggedInException.class,
                    () -> check.preHandle(request(null), new MockHttpServletResponse(), handler(method)),
                    "未标注接口无令牌应 401: " + method);
        }
    }

    @Test
    void publicEndpointAllowsAnonymous() {
        TokenCheck check = new TokenCheck(null, null, mock(UserMapper.class));
        assertTrue(check.preHandle(request(null), new MockHttpServletResponse(), handler("publicEndpoint")));
        assertNull(CurrentUser.optional());
    }

    @Test
    void publicEndpointRestoresValidIdentity() {
        TokenCheck check = sessionCheck(1, "u", 2, "t", identity(1, 2));
        assertTrue(check.preHandle(request("t"), new MockHttpServletResponse(), handler("publicEndpoint")));
        assertNotNull(CurrentUser.optional());
        assertEquals(2, CurrentUser.optional().type());
    }

    /** 公开接口带过期/被撤销/身份不一致的旧 Cookie：按匿名放行，且不写入身份 */
    @Test
    void publicEndpointIgnoresStaleTokens() {
        JwtUtil expiredJwt = mock(JwtUtil.class);
        given(expiredJwt.parseToken("t")).willThrow(new TokenExpiredException("expired", Instant.now()));
        assertAnonymousPass(new TokenCheck(expiredJwt, mock(StringRedisTemplate.class), mock(UserMapper.class)));

        // Redis 令牌已被清掉（登出/顶号）
        assertAnonymousPass(sessionCheck(1, "u", 1, null, identity(1, 1)));
        // 库中角色已变
        assertAnonymousPass(sessionCheck(1, "u", 1, "t", identity(1, 0)));
        // 签名损坏
        JwtUtil badJwt = mock(JwtUtil.class);
        given(badJwt.parseToken("t")).willThrow(new RuntimeException("bad signature"));
        assertAnonymousPass(new TokenCheck(badJwt, mock(StringRedisTemplate.class), mock(UserMapper.class)));
    }

    @Test
    void threadLocalFromPreviousRequestIsCleared() {
        TokenCheck check = new TokenCheck(null, null, mock(UserMapper.class));
        ThreadLocalUtil.set(new HashMap<>(Map.of("id", 9, "name", "old", "type", 0)));
        assertTrue(check.preHandle(request(null), new MockHttpServletResponse(), handler("publicEndpoint")));
        assertNull(CurrentUser.optional());
    }

    // ---------- 受保护接口的认证语义 ----------

    @Test
    void validSessionPassesProtectedEndpoint() {
        TokenCheck check = sessionCheck(1, "u", 2, "t", identity(1, 2));
        assertTrue(check.preHandle(request("t"), new MockHttpServletResponse(), handler("loginEndpoint")));
        assertEquals(1, CurrentUser.optional().id());
    }

    /** AUTH-1 回归：JWT 有效且库中身份一致，但 Redis 令牌被删：必须 401 + expired，不再放行 */
    @Test
    void revokedRedisTokenIsSessionExpired() {
        TokenCheck missing = sessionCheck(1, "u", 1, null, identity(1, 1));
        assertThrows(SessionExpiredException.class,
                () -> missing.preHandle(request("t"), new MockHttpServletResponse(), handler("loginEndpoint")));

        // 被另一台设备顶掉：Redis 里是别的令牌
        TokenCheck replaced = sessionCheck(1, "u", 1, "other-token", identity(1, 1));
        assertThrows(SessionExpiredException.class,
                () -> replaced.preHandle(request("t"), new MockHttpServletResponse(), handler("loginEndpoint")));
    }

    @Test
    void expiredJwtIsSessionExpired() {
        JwtUtil jwt = mock(JwtUtil.class);
        given(jwt.parseToken("t")).willThrow(new TokenExpiredException("expired", Instant.now()));
        TokenCheck check = new TokenCheck(jwt, mock(StringRedisTemplate.class), mock(UserMapper.class));
        assertThrows(SessionExpiredException.class,
                () -> check.preHandle(request("t"), new MockHttpServletResponse(), handler("loginEndpoint")));
    }

    @Test
    void invalidJwtIsNotLoggedIn() {
        JwtUtil jwt = mock(JwtUtil.class);
        given(jwt.parseToken("t")).willThrow(new RuntimeException("bad signature"));
        TokenCheck check = new TokenCheck(jwt, mock(StringRedisTemplate.class), mock(UserMapper.class));
        assertThrows(NotLoggedInException.class,
                () -> check.preHandle(request("t"), new MockHttpServletResponse(), handler("loginEndpoint")));
    }

    @Test
    void malformedClaimsAreNotLoggedIn() {
        Map<String, Object> noType = new HashMap<>(Map.of("id", 1, "name", "u"));
        TokenCheck check = sessionWithClaims(noType, "t", identity(1, 1));
        assertThrows(NotLoggedInException.class,
                () -> check.preHandle(request("t"), new MockHttpServletResponse(), handler("loginEndpoint")));

        Map<String, Object> unknownRole = new HashMap<>(Map.of("id", 1, "name", "u", "type", 9));
        TokenCheck check2 = sessionWithClaims(unknownRole, "t", identity(1, 9));
        assertThrows(NotLoggedInException.class,
                () -> check2.preHandle(request("t"), new MockHttpServletResponse(), handler("loginEndpoint")));
    }

    @Test
    void identityMismatchIsSessionExpired() {
        for (User dbUser : new User[]{identity(1, 0), null, identity(2, 1)}) {
            TokenCheck check = sessionCheck(1, "u", 1, "t", dbUser);
            assertThrows(SessionExpiredException.class,
                    () -> check.preHandle(request("t"), new MockHttpServletResponse(), handler("loginEndpoint")));
        }
    }

    @Test
    void redisFailureIsSessionExpiredOnProtectedEndpoint() {
        JwtUtil jwt = jwt(1, "u", 1);
        StringRedisTemplate redis = mock(StringRedisTemplate.class);
        @SuppressWarnings("unchecked")
        ValueOperations<String, String> ops = mock(ValueOperations.class);
        given(redis.opsForValue()).willReturn(ops);
        given(ops.get(anyString())).willThrow(new RuntimeException("redis down"));
        TokenCheck check = new TokenCheck(jwt, redis, mock(UserMapper.class));
        assertThrows(SessionExpiredException.class,
                () -> check.preHandle(request("t"), new MockHttpServletResponse(), handler("loginEndpoint")));
    }

    /** AUTH-3：同一会话的身份核对走短 TTL 缓存，不重复回表 */
    @Test
    void identityLookupIsCachedAcrossRequests() {
        UserMapper mapper = mock(UserMapper.class);
        given(mapper.findAuthIdentityByUsername("u")).willReturn(identity(1, 1));
        TokenCheck check = checkWithMapper(jwt(1, "u", 1), mapper);

        assertTrue(check.preHandle(request("t"), new MockHttpServletResponse(), handler("loginEndpoint")));
        ThreadLocalUtil.remove();
        assertTrue(check.preHandle(request("t"), new MockHttpServletResponse(), handler("loginEndpoint")));
        verify(mapper, times(1)).findAuthIdentityByUsername("u");
    }

    /** AUTH-3：数据库抖动不把有效会话判过期，也不让公开页静默变匿名 */
    @Test
    void databaseFailureFallsBackToTokenIdentity() {
        UserMapper mapper = mock(UserMapper.class);
        given(mapper.findAuthIdentityByUsername("u")).willReturn(identity(1, 1));
        TokenCheck cached = checkWithMapper(jwt(1, "u", 1), mapper);
        assertTrue(cached.preHandle(request("t"), new MockHttpServletResponse(), handler("loginEndpoint")));
        ThreadLocalUtil.remove();
        // 已缓存的会话不依赖数据库
        given(mapper.findAuthIdentityByUsername("u")).willThrow(new RuntimeException("db down"));
        assertTrue(cached.preHandle(request("t"), new MockHttpServletResponse(), handler("loginEndpoint")));
        assertEquals(1, CurrentUser.optional().id());
        ThreadLocalUtil.remove();

        // 冷启动遇到 DB 故障：凭已验签且 Redis 匹配的令牌身份放行
        UserMapper brokenMapper = mock(UserMapper.class);
        given(brokenMapper.findAuthIdentityByUsername("u")).willThrow(new RuntimeException("db down"));
        TokenCheck broken = checkWithMapper(jwt(1, "u", 1), brokenMapper);
        assertTrue(broken.preHandle(request("t"), new MockHttpServletResponse(), handler("loginEndpoint")));
        assertEquals(1, CurrentUser.optional().id());
        ThreadLocalUtil.remove();
        assertTrue(broken.preHandle(request("t"), new MockHttpServletResponse(), handler("publicEndpoint")));
        assertNotNull(CurrentUser.optional());
    }

    // ---------- @RequireRole ----------

    @Test
    void roleMismatchIsForbidden() {
        TokenCheck reader = sessionCheck(1, "u", 2, "t", identity(1, 2));
        assertThrows(ForbiddenException.class,
                () -> reader.preHandle(request("t"), new MockHttpServletResponse(), handler("masterEndpoint")));
        assertThrows(ForbiddenException.class,
                () -> reader.preHandle(request("t"), new MockHttpServletResponse(), handler("authorEndpoint")));

        TokenCheck author = sessionCheck(1, "u", 1, "t", identity(1, 1));
        assertThrows(ForbiddenException.class,
                () -> author.preHandle(request("t"), new MockHttpServletResponse(), handler("masterEndpoint")));
        assertTrue(author.preHandle(request("t"), new MockHttpServletResponse(), handler("authorEndpoint")));

        TokenCheck master = sessionCheck(1, "u", 0, "t", identity(1, 0));
        assertTrue(master.preHandle(request("t"), new MockHttpServletResponse(), handler("masterEndpoint")));
        assertTrue(master.preHandle(request("t"), new MockHttpServletResponse(), handler("authorEndpoint")));
    }

    /** 无注解接口不限角色：读者/作者/站长均可访问 */
    @Test
    void defaultLoginEndpointAllowsAnyRole() {
        for (int role : new int[]{CurrentUser.ROLE_MASTER, CurrentUser.ROLE_AUTHOR, CurrentUser.ROLE_READER}) {
            TokenCheck check = sessionCheck(1, "u", role, "t", identity(1, role));
            assertTrue(check.preHandle(request("t"), new MockHttpServletResponse(), handler("loginEndpoint")));
            assertEquals(role, CurrentUser.optional().type());
            ThreadLocalUtil.remove();
        }
    }

    /**
     * 真实接口注解回归（AUTH-1 / AUTH-2）：点赞、发评论、我的收藏都走严格会话，Redis 撤销后旧 Cookie 不再放行；
     * 发评论未登录先在拦截器 401，不会先走到评论开关；公开详情带撤销令牌按匿名放行。
     */
    @Test
    void realEndpointsEnforceStrictSessionAndAnonymousRead() throws Exception {
        ArticleController article = new ArticleController(null, null, null, null, null);
        UserController userController = new UserController(null, null, null, null, null, null, null, null);
        MockHttpServletResponse response = new MockHttpServletResponse();

        HandlerMethod like = new HandlerMethod(article, ArticleController.class.getMethod("like", int.class));
        HandlerMethod addComment = new HandlerMethod(article,
                ArticleController.class.getMethod("addComment", int.class, Comment.class));
        HandlerMethod detail = new HandlerMethod(article, ArticleController.class.getMethod("getArticleById", int.class));
        HandlerMethod favorites = new HandlerMethod(userController,
                UserController.class.getMethod("favorites", int.class, int.class, String.class, Integer.class));

        TokenCheck revoked = sessionCheck(1, "u", 1, null, identity(1, 1));
        assertThrows(SessionExpiredException.class, () -> revoked.preHandle(request("t"), response, like));
        assertThrows(SessionExpiredException.class, () -> revoked.preHandle(request("t"), response, addComment));
        assertThrows(SessionExpiredException.class, () -> revoked.preHandle(request("t"), response, favorites));
        assertTrue(revoked.preHandle(request("t"), response, detail));
        assertNull(CurrentUser.optional());

        TokenCheck anonymous = new TokenCheck(null, null, mock(UserMapper.class));
        assertThrows(NotLoggedInException.class, () -> anonymous.preHandle(request(null), response, addComment));
        assertThrows(NotLoggedInException.class, () -> anonymous.preHandle(request(null), response, favorites));
    }

    // ---------- helper ----------

    private void assertAnonymousPass(TokenCheck check) {
        assertTrue(check.preHandle(request("t"), new MockHttpServletResponse(), handler("publicEndpoint")));
        assertNull(CurrentUser.optional(), "失效令牌不应写入身份");
        ThreadLocalUtil.remove();
    }

    private HandlerMethod handler(String methodName) {
        try {
            return new HandlerMethod(new DemoController(), DemoController.class.getMethod(methodName));
        } catch (NoSuchMethodException e) {
            throw new IllegalStateException(e);
        }
    }

    private MockHttpServletRequest request(String token) {
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/demo");
        if (token != null) {
            request.setCookies(new Cookie("article_trace_token", token));
        }
        return request;
    }

    private User identity(int id, int type) {
        User u = new User();
        u.setId(id);
        u.setType(type);
        return u;
    }

    private JwtUtil jwt(int id, String name, int type) {
        JwtUtil jwt = mock(JwtUtil.class);
        Map<String, Object> claims = new HashMap<>();
        claims.put("id", id);
        claims.put("name", name);
        claims.put("type", type);
        given(jwt.parseToken("t")).willReturn(claims);
        return jwt;
    }

    /** 会话链路：JWT 有效、Redis 令牌为 redisToken（null 表示已被清掉）、库中身份为 dbUser */
    private TokenCheck sessionCheck(int id, String name, int type, String redisToken, User dbUser) {
        return build(jwt(id, name, type), name, redisToken, dbUser);
    }

    private TokenCheck sessionWithClaims(Map<String, Object> claims, String redisToken, User dbUser) {
        JwtUtil jwt = mock(JwtUtil.class);
        given(jwt.parseToken("t")).willReturn(claims);
        return build(jwt, claims.get("name"), redisToken, dbUser);
    }

    @SuppressWarnings("unchecked")
    private TokenCheck checkWithMapper(JwtUtil jwt, UserMapper mapper) {
        StringRedisTemplate redis = mock(StringRedisTemplate.class);
        ValueOperations<String, String> ops = mock(ValueOperations.class);
        given(redis.opsForValue()).willReturn(ops);
        given(ops.get(RedisKeys.loginToken("u"))).willReturn("t");
        return new TokenCheck(jwt, redis, mapper);
    }

    @SuppressWarnings("unchecked")
    private TokenCheck build(JwtUtil jwt, Object name, String redisToken, User dbUser) {
        StringRedisTemplate redis = mock(StringRedisTemplate.class);
        ValueOperations<String, String> ops = mock(ValueOperations.class);
        given(redis.opsForValue()).willReturn(ops);
        if (redisToken != null && name != null) {
            given(ops.get(RedisKeys.loginToken(name.toString()))).willReturn(redisToken);
        }
        UserMapper mapper = mock(UserMapper.class);
        if (dbUser != null && name != null) {
            given(mapper.findAuthIdentityByUsername(name.toString())).willReturn(dbUser);
        }
        return new TokenCheck(jwt, redis, mapper);
    }
}
