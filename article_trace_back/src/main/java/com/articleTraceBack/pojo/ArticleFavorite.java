package com.articleTraceBack.pojo;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import com.fasterxml.jackson.annotation.JsonFormat;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;

/** 文章收藏：只记引用 (user_id, article_id)，不存内容快照；唯一索引兜住重复收藏 */
@Data
@NoArgsConstructor
@TableName("article_favorite")
public class ArticleFavorite {
    @TableId(type = IdType.AUTO)
    private Integer id;
    private Integer userId;
    private Integer articleId;
    @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss")
    private LocalDateTime createTime;

    public ArticleFavorite(Integer userId, Integer articleId, LocalDateTime createTime) {
        this.userId = userId;
        this.articleId = articleId;
        this.createTime = createTime;
    }
}
