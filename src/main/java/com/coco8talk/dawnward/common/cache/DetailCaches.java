package com.coco8talk.dawnward.common.cache;

/**
 * Spring Cache 详情缓存名称。加载使用单个业务 ID 作为键，并启用 {@code @Cacheable(sync = true)}。
 */
public final class DetailCaches {

    public static final String QUESTION = "question:detail";
    public static final String QUESTION_BANK = "questionBank:detail";
    public static final String PREFIX = "dawnward:cache:";

    private DetailCaches() {
    }
}
