package com.articleTraceBack.Utils;

import com.articleTraceBack.pojo.Article;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 正文对象名由 content_base 与版本号拼出。
 * 有草稿读草稿槽，没有草稿读发布版；草稿只有一份、不占历史。
 */
public final class ArticleContentKeys {

    private static final Pattern VERSIONED = Pattern.compile("_v(\\d+)\\.json$");

    private ArticleContentKeys() {
    }

    public static String key(Article article) {
        if (article == null || article.getContentBase() == null || article.getContentBase().isEmpty()) {
            return "";
        }
        Integer draft = article.getContentDraftVersion();
        int version = draft != null
                ? draft
                : (article.getContentVersion() == null ? 0 : article.getContentVersion());
        return key(article.getContentBase(), version);
    }

    public static String key(String base, int version) {
        return base + "_v" + version + ".json";
    }

    /** 历史窗口起点：只保留最近 10 版，起点由发布版本推出，不落库 */
    public static int historyStart(int contentVersion) {
        return Math.max(1, contentVersion - 9);
    }

    /** 从对象名反推 base；key() 的产物一定带 _v{n} 后缀 */
    public static String baseOf(String objectKey) {
        if (objectKey == null) {
            return "";
        }
        return VERSIONED.matcher(objectKey).replaceFirst("");
    }

    /** 从对象名取版本号；对不上说明数据或迁移出了问题，直接失败而不是猜成 v0 */
    public static int versionOf(String objectKey) {
        Matcher matcher = VERSIONED.matcher(objectKey == null ? "" : objectKey);
        if (!matcher.find()) {
            throw new IllegalStateException("正文对象名缺少版本号: " + objectKey);
        }
        return Integer.parseInt(matcher.group(1));
    }
}
