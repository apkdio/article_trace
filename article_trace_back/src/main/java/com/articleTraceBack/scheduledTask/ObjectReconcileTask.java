package com.articleTraceBack.scheduledTask;

import com.articleTraceBack.Service.Support.ObjectReconcileService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** RustFS 孤儿对象对账：默认关闭，凌晨跑一轮；{@code dryRun} 打开时只出报表不删除。 */
@Slf4j
@Component
@EnableScheduling
public class ObjectReconcileTask {

    private final ObjectReconcileService objectReconcileService;

    @Value("${rustfs.reconcile.enabled:false}")
    private boolean enabled;

    public ObjectReconcileTask(ObjectReconcileService objectReconcileService) {
        this.objectReconcileService = objectReconcileService;
    }

    @Scheduled(cron = "${rustfs.reconcile.cron:0 30 3 * * ?}")
    public void reconcile() {
        if (!enabled) {
            return;
        }
        try {
            objectReconcileService.reconcileAll();
        } catch (Exception e) {
            // 白名单构建失败时不能继续删，异常在这里兜住，下一轮再试
            log.error("rustfs reconcile failed", e);
        }
    }
}
