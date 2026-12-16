package com.articleTraceBack.Controller;

import com.articleTraceBack.Service.Support.ReviewSummary;
import com.articleTraceBack.Utils.CurrentUser;
import com.articleTraceBack.pojo.Result;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;
import com.articleTraceBack.annotation.RequireRole;

/**
 * 审核中心的聚合计数：五种待办数量一次取走，供菜单角标与类型列表使用。
 * 只做汇总，不作状态变更；列表与处置仍走各自原有接口。
 */
@RestController
@RequestMapping("/review")
public class ReviewController {

    private final ReviewSummary reviewSummary;

    public ReviewController(ReviewSummary reviewSummary) {
        this.reviewSummary = reviewSummary;
    }

    /** 各类型待办数（站长）。固定返回 {@code article} / {@code avatar} / {@code authorApply} / {@code report} / {@code profile} 五个键。 */
    @RequireRole(CurrentUser.ROLE_MASTER)
    @GetMapping("/summary")
    public Result<Map<String, Integer>> summary() {
        CurrentUser.requireMaster();
        return Result.success(reviewSummary.counts());
    }

}
