-- 创建数据库
CREATE SCHEMA IF NOT EXISTS dawnward;
USE dawnward;

-- 用户表
CREATE TABLE IF NOT EXISTS user
(
    id                  BIGINT PRIMARY KEY COMMENT '用户ID',
    user_account        VARCHAR(64)                        NOT NULL COMMENT '用户账号',
    user_password       VARCHAR(512)                       NOT NULL COMMENT '账号密码',
    union_id            VARCHAR(256)                       NULL COMMENT '微信开放平台ID',
    mp_open_id          VARCHAR(256)                       NULL COMMENT '微信公众号ID',
    user_name           VARCHAR(64)                        NULL COMMENT '用户名称',
    user_avatar         VARCHAR(1024)                      NULL COMMENT '用户头像',
    user_role           TINYINT  DEFAULT 1                 NOT NULL COMMENT '用户权限 0-管理员-admin 1-普通用户-normal 2-已停用 3-封禁用户-ban',
    user_profile        VARCHAR(512)                       NULL COMMENT '用户简介',
    phone_number        VARCHAR(20)                        NULL COMMENT '手机号',
    email               VARCHAR(256)                       NULL COMMENT '邮箱',
    grade               TINYINT                            NULL COMMENT '年级 1-小学 2-初中 3-高中 4-大一 5-大二 6-大三 7-大四 8-硕士 9-博士',
    work_experience     VARCHAR(512)                       NULL COMMENT '工作经验',
    expertise_direction VARCHAR(512)                       NULL COMMENT '擅长方向',
    vip_number          VARCHAR(256)                       NULL COMMENT '会员编号',
    vip_code            BIGINT                             NULL COMMENT '会员兑换码',
    vip_expire_time     DATETIME                           NULL COMMENT '会员过期时间',
    create_time         DATETIME DEFAULT CURRENT_TIMESTAMP NOT NULL COMMENT '创建时间',
    edit_time           DATETIME DEFAULT CURRENT_TIMESTAMP NOT NULL COMMENT '编辑时间',
    update_time         DATETIME DEFAULT CURRENT_TIMESTAMP NOT NULL ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
    deleted             BIGINT   DEFAULT 0                 NOT NULL COMMENT '逻辑删除 0-正常 其余为被删行id（用于软删后仍可重新注册同账号）',
    share_code          VARCHAR(256)                       NULL COMMENT '分享码',
    invite_user_id      BIGINT                             NULL COMMENT '邀请用户ID',

    -- 账号唯一（软删后 deleted=id，不再与新注册的 deleted=0 冲突）
    UNIQUE KEY uk_user_account_deleted (user_account, deleted),
    -- 登录相关的索引
    INDEX idx_union_id (union_id)
) COMMENT '用户表' DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_unicode_ci;


-- 题库表
CREATE TABLE IF NOT EXISTS question_bank
(
    id             BIGINT PRIMARY KEY COMMENT '题库ID',
    title          VARCHAR(256)                       NOT NULL COMMENT '题库名称',
    picture        VARCHAR(2048)                      NULL COMMENT '题库图片',
    create_user_id BIGINT                             NOT NULL COMMENT '创建用户ID',
    description    TEXT                               NULL COMMENT '题库描述',
    question_count INT      DEFAULT 0                 NOT NULL COMMENT '题目数量',
    create_time    DATETIME DEFAULT CURRENT_TIMESTAMP NOT NULL COMMENT '创建时间',
    edit_time      DATETIME DEFAULT CURRENT_TIMESTAMP NOT NULL COMMENT '编辑时间',
    update_time    DATETIME DEFAULT CURRENT_TIMESTAMP NOT NULL ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
    deleted        BIGINT   DEFAULT 0                 NOT NULL COMMENT '逻辑删除 0-正常 其余为被删行id',

    -- 标题唯一（软删后 deleted=id）
    UNIQUE KEY uk_title_deleted (title, deleted),
    INDEX idx_create_user_id (create_user_id)
) COMMENT '题库表' DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_unicode_ci;


