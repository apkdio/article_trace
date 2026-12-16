package com.articleTraceBack.constant;

import com.articleTraceBack.pojo.Notification;

import java.util.Arrays;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * 通知场景单一来源：场景键（与 notification.scenes 的键一一对应）、站内信类型、默认渠道与邮件模板。
 * 业务侧只用这里的枚举常量发通知；调用方未显式传模板时，按场景约定自动带上邮件模板。
 */
public enum NotifyScene {
    AUTHOR_APPLY_SUBMITTED("author-apply-submitted", Notification.TYPE_AUDIT, "both", null),
    AUTHOR_APPLY_APPROVED("author-apply-approved", Notification.TYPE_AUDIT, "inbox", null),
    AUTHOR_APPLY_REJECTED("author-apply-rejected", Notification.TYPE_AUDIT, "inbox", null),
    ARTICLE_REMIND("article-remind", Notification.TYPE_AUDIT, "mail", null),
    AUTHOR_APPLY_REMIND("author-apply-remind", Notification.TYPE_AUDIT, "mail", null),
    AVATAR_SUBMITTED("avatar-submitted", Notification.TYPE_AUDIT, "both", null),
    AVATAR_APPROVED("avatar-approved", Notification.TYPE_AUDIT, "inbox", null),
    AVATAR_REJECTED("avatar-rejected", Notification.TYPE_AUDIT, "both", "avatar-rejected"),
    AVATAR_REMIND("avatar-remind", Notification.TYPE_AUDIT, "mail", null),
    PROFILE_REMIND("profile-remind", Notification.TYPE_AUDIT, "mail", null),
    REPORT_REMIND("report-remind", Notification.TYPE_REPORT, "mail", null),
    PROFILE_APPROVED("profile-approved", Notification.TYPE_AUDIT, "inbox", null),
    PROFILE_REJECTED("profile-rejected", Notification.TYPE_AUDIT, "both", "profile-rejected"),
    REPORT_SUBMITTED("report-submitted", Notification.TYPE_REPORT, "both", null),
    REPORT_HANDLED("report-handled", Notification.TYPE_REPORT, "inbox", null),
    REPORT_REJECTED("report-rejected", Notification.TYPE_REPORT, "inbox", null),
    REPORT_NOTICE("report-notice", Notification.TYPE_REPORT, "inbox", null),
    EMAIL_CODE("email-code", Notification.TYPE_SYSTEM, "mail", "email-code"),
    SESSION_EXPIRE("session-expire", Notification.TYPE_SYSTEM, "inbox", null);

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
