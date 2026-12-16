package com.articleTraceBack.pojo;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import com.fasterxml.jackson.annotation.JsonFormat;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;

/** 文章点赞：唯一索引 (user_id, article_id) 兜住重复点赞，删文章/用户时级联清理 */
@Data
@NoArgsConstructor
@TableName("article_like")
public class ArticleLike {
    @TableId(type = IdType.AUTO)
    private Integer id;
    private Integer userId;
    private Integer articleId;
    @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss")
    private LocalDateTime createTime;

    public ArticleLike(Integer userId, Integer articleId, LocalDateTime createTime) {
        this.userId = userId;
        this.articleId = articleId;
        this.createTime = createTime;
    }
}
