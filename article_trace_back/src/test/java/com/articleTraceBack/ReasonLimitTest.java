package com.articleTraceBack;

import com.articleTraceBack.Controller.AuthorApplyController;
import com.articleTraceBack.Service.AuthorApplyService;
import com.articleTraceBack.Utils.CurrentUser;
import com.articleTraceBack.Utils.ThreadLocalUtil;
import com.articleTraceBack.constant.ReasonLimits;
import com.articleTraceBack.exception.BusinessException;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

/** 审核 / 举报理由长度上限统一口径（CONST-5） */
class ReasonLimitTest {

    @AfterEach
    void clear() {
        ThreadLocalUtil.remove();
    }

    @Test
    void authorApplyRejectsOverlongReason() {
        AuthorApplyService service = mock(AuthorApplyService.class);
        AuthorApplyController controller = new AuthorApplyController(service, null);
        Map<String, Object> master = new HashMap<>();
        master.put("id", 1);
        master.put("name", "master");
        master.put("type", CurrentUser.ROLE_MASTER);
        ThreadLocalUtil.set(master);

        String tooLong = "x".repeat(ReasonLimits.MAX_REASON_LENGTH + 1);
        BusinessException ex = assertThrows(BusinessException.class,
                () -> controller.review(1, false, tooLong));
        assertTrue(ex.getMessage().contains("拒绝理由过长"));
        verifyNoInteractions(service);

        String atLimit = "x".repeat(ReasonLimits.MAX_REASON_LENGTH);
        controller.review(1, false, atLimit);
        verify(service).review(1, false, atLimit, 1);
    }
}
