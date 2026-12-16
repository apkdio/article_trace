package com.articleTraceBack.scheduledTask;

import com.articleTraceBack.Utils.CurrentUser;

import com.articleTraceBack.Service.NotificationService;
import com.articleTraceBack.Service.Support.ReviewSummary;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.util.Map;
import com.articleTraceBack.constant.NotifyScene;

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

    /** 一个待办类型：计数键（与 ReviewController 对齐）+ 通知场景 + 标题 + 正文模板 */
    private record RemindItem(String countKey, NotifyScene scene, String title, String bodyTemplate) {
    }

    private static final RemindItem[] ITEMS = {
            new RemindItem("article", NotifyScene.ARTICLE_REMIND, "有文章待审核",
                    "当前有 %d 篇文章待审核，请及时处理。"),
            new RemindItem("avatar", NotifyScene.AVATAR_REMIND, "有头像待审核",
                    "当前有 %d 条头像待审核，请及时处理。"),
            new RemindItem("authorApply", NotifyScene.AUTHOR_APPLY_REMIND, "有作者申请待审批",
                    "当前有 %d 条作者申请待审批，请及时处理。"),
            new RemindItem("profile", NotifyScene.PROFILE_REMIND, "有资料修改待审核",
                    "当前有 %d 条资料修改待审核，请及时处理。"),
            new RemindItem("report", NotifyScene.REPORT_REMIND, "有举报待处理",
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
            String sceneKey = item.scene().key();
            notificationService.notifyRole(CurrentUser.ROLE_MASTER, sceneKey, item.title(),
                    String.format(item.bodyTemplate(), pending));
            log.info("review remind sent: scene={}, pending={}", sceneKey, pending);
        } catch (Exception e) {
            log.error("review remind failed: scene={}", item.scene().key(), e);
        }
    }
}
