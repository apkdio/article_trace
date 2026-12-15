package com.articleTraceBack.constant;

/**
 * Redis key 常量：收「跨类共用」或「派生规则需要单一来源」的 key，单类内部使用的留在原类；
 * 键本体由配置驱动的（如 viewKey）保留 yml，这里只放默认值与派生后缀。
 */
public final class RedisKeys {

    private RedisKeys() {
    }

    /** 浏览量 Top10 热门文章缓存（ArticleServiceImpl 写入，SyncRedisToDbTask 同步后失效） */
    public static final String ARTICLE_HOT_TOP10 = "article:hot:top10";

    /** 昵称改名锁定期（后接 userId）：成功改名或审核通过后多少天内不能再改 */
    /** 昵称与个签共用一个锁定期；键名沿用 nickname 是历史原因 */
    public static final String PROFILE_NICKNAME_LOCK = "profile:nickname:lock:";

    /** 上面那把锁的有效期（天）；改名与审核通过两处都要写，放这里才有单一来源 */
    public static final int PROFILE_NICKNAME_LOCK_DAYS = 7;

    /** 登录会话：value 是服务端保存的 token，清掉即踢下线；后接用户名 */
    public static final String LOGIN_TOKEN = "login:token:";

    /** 知识库同步的两个待处理集合（同时是 rpc.agent.sync.* 的默认值） */
    public static final String AGENT_INGEST_SET = "agent:ingest:pending";
    public static final String AGENT_DELETE_SET = "agent:delete:pending";

    /** 浏览量主键的默认值（实际以 spring.data.redis.viewKey 为准）；派生键统一从这里拼 */
    public static final String VIEW_KEY_DEFAULT = "article:view";

    public static String loginToken(String username) {
        return LOGIN_TOKEN + username;
    }

    /** 同步任务先把主键合并到这个影子键再落库，失败时下一轮继续消费 */
    public static String viewProcessingKey(String viewKey) {
        return viewKey + ":processing";
    }

    /** 同一个人对同一篇文章只计一次阅读 */
    public static String viewDedupKey(String viewKey, String username, int articleId) {
        return viewKey + ":" + username + ":" + articleId;
    }
}
