package com.articleTraceBack;

import com.articleTraceBack.Utils.ArticleContentKeys;

import com.articleTraceBack.Service.ArticleService;
import com.articleTraceBack.exception.BusinessException;
import com.articleTraceBack.mapper.ArticleMapper;
import com.articleTraceBack.pojo.Article;
import com.articleTraceBack.pojo.ArticleSnapshot;
import com.baomidou.mybatisplus.core.conditions.update.UpdateWrapper;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

import java.time.LocalDateTime;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 文章状态机验证。
 *
 * <p>状态：0 草稿 / 1 已发布 / 2 待审核 / 3 已驳回；角色：0 站长 / 1 作者 / 2 读者。</p>
 *
 * <pre>mvn test -Dtest=ArticleStateMachineTest</pre>
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.NONE,
        properties = "notification.mail.enabled=false")
public class ArticleStateMachineTest {

    private static final int AUTHOR = 1;
    private static final int MASTER = 0;

    @Autowired
    private ArticleService articleService;

    @Autowired
    private ArticleMapper articleMapper;

    @Autowired
    private TestFixtures fixtures;

    @Test
    public void testTransferTable() {
        // ---- 合法 ----
        assertTrue(articleService.canTransfer(0, 0, AUTHOR), "编辑草稿");
        assertTrue(articleService.canTransfer(0, 2, AUTHOR), "草稿送审");
        assertTrue(articleService.canTransfer(1, 2, AUTHOR), "已发布改后重新送审");
        assertTrue(articleService.canTransfer(3, 2, AUTHOR), "已驳回改后重投");
        assertTrue(articleService.canTransfer(1, 0, AUTHOR), "已发布下架为草稿");
        assertTrue(articleService.canTransfer(3, 0, AUTHOR), "已驳回放弃转草稿");
        assertTrue(articleService.canTransfer(2, 0, AUTHOR), "待审核撤回为草稿");
        assertTrue(articleService.canTransfer(2, 1, MASTER), "站长审核通过");
        assertTrue(articleService.canTransfer(2, 3, MASTER), "站长审核驳回");
        assertTrue(articleService.canTransfer(1, 3, MASTER), "站长追回已误审发布的文章");
        assertTrue(articleService.canTransfer(0, 1, MASTER), "站长直接发布自己的草稿");
        assertTrue(articleService.canTransfer(1, 1, MASTER), "站长改完已发布文章后仍保持发布");

        // ---- 非法 ----
        assertFalse(articleService.canTransfer(0, 1, AUTHOR), "作者不得绕过审核直接发布");
        assertFalse(articleService.canTransfer(3, 1, AUTHOR), "作者不得直接把驳回稿发布");
        assertFalse(articleService.canTransfer(1, 1, AUTHOR), "作者的已发布文章要走重新送审，不能原地保持发布");
        assertFalse(articleService.canTransfer(0, 3, MASTER), "站长不能驳回一篇草稿");
        assertFalse(articleService.canTransfer(3, 3, MASTER), "不能重复驳回");
        assertFalse(articleService.canTransfer(0, 99, MASTER), "非法目标状态");
        assertFalse(articleService.canTransfer(0, -1, MASTER), "非法目标状态");
    }

