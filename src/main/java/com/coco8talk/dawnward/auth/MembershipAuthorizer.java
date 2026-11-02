package com.coco8talk.dawnward.auth;

/**
 * 查看仅会员可见答案的唯一授权入口。
 * 实现每次直接读取数据库，不读会话中的角色，也不经过缓存。
 */
public interface MembershipAuthorizer {

    /**
     * 用户是否可以查看仅会员可见的答案：管理员始终可以；
     * 其他用户须是有效会员，即会员到期时间晚于当前时间且角色不是封禁用户。
     */
    boolean canViewMemberOnlyAnswers(Long userId);
}
