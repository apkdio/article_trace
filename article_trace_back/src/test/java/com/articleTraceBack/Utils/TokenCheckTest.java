package com.articleTraceBack.Utils;

import com.articleTraceBack.constant.RedisKeys;
import com.articleTraceBack.exception.ForbiddenException;
import com.articleTraceBack.exception.NotLoggedInException;
import com.articleTraceBack.exception.SessionExpiredException;
import com.articleTraceBack.mapper.UserMapper;
import com.articleTraceBack.pojo.User;
import com.auth0.jwt.exceptions.TokenExpiredException;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.util.AntPathMatcher;
import org.yaml.snakeyaml.Yaml;

import java.io.InputStream;
import java.time.Instant;
import java.util.HashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.mock;

/**
 * 拦截矩阵：规则从测试配置原样加载（与主配置、容器配置同值），URI 取前端 src/api 的真实调用面。
 * 改拦截面要同步三份配置与这里的期望。
 */
class TokenCheckTest {
    private static String[] writerRules;
    private static String[] readerRules;
    private static String[] readerLoginRules;

    @BeforeAll
    @SuppressWarnings("unchecked")
    static void loadRules() throws Exception {
        try (InputStream in = TokenCheckTest.class.getResourceAsStream("/application.yml")) {
            assertNotNull(in, "测试配置 application.yml 必须在 classpath 上");
            Map<String, Object> root = new Yaml().load(in);
            Map<String, Object> spring = (Map<String, Object>) root.get("spring");
            Map<String, Object> notAllow =
                    (Map<String, Object>) ((Map<String, Object>) spring.get("tokenCheck")).get("notAllowUrl");
            writerRules = ((String) notAllow.get("writer")).split(",");
            readerRules = ((String) notAllow.get("reader")).split(",");
            readerLoginRules = ((String) ((Map<String, Object>) spring.get("tokenCheck"))
                    .get("readerLoginUrls")).split(",");
        }
    }

    /** 作者的写作与自助接口，一条都不能被拦 */
    @Test
    void writersCanUseAuthorEndpoints() {        for (String uri : new String[]{
                "/article/list", "/article/add", "/article/update/12", "/article/delete",
                "/category", "/category/add", "/category/update/3", "/category/delete/3",
                "/applyAuthor", "/applyAuthor/mine", "/avatar/mine", "/report",
                "/notification/list", "/notification/unreadCount", "/notification/readAll",
                "/user/userInfo", "/user/update", "/user/updatePass",
                "/user/nowLogo", "/user/updateUserLogo", "/user/removeUserLogo"}) {
            assertFalse(TokenCheck.blocked(uri, 1, writerRules, readerRules), "作者应放行: " + uri);
        }
    }

    /** 站长专属接口对作者全关（含各类 manage 子路径与 /review/summary） */
    @Test
    void writersAreBlockedFromMasterEndpoints() {
        for (String uri : new String[]{
                "/user/accountManage", "/user/articleManage", "/user/delete", "/user/changeType",
                "/article/assess", "/article/manageArticles", "/article/count",
                "/applyAuthor/manage/list", "/applyAuthor/manage/pendingCount", "/applyAuthor/manage/review/3",
                "/avatar/manage/list", "/avatar/manage/pendingCount", "/avatar/manage/review/2",
                "/profile/manage/list", "/profile/manage/pendingCount", "/profile/manage/review/7",
                "/report/manage/list", "/report/manage/pendingCount", "/report/manage/handle/9",
                "/review/summary"}) {
            assertTrue(TokenCheck.blocked(uri, 1, writerRules, readerRules), "作者应被拦: " + uri);
        }
    }

    /** 读者被拦的范围 = 作者的拦截面 ∪ 写作接口 */
    @Test
    void readersAreBlockedFromAuthorAndMasterEndpoints() {
        for (String uri : new String[]{
                "/category", "/category/add", "/category/detail/2",
                "/article/list", "/article/add", "/article/update/12",
                "/article/delete", "/article/count",
                "/article/assess", "/article/manageArticles",
                "/user/accountManage", "/user/delete", "/user/changeType",
                "/review/summary", "/report/manage/list", "/applyAuthor/manage/list"}) {
            assertTrue(TokenCheck.blocked(uri, 2, writerRules, readerRules), "读者应被拦: " + uri);
        }
    }