-- 题目表
CREATE TABLE IF NOT EXISTS question
(
    id             BIGINT PRIMARY KEY COMMENT '题目ID',
    title          VARCHAR(256)                                                   NOT NULL COMMENT '题目名称',
    content        TEXT                                                           NULL COMMENT '题目内容',
    answer         TEXT                                                           NULL COMMENT '题目答案',
    create_user_id BIGINT                                                         NOT NULL COMMENT '创建用户ID',
    tags           JSON                                                           NULL COMMENT '题目标签',
    difficulty     TINYINT  DEFAULT 1                                             NOT NULL COMMENT '难度等级 1-简单 2-中等 3-困难',
    view_num       INT      DEFAULT 0                                             NOT NULL COMMENT '浏览量',
    thumb_num      INT      DEFAULT 0                                             NOT NULL COMMENT '点赞量',
    favour_num     INT      DEFAULT 0                                             NOT NULL COMMENT '收藏数',
    need_vip       TINYINT  DEFAULT 0                                             NOT NULL COMMENT '仅会员可见 0-否 1-是',
    review_status  TINYINT  DEFAULT 0                                             NOT NULL COMMENT '当前审核状态（题目可看状态的唯一来源） 0-待审核 1-通过 2-拒绝',
    create_time    DATETIME DEFAULT CURRENT_TIMESTAMP                             NOT NULL COMMENT '创建时间',
    edit_time      DATETIME DEFAULT CURRENT_TIMESTAMP                             NOT NULL COMMENT '编辑时间',
    update_time    DATETIME DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP NOT NULL COMMENT '更新时间',
    deleted        BIGINT   DEFAULT 0                                             NOT NULL COMMENT '逻辑删除 0-正常 其余为被删行id',
    version        INT      DEFAULT 1                                             NOT NULL COMMENT '乐观锁字段',

    -- 标题唯一（软删后 deleted=id）
    UNIQUE KEY uk_title_deleted (title, deleted),
    INDEX idx_user_id (create_user_id),
    -- 审核状态+创建时间复合索引（已覆盖单独按 review_status 过滤，故不再单建 idx_review_status）
    INDEX idx_review_status_create_time (review_status, create_time)
) COMMENT '题目表' DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_unicode_ci;

-- 题目审核表（审核记录只追加；题目“当前/可看状态”以 question.review_status 为准）
CREATE TABLE IF NOT EXISTS question_review
(
    id             BIGINT PRIMARY KEY                 NOT NULL COMMENT '主键ID',
    question_id    BIGINT                             NOT NULL COMMENT '题目ID',
    reviewer_id    BIGINT                             NULL COMMENT '审核人ID',
    review_status  TINYINT                            NOT NULL COMMENT '本次审核结果 1-通过 2-拒绝',
    review_message VARCHAR(512)                       NULL COMMENT '审核意见',
    review_time    DATETIME DEFAULT CURRENT_TIMESTAMP NOT NULL COMMENT '审核时间',

    -- 不使用物理外键：降低锁开销、便于后续分库分表/拆服务，由应用层保证引用完整性
    -- 按题目查审核历史（含按时间排序）
    INDEX idx_question_id_review_time (question_id, review_time),
    -- 按审核人查其审核记录
    INDEX idx_reviewer_id (reviewer_id)
) COMMENT '题目审核表（审核历史）' DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_unicode_ci;

-- 题库-题目关联表
CREATE TABLE IF NOT EXISTS question_bank_question
(
    id               BIGINT PRIMARY KEY COMMENT '关联ID',
    question_bank_id BIGINT                             NOT NULL COMMENT '题库ID',
    question_id      BIGINT                             NOT NULL COMMENT '题目ID',
    create_user_id   BIGINT                             NOT NULL COMMENT '创建用户ID',
    sort_order       INT      DEFAULT 0                 NOT NULL COMMENT '排序',
    create_time      DATETIME DEFAULT CURRENT_TIMESTAMP NOT NULL COMMENT '创建时间',
    update_time      DATETIME DEFAULT CURRENT_TIMESTAMP NOT NULL ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',

    -- 题库内题目唯一（唯一键以 question_bank_id 主导，覆盖“按题库列题目”）
    UNIQUE KEY uk_bank_question (question_bank_id, question_id),
    -- 反向查询：按题目反查所在题库 / 题目删除时清理关联
    INDEX idx_question_id (question_id)
) COMMENT '题库-题目关联表' DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_unicode_ci;

-- 用户收藏表
CREATE TABLE IF NOT EXISTS user_favourite
(
    id          BIGINT PRIMARY KEY COMMENT '收藏ID',
    user_id     BIGINT                             NOT NULL COMMENT '用户ID',
    question_id BIGINT                             NOT NULL COMMENT '题目ID',
    create_time DATETIME DEFAULT CURRENT_TIMESTAMP NOT NULL COMMENT '收藏时间',

    -- 唯一键以 user_id 主导，覆盖“用户的收藏列表”与防重
    UNIQUE KEY uk_user_question (user_id, question_id),
    -- 反向查询：按题目统计/清理收藏
    INDEX idx_question_id (question_id)
) COMMENT '用户收藏表' DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_unicode_ci;

