package com.articleTraceBack.Service;

import com.articleTraceBack.Utils.PageUtil;
import com.articleTraceBack.Utils.RustFsUtil;
import com.articleTraceBack.mapper.CommentMapper;
import com.articleTraceBack.pojo.Comment;
import io.micrometer.common.util.StringUtils;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.util.List;

@Slf4j
@Service
public class ReaderServiceImpl implements ReaderService {
    private final CommentMapper commentMapper;
    private final RustFsUtil rustFsUtil;

    public ReaderServiceImpl(CommentMapper commentMapper,
                             RustFsUtil rustFsUtil) {
        this.commentMapper = commentMapper;
        this.rustFsUtil = rustFsUtil;
    }

    @Override
    public boolean addComment(Comment comment) {
        comment.setCreateTime(LocalDateTime.now());
        return commentMapper.insert(comment) == 1;
    }

    @Override
    public boolean deleteComment(int id) {
        return commentMapper.deleteById(id) == 1;
    }

    @Override
    public int findAllCommentsCount(Integer articleId) {
        return commentMapper.findAllCommentsCount(articleId);
    }

    @Override
    public List<Comment> findAllComments(int pageNum, int pageSize, Integer articleId) {
        int offset = PageUtil.offset(pageNum, pageSize);
        List<Comment> comments = commentMapper.findAllComments(offset, pageSize, articleId);
        for (Comment comment : comments) {
            if (!StringUtils.isBlank(comment.getUserPic())) {
                comment.setUserPicSrc(rustFsUtil.getPciUrl(comment.getUserPic()));
                comment.setUserPicThumbSrc(rustFsUtil.getThumbUrl(comment.getUserPic()));
            } else {
                comment.setUserPicSrc("");
                comment.setUserPicThumbSrc("");
            }
        }
        return comments;
    }

    @Override
    public Comment findCommentById(int commentId) {
        return commentMapper.selectById(commentId);
    }

}
