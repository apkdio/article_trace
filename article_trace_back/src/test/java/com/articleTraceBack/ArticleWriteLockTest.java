package com.articleTraceBack;

import com.articleTraceBack.Service.Support.ArticleWriteLock;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;

/** 单篇文章短写锁：同一时间只有一个持有者，且只能由持有 token 的一方释放。 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.NONE,
        properties = "notification.mail.enabled=false")
public class ArticleWriteLockTest {

    @Autowired
    private ArticleWriteLock lock;

    @Test
    public void onlyHolderCanAcquireAndRelease() {
        int articleId = 800_000 + (int) (System.nanoTime() % 100_000);
        String token = null;
        String next = null;
        try {
            token = lock.tryAcquire(articleId);
            assertNotNull(token, "第一个请求应拿到写锁");
            assertNull(lock.tryAcquire(articleId), "持有期间第二个请求不能进入");

            lock.release(articleId, "not-holder-token");
            assertNull(lock.tryAcquire(articleId), "错误 token 不能释放别人的锁");

            lock.release(articleId, token);
            token = null;
            next = lock.tryAcquire(articleId);
            assertNotNull(next, "释放后下一个请求可以接手");
        } finally {
            if (token != null) {
                lock.release(articleId, token);
            }
            if (next != null) {
                lock.release(articleId, next);
            }
        }
    }
}
