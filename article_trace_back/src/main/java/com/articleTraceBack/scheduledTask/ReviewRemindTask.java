package com.articleTraceBack.scheduledTask;

import com.articleTraceBack.Service.NotificationService;
import com.articleTraceBack.Service.Support.ReviewSummary;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.util.Map;

/**
 * 待审提醒任务：每 12 小时检查审核中心的五类待办（文章 / 头像 / 作者申请 / 资料 / 举报），
 * 有则给站长发提醒。计数与审核中心页面共用 {@link ReviewSummary}，两边不会对不上。
 *
 * <p>每类保留各自的场景（{@code *-remind}），一类失败不影响其余；没有待办的类型不发。</p>
 */
@Slf4j
@Component
@EnableScheduling
public class ReviewRemindTask {

    /** 站长角色 type */
    private static final int ROLE_MASTER = 0;

    /** 一个待办类型：计数键（与 ReviewController 对齐）+ 通知场景 + 标题 + 正文模板 */
    private record RemindItem(String countKey, String scene, String title, String bodyTemplate) {
    }

    private static final RemindItem[] ITEMS = {
            new RemindItem("article", "article-remind", "有文章待审核",
                    "当前有 %d 篇文章待审核，请及时处理。"),
            new RemindItem("avatar", "avatar-remind", "有头像待审核",
                    "当前有 %d 条头像待审核，请及时处理。"),
            new RemindItem("authorApply", "author-apply-remind", "有作者申请待审批",
                    "当前有 %d 条作者申请待审批，请及时处理。"),
            new RemindItem("profile", "profile-remind", "有资料修改待审核",
                    "当前有 %d 条资料修改待审核，请及时处理。"),
            new RemindItem("report", "report-remind", "有举报待处理",
                    "当前有 %d 条举报待处理，请及时处理。"),
    };

    private final ReviewSummary reviewSummary;
    private final NotificationService notificationService;

    public ReviewRemindTask(ReviewSummary reviewSummary, NotificationService notificationService) {
        this.reviewSummary = reviewSummary;
        this.notificationService = notificationService;
    }

    /** 有任一类待办时提醒站长（每 12 小时） */
    @Scheduled(cron = "${review-remind.cron:0 0 0/12 * * ?}")
    public void remindPendingReviews() {
        Map<String, Integer> counts = reviewSummary.counts();
        for (RemindItem item : ITEMS) {
            remindOne(item, counts.getOrDefault(item.countKey(), 0));
        }
    }

    private void remindOne(RemindItem item, int pending) {
        if (pending <= 0) {
            return;
        }
        try {
            notificationService.notifyRole(ROLE_MASTER, item.scene(), item.title(),
                    String.format(item.bodyTemplate(), pending));
            log.info("review remind sent: scene={}, pending={}", item.scene(), pending);
        } catch (Exception e) {
            log.error("review remind failed: scene={}", item.scene(), e);
        }
    }
}