    @Test
    public void testUpdateStateRespectsStateMachine() {
        Integer id = insertArticle(ArticleService.STATE_PENDING);
        try {
            assertThrows(BusinessException.class,
                    () -> articleService.updateState(id, 99, null, snapshotOf(id)), "非法目标状态应被拒绝");
            assertThrows(BusinessException.class,
                    () -> articleService.updateState(id, 0, null, snapshotOf(id)), "站长不能把待审文章改成草稿");
            assertThrows(BusinessException.class,
                    () -> articleService.updateState(id, ArticleService.STATE_REJECTED, "  ", snapshotOf(id)),
                    "驳回不给理由应被拒绝（作者要知道怎么改）");

            articleService.updateState(id, ArticleService.STATE_REJECTED, "第二节引用缺少出处", snapshotOf(id));
            assertEquals("第二节引用缺少出处", articleMapper.selectById(id).getRejectReason(),
                    "驳回理由要落库，作者列表里能看到");

            assertThrows(BusinessException.class,
                    () -> articleService.updateState(id, ArticleService.STATE_PUBLISHED, null, snapshotOf(id)),
                    "3→1 应被拒绝");
            assertThrows(BusinessException.class,
                    () -> articleService.updateState(999999, ArticleService.STATE_PUBLISHED, null,
                            new ArticleSnapshot(ArticleService.STATE_PENDING, "x.json", "", 0L)),
                    "文章不存在应抛业务异常");
        } finally {
            articleMapper.deleteById(id);
        }
    }

    /** 审核入口不得越过「待审」直接发布草稿，也不能对已发布文章重复点通过 */
    @Test
    public void testAssessRequiresPendingOrPublishedSource() {
        Integer draftId = insertArticle(ArticleService.STATE_DRAFT);
        Integer publishedId = insertArticle(ArticleService.STATE_PUBLISHED);
        try {
            assertThrows(BusinessException.class,
                    () -> articleService.updateState(draftId, ArticleService.STATE_PUBLISHED, null, snapshotOf(draftId)),
                    "0→1 不属于审核动作：作者撤回的草稿不能靠点「通过」发布");
            assertThrows(BusinessException.class,
                    () -> articleService.updateState(publishedId, ArticleService.STATE_PUBLISHED, null, snapshotOf(publishedId)),
                    "1→1 不是流转：重复点通过应被拒绝");
            articleService.updateState(publishedId, ArticleService.STATE_REJECTED, "追回误审", snapshotOf(publishedId));
        } finally {
            articleMapper.deleteById(draftId);
            articleMapper.deleteById(publishedId);
        }
    }

    /** 通过发布必须清掉上一条驳回理由，否则「已发布」还挂着旧理由 */
    @Test
    public void testPublishClearsRejectReason() {
        Integer id = insertArticle(ArticleService.STATE_PENDING);
        try {
            // 直接落一条旧理由（模拟上一轮驳回留下的），再从待审通过发布
            articleMapper.update(null, new UpdateWrapper<Article>()
                    .eq("id", id).set("reject_reason", "旧理由"));
            articleService.updateState(id, ArticleService.STATE_PUBLISHED, null, snapshotOf(id));
            assertNull(articleMapper.selectById(id).getRejectReason(), "通过发布后旧理由应被清空");
        } finally {
            articleMapper.deleteById(id);
        }
    }

    /** 审核通过 = 作者最后保存的草稿槽正式发布：content_version 前移一版 */
    @Test
    public void approveAdvancesContentVersion() {
        Integer id = insertArticle(ArticleService.STATE_PENDING);
        try {
            Article before = articleMapper.selectById(id);
            articleService.updateState(id, ArticleService.STATE_PUBLISHED, null, snapshotOf(id));
            Article after = articleMapper.selectById(id);
            assertEquals(before.getContentVersion() + 1, after.getContentVersion(),
                    "通过后正文版本应前移，正文对象不搬家");
            assertNull(after.getContentDraftVersion(), "发布后草稿槽应清空");
        } finally {
            articleMapper.deleteById(id);
        }
    }

    /** 审核通过把草稿槽升级为发布版本，草稿清空 */
    @Test
    public void approveMovesPointerToDraftSlot() {
        Integer id = insertArticle(ArticleService.STATE_PENDING);
        try {
            articleMapper.update(null, new UpdateWrapper<Article>().eq("id", id)
                    .set("content_version", 10)
                    .set("content_draft_version", 11));
            articleService.updateState(id, ArticleService.STATE_PUBLISHED, null, snapshotOf(id));
            Article after = articleMapper.selectById(id);
            assertEquals(11, after.getContentVersion());
            assertNull(after.getContentDraftVersion());
        } finally {
            articleMapper.deleteById(id);
        }
    }