    /** 读者的阅读与自助接口不受影响（/reader 只读匿名放行，登录动作走 excludeUrls） */
    @Test
    void readersCanUsePublicAndSelfServiceEndpoints() {
        for (String uri : new String[]{
                "/reader/getArticles", "/reader/article/3", "/reader/article/hotArticles", "/reader/comments",
                "/reader/writerInfo", "/reader/masterInfo", "/reader/addComment", "/reader/deleteComment",
                "/reader/like/3", "/reader/favorite/3", "/reader/favorites",
                "/user/userInfo", "/user/update", "/user/updatePass",
                "/user/nowLogo", "/user/updateUserLogo", "/user/removeUserLogo",
                "/applyAuthor", "/applyAuthor/mine", "/avatar/mine", "/report",
                "/notification/list", "/notification/unreadCount",
                "/user/captcha", "/user/login", "/user/register"}) {
            assertFalse(TokenCheck.blocked(uri, 2, writerRules, readerRules), "读者应放行: " + uri);
        }
    }

    /** 站长不受任何拦截 */
    @Test
    void mastersAreNotBlocked() {
        for (String uri : new String[]{
                "/user/accountManage", "/user/delete", "/user/changeType",
                "/article/assess", "/article/manageArticles", "/article/count",
                "/article/add", "/article/list",
                "/category", "/category/add", "/review/summary",
                "/applyAuthor/manage/review/1", "/avatar/manage/review/2"}) {
            assertFalse(TokenCheck.blocked(uri, 0, writerRules, readerRules), "站长应放行: " + uri);
        }
    }

    /** 通配符语义：/xxx/** 必须同时命中 /xxx 本身；字面量拦不住子路径 */
    @Test
    void wildcardRulesMatchRealUris() {
        AntPathMatcher matcher = new AntPathMatcher();
        assertTrue(matcher.match("/user/delete/**", "/user/delete"));
        assertTrue(matcher.match("/category/**", "/category"));
        assertFalse(matcher.match("/review", "/review/summary"));
        assertTrue(matcher.match("/review/**", "/review/summary"));
        assertTrue(matcher.match("/applyAuthor/manage/**", "/applyAuthor/manage/review/3"));
    }

    /** 没有令牌：抛 NotLoggedInException，由全局处理器输出 401 + Result，而不是拦截器自己写空 body */
    @Test
    void missingTokenThrowsNotLoggedIn() {
        TokenCheck check = new TokenCheck(null, null, mock(UserMapper.class));
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/article/list");
        assertThrows(NotLoggedInException.class,
                () -> check.preHandle(request, new MockHttpServletResponse(), new Object()));
    }

    /** 点赞 / 收藏 / 我的收藏未登录直接 401；公开阅读接口仍匿名放行 */
    @Test
    void readerInteractionRequiresLogin() {
        TokenCheck check = new TokenCheck(null, null, mock(UserMapper.class));
        ReflectionTestUtils.setField(check, "readerLoginUrls", readerLoginRules);
        for (String uri : new String[]{"/reader/like/3", "/reader/favorite/3", "/reader/favorites"}) {
            MockHttpServletRequest request = new MockHttpServletRequest("GET", uri);
            assertThrows(NotLoggedInException.class,
                    () -> check.preHandle(request, new MockHttpServletResponse(), new Object()),
                    "未登录应被拦: " + uri);
        }
        MockHttpServletRequest publicRead = new MockHttpServletRequest("GET", "/reader/article/3");
        assertTrue(check.preHandle(publicRead, new MockHttpServletResponse(), new Object()),
                "公开详情仍应匿名放行");
    }

    /** JWT 本身过期：会话过期（401 + expired=true），不是「未登录」 */
    @Test
    void expiredJwtIsSessionExpired() {
        JwtUtil jwt = mock(JwtUtil.class);
        given(jwt.parseToken("t")).willThrow(new TokenExpiredException("expired", Instant.now()));
        TokenCheck check = new TokenCheck(jwt, mock(StringRedisTemplate.class), mock(UserMapper.class));
        assertThrows(SessionExpiredException.class,
                () -> check.preHandle(request("/article/list", "t"), new MockHttpServletResponse(), new Object()));
    }

    /** JWT 有效但 Redis 里的令牌没了：被顶号 / 服务端清理，按会话过期处理 */
    @Test
    void tokenMissingInRedisIsSessionExpired() {
        TokenCheck check = withRules(validJwt(), "");
        assertThrows(SessionExpiredException.class,
                () -> check.preHandle(request("/article/list", "t"), new MockHttpServletResponse(), new Object()));
    }

