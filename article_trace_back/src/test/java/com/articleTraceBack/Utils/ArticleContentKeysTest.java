package com.articleTraceBack.Utils;

import com.articleTraceBack.pojo.Article;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

public class ArticleContentKeysTest {

    private static Article article(Integer draftVersion, int contentVersion) {
        Article a = new Article();
        a.setContentBase("1733-52-abcd1234");
        a.setContentDraftVersion(draftVersion);
        a.setContentVersion(contentVersion);
        return a;
    }

    @Test
    public void draftWinsWhileUnpublished() {
        assertEquals("1733-52-abcd1234_v4.json", ArticleContentKeys.key(article(4, 3)));
    }

    @Test
    public void publishedWithoutDraftReadsCurrentVersion() {
        assertEquals("1733-52-abcd1234_v3.json", ArticleContentKeys.key(article(null, 3)));
    }

    @Test
    public void firstDraftOfNewArticleIsV1() {
        assertEquals("1733-52-abcd1234_v1.json", ArticleContentKeys.key(article(1, 0)));
    }

    @Test
    public void versionedKeyRoundTrip() {
        String key = ArticleContentKeys.key("x", 7);
        assertEquals("x_v7.json", key);
        assertEquals("x", ArticleContentKeys.baseOf(key));
        assertEquals(7, ArticleContentKeys.versionOf(key));
    }

    /** 窗口不落库：起点由已发布版本推出，最多 10 版 */
    @Test
    public void historyWindowIsLastTenVersions() {
        assertEquals(1, ArticleContentKeys.historyStart(0));
        assertEquals(1, ArticleContentKeys.historyStart(10));
        assertEquals(2, ArticleContentKeys.historyStart(11));
        assertEquals(16, ArticleContentKeys.historyStart(25));
    }

    /** 没有 _v{n} 后缀说明数据或迁移坏了，直接失败而不是猜成 v0 */
    @Test
    public void unparseableKeyFailsFast() {
        assertThrows(IllegalStateException.class, () -> ArticleContentKeys.versionOf("x.json"));
    }
}