    /** 追回已发布文章只是改状态：不复制正文、不产生草稿，继续读发布版 */
    @Test
    public void rejectPublishedKeepsPublishedContent() {
        Integer id = insertArticle(ArticleService.STATE_PUBLISHED);
        try {
            Article before = articleMapper.selectById(id);
            articleService.updateState(id, ArticleService.STATE_REJECTED, "追回误审", snapshotOf(id));
            Article after = articleMapper.selectById(id);
            assertEquals(ArticleService.STATE_REJECTED, after.getState());
            assertEquals(before.getContentVersion(), after.getContentVersion(), "追回不改变版本指针");
            assertNull(after.getContentDraftVersion(), "追回不产生草稿");
        } finally {
            articleMapper.deleteById(id);
        }
    }

    /** 两个站长同时审：后点的人拿着旧快照，提示要说明「已被其他站长处理」 */
    @Test
    public void secondReviewerOnStaleSnapshotIsToldHandledByAnotherMaster() {
        Integer id = insertArticle(ArticleService.STATE_PENDING);
        try {
            ArticleSnapshot first = snapshotOf(id);
            articleService.updateState(id, ArticleService.STATE_PUBLISHED, null, first);
            BusinessException ex = assertThrows(BusinessException.class,
                    () -> articleService.updateState(id, ArticleService.STATE_REJECTED, "慢了一步", first));
            assertTrue(ex.getMessage().contains("已被其他站长处理"), "实际：" + ex.getMessage());
        } finally {
            articleMapper.deleteById(id);
        }
    }

    /** 作者把已发布文章改稿重投（1→2）时，审核落空不能被说成「别的站长处理了」 */
    @Test
    public void authorResubmitIsNotBlamedOnAnotherMaster() {
        Integer id = insertArticle(ArticleService.STATE_PUBLISHED);
        try {
            ArticleSnapshot snapshot = snapshotOf(id);   // state = 1
            // 模拟作者保存已发布文章：目标 2，版本 +1
            articleMapper.update(null, new UpdateWrapper<Article>().eq("id", id)
                    .set("state", ArticleService.STATE_PENDING).setSql("version = version + 1"));

            BusinessException ex = assertThrows(BusinessException.class,
                    () -> articleService.updateState(id, ArticleService.STATE_REJECTED, "追回误审", snapshot));
            assertTrue(ex.getMessage().contains("作者已重新提交"), "实际：" + ex.getMessage());
        } finally {
            articleMapper.deleteById(id);
        }
    }

    /** 入口快照：模拟 controller 在请求进入时读到的状态与版本 */
    private ArticleSnapshot snapshotOf(Integer id) {
        Article raw = articleMapper.selectById(id);
        return new ArticleSnapshot(raw.getState(), ArticleContentKeys.key(raw), raw.getCoverImg(), raw.getVersion());
    }

    /**
     * 造一篇指定状态的文章。
     *
     * <p>作者由 fixture 现场创建——早先从库里「捞一条已有的 create_user」来绕过外键，
     * 这会让用例依赖开发库里的残留数据，在干净的测试库上必然失败。</p>
     */
    private Integer insertArticle(int state) {
        Article a = new Article();
        a.setTitle("状态机测试-" + System.currentTimeMillis());
        a.setContentBase("state-machine-test");
        if (Integer.valueOf(1).equals(state)) {
            a.setContentVersion(1);
        } else {
            a.setContentDraftVersion(1);
        }
        a.setState(state);
        a.setCreateUser(fixtures.ensureUser(AUTHOR));
        a.setCreateTime(LocalDateTime.now());
        a.setCoverImg("");
        articleMapper.insert(a);
        return a.getId();
    }
}