    /** 身份有效但角色不允许：403 的来源，不是会话过期 */
    @Test
    void roleBlockedIsForbidden() {
        TokenCheck check = withRules(validJwt(), "/user/delete/**");
        assertThrows(ForbiddenException.class,
                () -> check.preHandle(request("/user/delete", "t"), new MockHttpServletResponse(), new Object()));
    }

    /** 身份与库一致时放行，并写入 ThreadLocal */
    @Test
    void matchingIdentityPassesAndSetsThreadLocal() {
        TokenCheck check = withValidSession(currentIdentity(1, 1));
        try {
            assertTrue(check.preHandle(request("/article/list", "t"), new MockHttpServletResponse(), new Object()));
            assertEquals(1, CurrentUser.optional().id());
        } finally {
            ThreadLocalUtil.remove();
        }
    }

    /** 库中角色已变 / 用户已删 / id 对不上：JWT 里的旧身份不可信，按会话过期 401 */
    @Test
    void identityMismatchIsSessionExpired() {
        for (User dbUser : new User[]{currentIdentity(1, 0), null, currentIdentity(2, 1)}) {
            TokenCheck check = withValidSession(dbUser);
            assertThrows(SessionExpiredException.class,
                    () -> check.preHandle(request("/article/list", "t"), new MockHttpServletResponse(), new Object()),
                    "身份与库不一致应按会话过期处理");
        }
    }

    /** 公开阅读接口遇到身份不一致的旧 Cookie：按匿名放行，不能把人拦在文章页外 */
    @Test
    void optionalReaderDropsMismatchedIdentity() {
        TokenCheck mismatched = withValidSession(currentIdentity(1, 0));
        try {
            assertTrue(mismatched.preHandle(request("/reader/article/3", "t"),
                    new MockHttpServletResponse(), new Object()));
            assertNull(CurrentUser.optional(), "身份对不上时不写入 ThreadLocal");

            TokenCheck matched = withValidSession(currentIdentity(1, 1));
            assertTrue(matched.preHandle(request("/reader/article/3", "t"),
                    new MockHttpServletResponse(), new Object()));
            assertEquals(1, CurrentUser.optional().id());
        } finally {
            ThreadLocalUtil.remove();
        }
    }

    private JwtUtil validJwt() {
        JwtUtil jwt = mock(JwtUtil.class);
        given(jwt.parseToken("t")).willReturn(new HashMap<>(Map.of("id", 1, "name", "u", "type", 1)));
        return jwt;
    }

    @SuppressWarnings("unchecked")
    private TokenCheck withRules(JwtUtil jwt, String writerRule) {
        StringRedisTemplate redis = mock(StringRedisTemplate.class);
        ValueOperations<String, String> ops = mock(ValueOperations.class);
        given(redis.opsForValue()).willReturn(ops);
        TokenCheck check = new TokenCheck(jwt, redis, mock(UserMapper.class));
        ReflectionTestUtils.setField(check, "writerNotAllow",
                writerRule.isEmpty() ? new String[]{} : new String[]{writerRule});
        ReflectionTestUtils.setField(check, "readerNotAllow", new String[]{});
        return check;
    }

    /** 会话完整链路：JWT 可解析、Redis 令牌匹配，库中身份由 dbUser 决定（null 表示查无此人） */
    @SuppressWarnings("unchecked")
    private TokenCheck withValidSession(User dbUser) {
        JwtUtil jwt = validJwt();
        StringRedisTemplate redis = mock(StringRedisTemplate.class);
        ValueOperations<String, String> ops = mock(ValueOperations.class);
        given(redis.opsForValue()).willReturn(ops);
        given(ops.get(RedisKeys.loginToken("u"))).willReturn("t");
        UserMapper userMapper = mock(UserMapper.class);
        given(userMapper.findAuthIdentityByUsername("u")).willReturn(dbUser);
        TokenCheck check = new TokenCheck(jwt, redis, userMapper);
        ReflectionTestUtils.setField(check, "writerNotAllow", new String[]{});
        ReflectionTestUtils.setField(check, "readerNotAllow", new String[]{});
        ReflectionTestUtils.setField(check, "readerLoginUrls", new String[]{"/reader/like/**"});
        return check;
    }

    private User currentIdentity(int id, int type) {
        User u = new User();
        u.setId(id);
        u.setType(type);
        return u;
    }

    private MockHttpServletRequest request(String uri, String token) {
        MockHttpServletRequest request = new MockHttpServletRequest("GET", uri);
        request.setCookies(new Cookie("article_trace_token", token));
        return request;
    }
}
