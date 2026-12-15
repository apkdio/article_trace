package com.articleTraceBack.Service.Support;

import com.articleTraceBack.Service.ArticleService;
import com.articleTraceBack.Service.AuthorApplyService;
import com.articleTraceBack.Service.AvatarApplyService;
import com.articleTraceBack.Service.ProfileApplyService;
import com.articleTraceBack.Service.ReportService;
import org.springframework.stereotype.Component;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 审核中心的待办计数：五个类型一次取齐。
 *
 * <p>接口与定时提醒共用这一份口径，避免「页面上是 3 条、邮件说 2 条」这类对不上。</p>
 */
@Component
public class ReviewSummary {

    /** 文章状态：待审核 */
    private static final int ARTICLE_STATE_PENDING = 2;

    private final ArticleService articleService;
    private final AvatarApplyService avatarApplyService;
    private final AuthorApplyService authorApplyService;
    private final ReportService reportService;
    private final ProfileApplyService profileApplyService;

    public ReviewSummary(ArticleService articleService,
                         AvatarApplyService avatarApplyService,
                         AuthorApplyService authorApplyService,
                         ReportService reportService,
                         ProfileApplyService profileApplyService) {
        this.articleService = articleService;
        this.avatarApplyService = avatarApplyService;
        this.authorApplyService = authorApplyService;
        this.reportService = reportService;
        this.profileApplyService = profileApplyService;
    }

    /** 固定返回 article / avatar / authorApply / report / profile 五个键，与前端面板一一对应 */
    public Map<String, Integer> counts() {
        Map<String, Integer> data = new LinkedHashMap<>();
        // 站长的待办是「全站还有多少没处理」，所以文章这一项不按当前用户过滤（userId 传 null）
        data.put("article", articleService.findAllArticlesCountInMaster(
                null, ARTICLE_STATE_PENDING, null, null, null, null));
        data.put("avatar", avatarApplyService.pendingCount());
        data.put("authorApply", authorApplyService.pendingCount());
        data.put("report", reportService.pendingCount());
        data.put("profile", profileApplyService.pendingCount());
        return data;
    }
}
