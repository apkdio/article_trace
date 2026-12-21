package com.articleTraceBack.constant;

import java.util.Arrays;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * 通知场景单一来源：场景键（与 notification.scenes 的键一一对应）、站内信类型、默认渠道与邮件模板。
 * 业务侧只用这里的枚举常量发通知；调用方未显式传模板时，按场景约定自动带上邮件模板。
 */
public enum NotifyScene {
    AUTHOR_APPLY_SUBMITTED("author-apply-submitted", NotificationType.AUDIT, "both", null),
    AUTHOR_APPLY_APPROVED("author-apply-approved", NotificationType.AUDIT, "inbox", null),
    AUTHOR_APPLY_REJECTED("author-apply-rejected", NotificationType.AUDIT, "inbox", null),
    ARTICLE_REMIND("article-remind", NotificationType.AUDIT, "mail", null),
    AUTHOR_APPLY_REMIND("author-apply-remind", NotificationType.AUDIT, "mail", null),
    AVATAR_SUBMITTED("avatar-submitted", NotificationType.AUDIT, "both", null),
    AVATAR_APPROVED("avatar-approved", NotificationType.AUDIT, "inbox", null),
    AVATAR_REJECTED("avatar-rejected", NotificationType.AUDIT, "both", "avatar-rejected"),
    AVATAR_REMIND("avatar-remind", NotificationType.AUDIT, "mail", null),
    PROFILE_REMIND("profile-remind", NotificationType.AUDIT, "mail", null),
    REPORT_REMIND("report-remind", NotificationType.REPORT, "mail", null),
    PROFILE_APPROVED("profile-approved", NotificationType.AUDIT, "inbox", null),
    PROFILE_REJECTED("profile-rejected", NotificationType.AUDIT, "both", "profile-rejected"),
    REPORT_SUBMITTED("report-submitted", NotificationType.REPORT, "both", null),
    REPORT_HANDLED("report-handled", NotificationType.REPORT, "inbox", null),
    REPORT_REJECTED("report-rejected", NotificationType.REPORT, "inbox", null),
    REPORT_NOTICE("report-notice", NotificationType.REPORT, "inbox", null),
    EMAIL_CODE("email-code", NotificationType.SYSTEM, "mail", "email-code"),
    SESSION_EXPIRE("session-expire", NotificationType.SYSTEM, "inbox", null);

    private static final Map<String, NotifyScene> BY_KEY = Arrays.stream(values())
            .collect(Collectors.toUnmodifiableMap(NotifyScene::key, scene -> scene));

    private final String key;
    private final String inboxType;
    private final String defaultChannel;
    private final String mailTemplate;

    NotifyScene(String key, String inboxType, String defaultChannel, String mailTemplate) {
        this.key = key;
        this.inboxType = inboxType;
        this.defaultChannel = defaultChannel;
        this.mailTemplate = mailTemplate;
    }

    public String key() {
        return key;
    }

    public String inboxType() {
        return inboxType;
    }

    /** notification.scenes 未配置（或配置为空）时的默认渠道 */
    public String defaultChannel() {
        return defaultChannel;
    }

    /** 邮件模板名（不含扩展名）；null 表示该场景不发模板邮件（纯文本） */
    public String mailTemplate() {
        return mailTemplate;
    }

    public static NotifyScene fromKey(String key) {
        return key == null ? null : BY_KEY.get(key);
    }
}
