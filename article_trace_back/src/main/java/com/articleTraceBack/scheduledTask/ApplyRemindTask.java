package com.articleTraceBack.scheduledTask;

import com.articleTraceBack.Service.AuthorApplyService;
import com.articleTraceBack.Service.AvatarApplyService;
import com.articleTraceBack.Service.NotificationService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * 待审提醒任务：每 12 小时检查作者申请与头像审核，有则给站长发提醒。
 *
 * <p>两类申请各自保留自己的通知场景（{@code author-apply-remind} / {@code avatar-remind}），
 * 只共用一次调度和一处在飞判断；一类失败不影响另一类。</p>
 */
@Slf4j
@Component
@EnableScheduling
public class ApplyRemindTask {

    /** 站长角色 type */
    private static final int ROLE_MASTER = 0;

    private final AuthorApplyService authorApplyService;
    private final AvatarApplyService avatarApplyService;
    private final NotificationService notificationService;

    public ApplyRemindTask(AuthorApplyService authorApplyService,
                           AvatarApplyService avatarApplyService,
                           NotificationService notificationService) {
        this.authorApplyService = authorApplyService;
        this.avatarApplyService = avatarApplyService;
        this.notificationService = notificationService;
    }

    /** 有待审申请时提醒站长（每 12 小时） */
    @Scheduled(cron = "${apply-remind.cron:0 0 0/12 * * ?}")
    public void remindPendingApplies() {
        remindAuthorApplies();
        remindAvatarApplies();
    }
    /**作者申请定期提醒*/
    public void remindAuthorApplies() {
        try {
            int pending = authorApplyService.pendingCount();
            if (pending <= 0) {
                return;
            }
            notificationService.notifyRole(ROLE_MASTER, "author-apply-remind", "有作者申请待审批",
                    "当前有 " + pending + " 条作者申请待审批，请及时处理。");
            log.info("author apply remind sent: {} pending apply(s)", pending);
        } catch (Exception e) {
            log.error("author apply remind failed", e);
        }
    }
    /**头像审核定期提醒*/
    public void remindAvatarApplies() {
        try {
            int pending = avatarApplyService.pendingCount();
            if (pending <= 0) {
                return;
            }
            notificationService.notifyRole(ROLE_MASTER, "avatar-remind", "有头像待审核",
                    "当前有 " + pending + " 条头像待审核，请及时处理。");
            log.info("avatar apply remind sent: {} pending apply(s)", pending);
        } catch (Exception e) {
            log.error("avatar apply remind failed", e);
        }
    }
}
