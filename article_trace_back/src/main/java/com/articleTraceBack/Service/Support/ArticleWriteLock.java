package com.articleTraceBack.Service.Support;

import com.articleTraceBack.constant.RedisKeys;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.List;
import java.util.UUID;

/**
 * 单篇文章的短写锁：保存与审核共用，防止并发写同一个正文槽。
 * 只负责互斥，版本判断由锁内调用方完成；进程异常退出时靠 TTL 自动释放。
 */
@Slf4j
@Component
public class ArticleWriteLock {

    private static final Duration TTL = Duration.ofSeconds(30);

    private static final DefaultRedisScript<Long> UNLOCK_SCRIPT = new DefaultRedisScript<>(
            "if redis.call('get', KEYS[1]) == ARGV[1] then "
                    + "return redis.call('del', KEYS[1]) else return 0 end",
            Long.class);

    private final StringRedisTemplate redis;

    public ArticleWriteLock(@Qualifier("stringRedisTemplateArticle") StringRedisTemplate redis) {
        this.redis = redis;
    }

    /** 尝试占用；返回本次持有 token，被占用返回 null。Redis 异常向上抛，写路径 fail-closed。 */
    public String tryAcquire(int articleId) {
        String token = UUID.randomUUID().toString();
        Boolean acquired = redis.opsForValue()
                .setIfAbsent(RedisKeys.articleWriteLockKey(articleId), token, TTL);
        return Boolean.TRUE.equals(acquired) ? token : null;
    }

    /** 只释放自己持有的锁；Redis 异常只记日志，锁由 TTL 自然过期。 */
    public void release(int articleId, String token) {
        try {
            redis.execute(UNLOCK_SCRIPT, List.of(RedisKeys.articleWriteLockKey(articleId)), token);
        } catch (Exception e) {
            log.warn("release article write lock failed: articleId={}", articleId, e);
        }
    }
}
