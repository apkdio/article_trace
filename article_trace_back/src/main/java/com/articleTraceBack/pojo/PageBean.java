package com.articleTraceBack.pojo;

import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;

//分页返回结果对象
@Data
@NoArgsConstructor
public class PageBean <T>{
    private int total;//总条数
    private List<T> items;//当前页数据集合
    /** 检索模式：hybrid 混合召回 / title 标题匹配；仅公开列表带关键词时有值，其余为 null */
    private String mode;

    public PageBean(int total, List<T> items) {
        this.total = total;
        this.items = items;
    }
}
