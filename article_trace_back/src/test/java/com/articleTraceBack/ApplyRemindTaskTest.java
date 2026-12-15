package com.articleTraceBack;

import com.articleTraceBack.Service.AuthorApplyService;
import com.articleTraceBack.Service.AvatarApplyService;
import com.articleTraceBack.mapper.AuthorApplyMapper;
import com.articleTraceBack.mapper.AvatarApplyMapper;
import com.articleTraceBack.mapper.NotificationMapper;
import com.articleTraceBack.mapper.UserMapper;
import com.articleTraceBack.pojo.AuthorApply;
import com.articleTraceBack.pojo.AvatarApply;
import com.articleTraceBack.pojo.Notification;
import com.articleTraceBack.pojo.User;
import com.articleTraceBack.scheduledTask.ApplyRemindTask;
import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

import java.time.LocalDateTime;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 待审提醒任务测试：作者申请与头像有待审时提醒站长，无待审时不打扰。
 *
 * <p>两个场景都临时改为 inbox、关闭邮件渠道，这样可以直接断言「站长是否收到提醒」。</p>
 *
 * <pre>mvn test -Dtest=ApplyRemindTaskTest</pre>
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.NONE, properties = {
        "notification.mail.enabled=false",
        "notification.scenes.author-apply-remind=inbox",
        "notification.scenes.avatar-remind=inbox"
})
public class ApplyRemindTaskTest {

    private static final int ROLE_MASTER = 0;
    private static final String AUTHOR_REMIND_TITLE = "有作者申请待审批";
    private static final String AVATAR_REMIND_TITLE = "有头像待审核";

    @Autowired
    private ApplyRemindTask remindTask;

    @Autowired
    private AuthorApplyService authorApplyService;

    @Autowired
    private AvatarApplyService avatarApplyService;

    @Autowired
    private AuthorApplyMapper authorApplyMapper;

    @Autowired
    private AvatarApplyMapper avatarApplyMapper;

    @Autowired
    private NotificationMapper notificationMapper;

    @Autowired
    private UserMapper userMapper;

    private Integer testApplyId;

    @AfterEach
    public void tearDown() {
        if (testApplyId == null) {
            return;
        }
        authorApplyMapper.deleteById(testApplyId);
        avatarApplyMapper.deleteById(testApplyId);
        testApplyId = null;
        QueryWrapper<Notification> nw = new QueryWrapper<>();
        nw.in("title", AUTHOR_REMIND_TITLE, AVATAR_REMIND_TITLE);
        notificationMapper.delete(nw);
    }

    private User master() {
        return userMapper.selectList(new QueryWrapper<User>().eq("type", ROLE_MASTER)).getFirst();
    }

    @Test
    public void remindsAuthorApplyWhenPendingExists() {
        User master = master();
        AuthorApply apply = new AuthorApply();
        apply.setUserId(master.getId());
        apply.setReason("测试待审提醒");
        apply.setStatus(AuthorApply.STATUS_PENDING);
        apply.setCreateTime(LocalDateTime.now());
        authorApplyMapper.insert(apply);
        testApplyId = apply.getId();

        assertTrue(authorApplyService.pendingCount() >= 1, "应存在待审作者申请");

        remindTask.remindAuthorApplies();

        QueryWrapper<Notification> nw = new QueryWrapper<>();
        nw.eq("receiver_id", master.getId()).eq("title", AUTHOR_REMIND_TITLE);
        assertTrue(notificationMapper.selectCount(nw) >= 1, "站长应收到作者申请待审提醒");
        assertTrue(authorApplyService.pendingCount() >= 1, "提醒不应改变待审状态");
    }

    @Test
    public void noAuthorRemindWhenNoPending() {
        QueryWrapper<AuthorApply> aw = new QueryWrapper<>();
        aw.eq("status", AuthorApply.STATUS_PENDING);
        authorApplyMapper.delete(aw);

        remindTask.remindAuthorApplies();

        QueryWrapper<Notification> nw = new QueryWrapper<>();
        nw.eq("title", AUTHOR_REMIND_TITLE);
        assertEquals(0L, notificationMapper.selectCount(nw).longValue(), "无待审申请时不应产生提醒");
    }

    @Test
    public void remindsAvatarWhenPendingExists() {
        User master = master();
        // pending_pic 为 NOT NULL，必须给值
        AvatarApply apply = new AvatarApply();
        apply.setUserId(master.getId());
        apply.setPendingPic("zz-test-remind.png");
        apply.setStatus(AvatarApply.STATUS_PENDING);
        apply.setCreateTime(LocalDateTime.now());
        avatarApplyMapper.insert(apply);
        testApplyId = apply.getId();

        assertTrue(avatarApplyService.pendingCount() >= 1, "应存在待审头像");

        remindTask.remindAvatarApplies();

        QueryWrapper<Notification> nw = new QueryWrapper<>();
        nw.eq("receiver_id", master.getId()).eq("title", AVATAR_REMIND_TITLE);
        assertTrue(notificationMapper.selectCount(nw) >= 1, "站长应收到头像待审提醒");
        assertEquals(AvatarApply.STATUS_PENDING, avatarApplyMapper.selectById(testApplyId).getStatus(),
                "提醒不应改变待审状态");
    }

    @Test
    public void noAvatarRemindWhenNoPending() {
        QueryWrapper<AvatarApply> aw = new QueryWrapper<>();
        aw.eq("status", AvatarApply.STATUS_PENDING);
        avatarApplyMapper.delete(aw);

        remindTask.remindAvatarApplies();

        QueryWrapper<Notification> nw = new QueryWrapper<>();
        nw.eq("title", AVATAR_REMIND_TITLE);
        assertEquals(0L, notificationMapper.selectCount(nw).longValue(), "无待审时不应产生提醒");
    }
}
