-- ADR 0003：会员资格由会员到期时间决定，角色只保留 0-管理员 1-普通用户 3-封禁用户。
-- 原会员角色（2）的用户改为普通用户；vip_expire_time 保持不变。
UPDATE `user`
SET user_role = 1
WHERE user_role = 2;
