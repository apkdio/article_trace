package com.articleTraceBack.Utils;

import com.articleTraceBack.exception.BusinessException;
import com.articleTraceBack.exception.NotLoggedInException;

import java.util.Map;

/**
 * 当前登录用户的唯一取值入口（TokenCheck 负责 set / remove）。
 * <p>
 * {@link #require()} 只给受 TokenCheck 保护的接口用：取不到直接抛 {@link NotLoggedInException} → 401；
 * {@link #requireMaster()} 给站长专属接口做兜底校验，非站长按既有口径抛业务异常；
 * {@link #optional()} 给 {@code @AllowAnonymous} 这类可选登录的公开接口用：null 表示匿名。
 * 异步链路（SSE 回调线程）没有 ThreadLocal，需要用户信息时按参数传进去，别在这里取。
 */
public final class CurrentUser {

    /** 用户角色（user.type）：0 站长 / 1 作者 / 2 读者 */
    public static final int ROLE_MASTER = 0;
    public static final int ROLE_AUTHOR = 1;
    public static final int ROLE_READER = 2;

    private CurrentUser() {
    }

    public record Session(int id, String username, int type) {
        public boolean isMaster() {
            return type == ROLE_MASTER;
        }

        public boolean isAuthor() {
            return type == ROLE_AUTHOR;
        }

        public boolean isReader() {
            return type == ROLE_READER;
        }
    }

    public static Session require() {
        Session session = optional();
        if (session == null) {
            throw new NotLoggedInException();
        }
        return session;
    }

    /** 站长专属接口的兜底校验：拦截器已按 @RequireRole 挡过一层，这里再确认身份（保持原有的业务异常口径） */
    public static Session requireMaster() {
        Session session = require();
        if (!session.isMaster()) {
            throw new BusinessException("权限不足！");
        }
        return session;
    }

    public static Session optional() {
        Map<String, Object> user = ThreadLocalUtil.get();
        if (user == null) {
            return null;
        }
        return new Session((int) user.get("id"), String.valueOf(user.get("name")), (int) user.get("type"));
    }
}
