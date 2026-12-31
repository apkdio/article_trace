package com.articleTraceBack.constant;

/**
 * Redis key 前缀与派生规则：所有键都从这里拼，业务实现类不再各自写私有前缀；
 * 键本体支持配置覆盖的（viewKey / agent sync ingestKey、deleteKey）以这里的常量为默认值，yml 只写覆盖项。
 */
public final class RedisKeys {

    private RedisKeys() {
    }

    /** 浏览量 Top10 热门文章缓存（ArticleServiceImpl 写入，SyncRedisToDbTask 同步后失效） */
    public static final String ARTICLE_HOT_TOP10 = "article:hot:top10";

    /** 昵称改名锁定期（后接 userId）：成功改名或审核通过后多少天内不能再改,昵称与个签共用一个锁定期*/
    public static final String PROFILE_NICKNAME_LOCK = "profile:nickname:lock:";

    /** 上面那把锁的有效期（天）；改名与审核通过两处都要写，放这里才有单一来源 */
    public static final int PROFILE_NICKNAME_LOCK_DAYS = 7;

    /** 登录会话：value 是服务端保存的 token，清掉即踢下线；后接用户名 */
    public static final String LOGIN_TOKEN = "login:token:";

    /** 知识库同步的两个待处理集合（同时是 rpc.agent.sync.* 的默认值） */
    public static final String AGENT_INGEST_SET = "agent:ingest:pending";
    public static final String AGENT_DELETE_SET = "agent:delete:pending";

    /** 浏览量主键的默认值（实际以 spring.data.redis.viewKey 覆盖）；派生键统一从这里拼 */
    public static final String VIEW_KEY_DEFAULT = "article:view";

    /** 图形验证码：验证码本体与按来源的拉取频率计数 */
    public static final String CAPTCHA_PREFIX = "captcha:";
    public static final String CAPTCHA_RATE_PREFIX = "captcha:rate:";

    /** 邮箱验证码：本体 / 发送冷却 / 连续失败 / 邮箱锁定 / 来源计数 */
    public static final String EMAIL_CODE_PREFIX = "email:code:";

    /** 登录失败计数与黑名单 */
    public static final String LOGIN_FAIL_PREFIX = "login:fail:";
    public static final String LOGIN_BLOCK_PREFIX = "login:block:";

    /** 登录到期提醒去重标记（档位 + token 摘要） */
    public static final String LOGIN_EXPIRE_NOTICE_PREFIX = "login:expire-notice:";

    /** 单篇文章审核占用锁 */
    public static final String ARTICLE_REVIEW_LOCK_PREFIX = "article:review-lock:";

    /** 单篇文章保存/审核写锁：短 TTL，防止并发写同一正文槽 */
    public static final String ARTICLE_WRITE_LOCK_PREFIX = "article:write-lock:";

    /** 正文对象缓存：刻意避开桶名，预签名缓存键是桶名:对象名，用 content: 会撞键 */
    public static final String CONTENT_BODY_CACHE_PREFIX = "content-body:";

    public static String loginToken(String username) {
        return LOGIN_TOKEN + username;
    }

    public static String captchaKey(String captchaId) {
        return CAPTCHA_PREFIX + captchaId;
    }

    public static String captchaRateKey(String clientKey) {
        return CAPTCHA_RATE_PREFIX + clientKey;
    }

    public static String emailCodeKey(String scene, String email) {
        return EMAIL_CODE_PREFIX + scene + ":" + email;
    }

    public static String emailCodeCooldownKey(String scene, String email) {
        return EMAIL_CODE_PREFIX + "cooldown:" + scene + ":" + email;
    }

    public static String emailCodeFailKey(String scene, String email) {
        return EMAIL_CODE_PREFIX + "fail:" + scene + ":" + email;
    }

    public static String emailCodeLockKey(String scene, String email) {
        return EMAIL_CODE_PREFIX + "lock:" + scene + ":" + email;
    }

    public static String emailCodeClientKey(String clientKey) {
        return EMAIL_CODE_PREFIX + "client:" + clientKey;
    }

    public static String loginFailKey(String key) {
        return LOGIN_FAIL_PREFIX + key;
    }

    public static String loginBlockKey(String key) {
        return LOGIN_BLOCK_PREFIX + key;
    }

    public static String sessionExpireNoticeKey(String bucket, String tokenHash) {
        return LOGIN_EXPIRE_NOTICE_PREFIX + bucket + ":" + tokenHash;
    }

    public static String articleReviewLockKey(int articleId) {
        return ARTICLE_REVIEW_LOCK_PREFIX + articleId;
    }

    public static String articleWriteLockKey(int articleId) {
        return ARTICLE_WRITE_LOCK_PREFIX + articleId;
    }

    public static String contentBodyCacheKey(String fileKey) {
        return CONTENT_BODY_CACHE_PREFIX + fileKey;
    }

    /** 预签名 URL 缓存键：桶名:对象名（与正文缓存前缀刻意区分） */
    public static String presignCacheKey(String bucket, String key) {
        return bucket + ":" + key;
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
