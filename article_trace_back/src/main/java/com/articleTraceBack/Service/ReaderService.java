package com.articleTraceBack.Service;

import com.articleTraceBack.pojo.Comment;
import com.articleTraceBack.pojo.User;

import java.util.List;


public interface ReaderService {
    boolean addComment(Comment comment);

    boolean deleteComment(int id);

    int findAllCommentsCount(Integer articleId);

    List<Comment> findAllComments(int pageNum, int pageSize, Integer articleId);

    Comment findCommentById(int commentId);

    User findUserByNickName(String nickName);
}