-- 用户点赞表
CREATE TABLE IF NOT EXISTS user_thumb
(
    id          BIGINT PRIMARY KEY COMMENT '点赞ID',
    user_id     BIGINT                             NOT NULL COMMENT '用户ID',
    question_id BIGINT                             NOT NULL COMMENT '题目ID',
    create_time DATETIME DEFAULT CURRENT_TIMESTAMP NOT NULL COMMENT '点赞时间',

    -- 唯一键以 user_id 主导，覆盖“用户的点赞列表”与防重
    UNIQUE KEY uk_user_question (user_id, question_id),
    -- 反向查询：按题目统计/清理点赞（deleteAllThumbsByQuestionId 等）
    INDEX idx_question_id (question_id)
) COMMENT '用户点赞表' DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_unicode_ci;

-- 会员定价配置表（payment 模块：会员等级/时长 -> 价格）
CREATE TABLE IF NOT EXISTS membership_price
(
    id            BIGINT AUTO_INCREMENT PRIMARY KEY COMMENT '主键ID（自增）',
    level_id      INT                                NOT NULL COMMENT '会员等级ID 1-基础 2-高级 3-企业',
    duration_type VARCHAR(16)                        NOT NULL COMMENT '时长类型 MONTH/QUARTER/YEAR',
    duration_value INT                               NOT NULL COMMENT '时长数值 如 1(月) 3(季) 12(年)',
    currency      VARCHAR(8)  DEFAULT 'CNY'          NOT NULL COMMENT '货币代码 ISO 4217 如 CNY/USD',
    amount        DECIMAL(10, 2)                     NOT NULL COMMENT '定价金额，单位元',
    status        TINYINT     DEFAULT 1              NOT NULL COMMENT '状态 1-启用 0-停用',
    created_at    DATETIME    DEFAULT CURRENT_TIMESTAMP NOT NULL COMMENT '创建时间',
    updated_at    DATETIME    DEFAULT CURRENT_TIMESTAMP NOT NULL ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',

    -- 同一等级+时长+币种的定价唯一
    UNIQUE KEY uk_level_duration_currency (level_id, duration_type, duration_value, currency)
) COMMENT '会员定价配置表' DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_unicode_ci;

-- 会员订单表（payment 模块：支付宝下单/回调写入）
CREATE TABLE IF NOT EXISTS membership_order
(
    id             BIGINT PRIMARY KEY COMMENT '会员订单ID，雪花算法生成',
    user_id        BIGINT                             NOT NULL COMMENT '用户ID，关联用户表',
    out_order_no   VARCHAR(64)                        NOT NULL COMMENT '平台订单号，系统生成的唯一订单标识',
    order_no       VARCHAR(128)                       NULL COMMENT '第三方支付订单号（支付宝/微信等），支付成功后回填',
    level_id       INT                                NOT NULL COMMENT '会员等级ID，对应 membership_price.level_id',
    duration_type  VARCHAR(16)                        NOT NULL COMMENT '时长类型 MONTH/QUARTER/YEAR/TRIAL',
    duration_value INT                                NOT NULL COMMENT '时长数值，单位由 duration_type 决定',
    amount         DECIMAL(10, 2)                     NOT NULL COMMENT '实际支付金额，单位元',
    currency       VARCHAR(8)  DEFAULT 'CNY'          NOT NULL COMMENT '货币代码 ISO 4217 如 CNY/USD',
    payment_status VARCHAR(16) DEFAULT 'PENDING'      NOT NULL COMMENT '支付状态 PENDING/PAID/FAILED(含支付宝交易关闭)/REFUNDED，待支付超时仅查询时展示为 EXPIRED 不落库',
    payment_method VARCHAR(16)                        NULL COMMENT '支付方式 ALIPAY/WECHAT/STRIPE',
    start_time     DATETIME                           NULL COMMENT '会员服务生效开始时间',
    end_time       DATETIME                           NULL COMMENT '会员服务到期结束时间',
    created_at     DATETIME    DEFAULT CURRENT_TIMESTAMP NOT NULL COMMENT '记录创建时间',
    updated_at     DATETIME    DEFAULT CURRENT_TIMESTAMP NOT NULL ON UPDATE CURRENT_TIMESTAMP COMMENT '记录最后更新时间',

    -- 平台订单号唯一（幂等/防重）
    UNIQUE KEY uk_out_order_no (out_order_no),
    -- 支付回调按第三方订单号查单
    INDEX idx_order_no (order_no),
    -- 按用户查其会员订单
    INDEX idx_user_id (user_id)
) COMMENT '会员订单表' DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_unicode_ci;
