package com.coco8talk.dawnward.user.api;

import java.time.Period;
import java.util.Collection;
import java.util.List;

public interface UserApi {
    /** 按 id 批量查用户展示视图；不存在的 id 略过。 */
    List<UserView> getByIds(Collection<Long> userIds);

    /** 按单个 id 查；不存在返回 null。 */
    UserView getById(Long userId);

    /** 更新指定用户的头像 URL。 */

    /** 按 period 延长会员到期时间（未到期则累计，已到期则从当前时间起算），不改写角色。 */
    void extendMembership(Long userId, Period period);

    void updateAvatar(Long userId, String avatarUrl);
}
