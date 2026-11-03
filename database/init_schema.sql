-- ============================================================================
-- 校园二手交易与物品流转平台 - 数据库初始化脚本
-- 数据库: campus_trade
-- 字符集: utf8mb4 (支持完整中文与 emoji)
-- 引擎: InnoDB
-- 主键策略: UUID (varchar(36))，与 MyBatis-Plus assign_uuid 配置一致
-- 外键: 物理外键 (支持级联删除/更新)
-- ============================================================================

CREATE DATABASE IF NOT EXISTS `campus_trade`
    DEFAULT CHARACTER SET utf8mb4
    DEFAULT COLLATE utf8mb4_unicode_ci;

USE `campus_trade`;

-- ============================================================================
-- 1. 账号与信用模块
-- ============================================================================

-- 1.1 用户账号表 (user_account)
-- 对应领域类: UserAccount | 数据字典: DD-01 ~ DD-05
-- 账号状态 (SMU-01): UNVERIFIED, VERIFYING, ACTIVE, RESTRICTED, BANNED
-- 认证状态: UNSUBMITTED, VERIFYING, VERIFIED, FAILED
CREATE TABLE IF NOT EXISTS `user_account` (
    `id`                VARCHAR(36)  NOT NULL COMMENT '账号编号 (UUID, DD-01)',
    `student_id`        VARCHAR(12)  NOT NULL COMMENT '学号 (8-12位数字, 全局唯一, DD-02)',
    `nickname`          VARCHAR(16)  NOT NULL COMMENT '昵称 (2-16字符, DD-03)',
    `real_name`         VARCHAR(50)  NOT NULL COMMENT '真实姓名 (与统一身份认证一致)',
    `college`           VARCHAR(50)  NOT NULL COMMENT '学院',
    `phone`             VARCHAR(20)           COMMENT '手机号 (联系方式)',
    `email`             VARCHAR(100)          COMMENT '校园邮箱',
    `usual_delivery_place` VARCHAR(100)       COMMENT '常用交付地点',
    `auth_status`       VARCHAR(20)  NOT NULL DEFAULT 'UNSUBMITTED'
                        COMMENT '认证状态: UNSUBMITTED/VERIFYING/VERIFIED/FAILED (DD-05)',
    `account_status`    VARCHAR(20)  NOT NULL DEFAULT 'UNVERIFIED'
                        COMMENT '账号状态: UNVERIFIED/VERIFYING/ACTIVE/RESTRICTED/BANNED (DD-04)',
    `failed_auth_count` INT          NOT NULL DEFAULT 0 COMMENT '连续认证失败次数 (≤3次退回)',
    `last_login_at`     DATETIME              COMMENT '最后登录时间',
    `session_expires_at` DATETIME             COMMENT '会话过期时间 (30分钟无操作)',
    `created_at`        DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    `updated_at`        DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
    PRIMARY KEY (`id`),
    UNIQUE KEY `uk_student_id` (`student_id`),
    INDEX `idx_account_status` (`account_status`),
    INDEX `idx_auth_status` (`auth_status`),
    INDEX `idx_college` (`college`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='用户账号表';

-- 1.2 认证申请记录表 (auth_application)
-- 对应领域类: 认证申请 | 记录每次认证申请与 IF-01 调用的结果
CREATE TABLE IF NOT EXISTS `auth_application` (
    `id`                VARCHAR(36)  NOT NULL COMMENT '申请记录编号',
    `user_id`           VARCHAR(36)  NOT NULL COMMENT '用户ID',
    `student_id`        VARCHAR(12)  NOT NULL COMMENT '申请时填写的学号',
    `real_name`         VARCHAR(50)  NOT NULL COMMENT '申请时填写的真实姓名',
    `college`           VARCHAR(50)  NOT NULL COMMENT '申请时填写的学院',
    `result`            VARCHAR(20)           COMMENT '认证结果: PASS/FAIL/TIMEOUT',
    `fail_reason`       VARCHAR(300)          COMMENT '失败原因',
    `verified_at`       DATETIME              COMMENT '认证完成时间',
    `created_at`        DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '申请时间',
    PRIMARY KEY (`id`),
    INDEX `idx_user_id` (`user_id`),
    INDEX `idx_created_at` (`created_at`),
    CONSTRAINT `fk_auth_app_user` FOREIGN KEY (`user_id`) REFERENCES `user_account`(`id`) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='认证申请记录表';

-- 1.3 信用档案表 (credit_profile)
-- 对应领域类: 信用档案 | FR-02-05 ~ FR-02-07
CREATE TABLE IF NOT EXISTS `credit_profile` (
    `id`                VARCHAR(36)  NOT NULL COMMENT '档案编号',
    `user_id`           VARCHAR(36)  NOT NULL COMMENT '用户ID (一对一)',
    `total_transactions` INT        NOT NULL DEFAULT 0 COMMENT '累计成交次数',
    `positive_reviews`  INT          NOT NULL DEFAULT 0 COMMENT '好评数 (评分≥4)',
    `negative_reviews`  INT          NOT NULL DEFAULT 0 COMMENT '差评数 (评分≤2)',
    `violation_count`   INT          NOT NULL DEFAULT 0 COMMENT '违规次数',
    `avg_rating`        DECIMAL(2,1) NOT NULL DEFAULT 0.0 COMMENT '平均评分 (1.0-5.0)',
    `created_at`        DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
    `updated_at`        DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    PRIMARY KEY (`id`),
    UNIQUE KEY `uk_user_id` (`user_id`),
    CONSTRAINT `fk_credit_user` FOREIGN KEY (`user_id`) REFERENCES `user_account`(`id`) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='信用档案表';


-- ============================================================================
-- 2. 商品与检索模块
-- ============================================================================

-- 2.1 商品分类表 (category)
CREATE TABLE IF NOT EXISTS `category` (
    `id`                VARCHAR(36)  NOT NULL COMMENT '分类编号',
    `name`              VARCHAR(50)  NOT NULL COMMENT '分类名称 (教材/电子产品/运动器材/生活用品/票券/其他)',
    `sort_order`        INT          NOT NULL DEFAULT 0 COMMENT '排序序号',
    `is_active`         TINYINT(1)   NOT NULL DEFAULT 1 COMMENT '是否启用',
    `created_at`        DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
    `updated_at`        DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    PRIMARY KEY (`id`),
    UNIQUE KEY `uk_name` (`name`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='商品分类表';

-- 2.2 商品表 (item)
-- 对应领域类: Item | 数据字典: DD-06 ~ DD-13
-- 商品状态 (SMI-01): DRAFT / PENDING_REVIEW / REJECTED / LISTED / RESERVED / SOLD / DELISTED / FROZEN
-- 成色: BRAND_NEW / LIKE_NEW / LIGHTLY_USED / HEAVILY_USED
-- 交付方式: IN_PERSON / CAMPUS_DELIVERY
CREATE TABLE IF NOT EXISTS `item` (
    `id`                VARCHAR(36)  NOT NULL COMMENT '商品编号 (UUID, DD-06)',
    `seller_id`         VARCHAR(36)  NOT NULL COMMENT '卖家ID',
    `category_id`       VARCHAR(36)  NOT NULL COMMENT '分类ID',
    `title`             VARCHAR(40)  NOT NULL COMMENT '商品标题 (4-40字符, DD-07)',
    `description`       VARCHAR(1000) NOT NULL COMMENT '商品描述 (≤1000字, DD-08)',
    `price`             DECIMAL(10,2) NOT NULL COMMENT '价格 (0.10-5000.00元, BR-02, DD-09)',
    `item_condition`    VARCHAR(30)  NOT NULL COMMENT '成色: BRAND_NEW/LIKE_NEW/LIGHTLY_USED/HEAVILY_USED (DD-10)',
    `delivery_method`   VARCHAR(30)  NOT NULL COMMENT '交付方式: IN_PERSON/CAMPUS_DELIVERY (DD-11)',
    `status`            VARCHAR(30)  NOT NULL DEFAULT 'DRAFT'
                        COMMENT '商品状态: DRAFT/PENDING_REVIEW/REJECTED/LISTED/RESERVED/SOLD/DELISTED/FROZEN (DD-13)',
    `is_high_risk`      TINYINT(1)   NOT NULL DEFAULT 0 COMMENT '是否标记为高风险(疑似违禁)',
    `reject_reason`     VARCHAR(300)          COMMENT '驳回理由 (DD-28)',
    `view_count`        INT          NOT NULL DEFAULT 0 COMMENT '浏览次数',
    `consultation_count` INT         NOT NULL DEFAULT 0 COMMENT '咨询次数',
    `favorite_count`    INT          NOT NULL DEFAULT 0 COMMENT '收藏次数',
    `published_at`      DATETIME              COMMENT '首次提交审核时间',
    `listed_at`         DATETIME              COMMENT '上架时间',
    `created_at`        DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    `updated_at`        DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
    PRIMARY KEY (`id`),
    INDEX `idx_seller_id` (`seller_id`),
    INDEX `idx_category_id` (`category_id`),
    INDEX `idx_status` (`status`),
    INDEX `idx_price` (`price`),
    INDEX `idx_published_at` (`published_at`),
    INDEX `idx_listed_at` (`listed_at`),
    FULLTEXT INDEX `ft_title_description` (`title`, `description`) COMMENT '全文索引用于关键词搜索',
    CONSTRAINT `fk_item_seller` FOREIGN KEY (`seller_id`) REFERENCES `user_account`(`id`) ON DELETE CASCADE,
    CONSTRAINT `fk_item_category` FOREIGN KEY (`category_id`) REFERENCES `category`(`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='商品表';

-- 2.3 商品图片表 (item_image)
-- 对应领域类: ItemImage | DD-12
CREATE TABLE IF NOT EXISTS `item_image` (
    `id`                VARCHAR(36)  NOT NULL COMMENT '图片编号',
    `item_id`           VARCHAR(36)  NOT NULL COMMENT '商品ID',
    `image_url`         VARCHAR(500) NOT NULL COMMENT '图片URL (对象存储预签名地址, DD-12)',
    `sort_order`        INT          NOT NULL DEFAULT 0 COMMENT '排序序号 (1-9)',
    `created_at`        DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (`id`),
    INDEX `idx_item_id` (`item_id`),
    CONSTRAINT `fk_item_image_item` FOREIGN KEY (`item_id`) REFERENCES `item`(`id`) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='商品图片表';

-- 2.4 收藏记录表 (favorite)
-- 对应领域类: 收藏记录 | FR-05-01 ~ FR-05-02
CREATE TABLE IF NOT EXISTS `favorite` (
    `id`                VARCHAR(36)  NOT NULL COMMENT '收藏编号',
    `user_id`           VARCHAR(36)  NOT NULL COMMENT '用户ID',
    `item_id`           VARCHAR(36)  NOT NULL COMMENT '商品ID',
    `created_at`        DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (`id`),
    UNIQUE KEY `uk_user_item` (`user_id`, `item_id`),
    INDEX `idx_user_id` (`user_id`),
    INDEX `idx_item_id` (`item_id`),
    CONSTRAINT `fk_fav_user` FOREIGN KEY (`user_id`) REFERENCES `user_account`(`id`) ON DELETE CASCADE,
    CONSTRAINT `fk_fav_item` FOREIGN KEY (`item_id`) REFERENCES `item`(`id`) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='收藏记录表';

-- 2.5 咨询会话表 (consultation)
-- 对应领域类: 咨询会话 | FR-05-03 ~ FR-05-05
CREATE TABLE IF NOT EXISTS `consultation` (
    `id`                VARCHAR(36)  NOT NULL COMMENT '会话编号',
    `item_id`           VARCHAR(36)  NOT NULL COMMENT '关联商品ID',
    `buyer_id`          VARCHAR(36)  NOT NULL COMMENT '买家ID (咨询发起方)',
    `seller_id`         VARCHAR(36)  NOT NULL COMMENT '卖家ID',
    `status`            VARCHAR(20)  NOT NULL DEFAULT 'ACTIVE' COMMENT '会话状态: ACTIVE/CLOSED',
    `last_message_at`   DATETIME              COMMENT '最后消息时间',
    `created_at`        DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
    `updated_at`        DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    PRIMARY KEY (`id`),
    INDEX `idx_item_id` (`item_id`),
    INDEX `idx_buyer_id` (`buyer_id`),
    INDEX `idx_seller_id` (`seller_id`),
    CONSTRAINT `fk_cons_item` FOREIGN KEY (`item_id`) REFERENCES `item`(`id`) ON DELETE CASCADE,
    CONSTRAINT `fk_cons_buyer` FOREIGN KEY (`buyer_id`) REFERENCES `user_account`(`id`) ON DELETE CASCADE,
    CONSTRAINT `fk_cons_seller` FOREIGN KEY (`seller_id`) REFERENCES `user_account`(`id`) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='咨询会话表';

-- 2.6 咨询消息表 (consultation_message)
CREATE TABLE IF NOT EXISTS `consultation_message` (
    `id`                VARCHAR(36)  NOT NULL COMMENT '消息编号',
    `consultation_id`   VARCHAR(36)  NOT NULL COMMENT '会话ID',
    `sender_id`         VARCHAR(36)  NOT NULL COMMENT '发送者ID',
    `content`           TEXT         NOT NULL COMMENT '消息内容',
    `created_at`        DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '发送时间',
    PRIMARY KEY (`id`),
    INDEX `idx_consultation_id` (`consultation_id`),
    INDEX `idx_created_at` (`created_at`),
    CONSTRAINT `fk_msg_consultation` FOREIGN KEY (`consultation_id`) REFERENCES `consultation`(`id`) ON DELETE CASCADE,
    CONSTRAINT `fk_msg_sender` FOREIGN KEY (`sender_id`) REFERENCES `user_account`(`id`) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='咨询消息表';


-- ============================================================================
-- 3. 交易与交付模块
-- ============================================================================

-- 3.1 订单表 (order_ticket)
-- 对应领域类: Order | 数据字典: DD-14 ~ DD-16
-- 订单状态 (SMO-01): PENDING_SELLER_CONFIRM / PENDING_HANDOVER / RETURNING / DISPUTING / COMPLETED / CANCELLED
CREATE TABLE IF NOT EXISTS `order_ticket` (
    `id`                VARCHAR(36)  NOT NULL COMMENT '订单编号 (UUID, DD-14)',
    `item_id`           VARCHAR(36)  NOT NULL COMMENT '商品ID',
    `buyer_id`          VARCHAR(36)  NOT NULL COMMENT '买家ID',
    `seller_id`         VARCHAR(36)  NOT NULL COMMENT '卖家ID',
    `price`             DECIMAL(10,2) NOT NULL COMMENT '成交价格 (DD-09)',
    `delivery_method`   VARCHAR(30)  NOT NULL COMMENT '交付方式 (DD-11)',
    `agreed_delivery_time` DATETIME  NOT NULL COMMENT '约定交付时间 (DD-16)',
    `agreed_delivery_place` VARCHAR(100) COMMENT '约定交付地点',
    `status`            VARCHAR(30)  NOT NULL DEFAULT 'PENDING_SELLER_CONFIRM'
                        COMMENT '订单状态: PENDING_SELLER_CONFIRM/PENDING_HANDOVER/RETURNING/DISPUTING/COMPLETED/CANCELLED (DD-15)',
    `cancel_reason`     VARCHAR(300)          COMMENT '取消原因',
    `paid_offline`      TINYINT(1)   NOT NULL DEFAULT 0 COMMENT '线下已收款 (卖家勾选标记)',
    `created_at`        DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
    `updated_at`        DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    PRIMARY KEY (`id`),
    INDEX `idx_item_id` (`item_id`),
    INDEX `idx_buyer_id` (`buyer_id`),
    INDEX `idx_seller_id` (`seller_id`),
    INDEX `idx_status` (`status`),
    INDEX `idx_created_at` (`created_at`),
    UNIQUE KEY `uk_item_buyer_active` (`item_id`, `buyer_id`, `status`(10)) COMMENT '同一商品同一买家只有一个有效订单',
    CONSTRAINT `fk_order_item` FOREIGN KEY (`item_id`) REFERENCES `item`(`id`),
    CONSTRAINT `fk_order_buyer` FOREIGN KEY (`buyer_id`) REFERENCES `user_account`(`id`),
    CONSTRAINT `fk_order_seller` FOREIGN KEY (`seller_id`) REFERENCES `user_account`(`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='订单表';

-- 3.2 交付记录表 (handover_record)
-- 对应领域类: 交付记录 | 数据字典: DD-17 ~ DD-18 | FR-07-01 ~ FR-07-02
CREATE TABLE IF NOT EXISTS `handover_record` (
    `id`                VARCHAR(36)  NOT NULL COMMENT '记录编号',
    `order_id`          VARCHAR(36)  NOT NULL COMMENT '订单ID (一对一)',
    `actual_delivery_time` DATETIME  NOT NULL COMMENT '实际交付时间 (DD-17)',
    `delivery_place`    VARCHAR(60)  NOT NULL COMMENT '交付地点 (≤60字符, DD-18)',
    `delivery_method`   VARCHAR(30)  NOT NULL COMMENT '交付方式',
    `seller_recorded`   TINYINT(1)   NOT NULL DEFAULT 0 COMMENT '卖家已登记',
    `buyer_confirmed`   TINYINT(1)   NOT NULL DEFAULT 0 COMMENT '买家已确认',
    `created_at`        DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
    `updated_at`        DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    PRIMARY KEY (`id`),
    UNIQUE KEY `uk_order_id` (`order_id`),
    CONSTRAINT `fk_handover_order` FOREIGN KEY (`order_id`) REFERENCES `order_ticket`(`id`) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='交付记录表';

-- 3.3 交付凭证表 (handover_evidence)
-- 对应领域类: 交付凭证 | DD-12
CREATE TABLE IF NOT EXISTS `handover_evidence` (
    `id`                VARCHAR(36)  NOT NULL COMMENT '凭证编号',
    `handover_record_id` VARCHAR(36) NOT NULL COMMENT '交付记录ID',
    `image_url`         VARCHAR(500) NOT NULL COMMENT '凭证图片URL (1-3张)',
    `created_at`        DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (`id`),
    INDEX `idx_handover_record_id` (`handover_record_id`),
    CONSTRAINT `fk_evidence_handover` FOREIGN KEY (`handover_record_id`) REFERENCES `handover_record`(`id`) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='交付凭证表';

-- 3.4 退货申请表 (return_request)
-- 对应领域类: 退货申请 | FR-07-05 ~ FR-07-06 | SMO-01-ST-21 ~ ST-23
CREATE TABLE IF NOT EXISTS `return_request` (
    `id`                VARCHAR(36)  NOT NULL COMMENT '退货编号',
    `order_id`          VARCHAR(36)  NOT NULL COMMENT '订单ID',
    `buyer_id`          VARCHAR(36)  NOT NULL COMMENT '买家ID (发起方)',
    `seller_id`         VARCHAR(36)  NOT NULL COMMENT '卖家ID',
    `reason`            TEXT         NOT NULL COMMENT '退货理由',
    `seller_response`   VARCHAR(20)  NOT NULL DEFAULT 'PENDING' COMMENT '卖家响应: PENDING/ACCEPTED/REJECTED',
    `seller_response_at` DATETIME             COMMENT '卖家响应时间',
    `created_at`        DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
    `updated_at`        DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    PRIMARY KEY (`id`),
    UNIQUE KEY `uk_order_id` (`order_id`),
    INDEX `idx_buyer_id` (`buyer_id`),
    INDEX `idx_seller_id` (`seller_id`),
    CONSTRAINT `fk_return_order` FOREIGN KEY (`order_id`) REFERENCES `order_ticket`(`id`) ON DELETE CASCADE,
    CONSTRAINT `fk_return_buyer` FOREIGN KEY (`buyer_id`) REFERENCES `user_account`(`id`),
    CONSTRAINT `fk_return_seller` FOREIGN KEY (`seller_id`) REFERENCES `user_account`(`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='退货申请表';

-- 3.5 纠纷工单表 (dispute_ticket)
-- 对应领域类: 纠纷工单 | FR-07-06 | SMO-01-ST-23 ~ ST-25
CREATE TABLE IF NOT EXISTS `dispute_ticket` (
    `id`                VARCHAR(36)  NOT NULL COMMENT '工单编号',
    `order_id`          VARCHAR(36)  NOT NULL COMMENT '订单ID',
    `initiator`         VARCHAR(20)  NOT NULL COMMENT '发起方: BUYER/SELLER/SYSTEM',
    `status`            VARCHAR(20)  NOT NULL DEFAULT 'OPEN' COMMENT '工单状态: OPEN/RESOLVED',
    `resolution`        TEXT                  COMMENT '结案结论',
    `resolved_by`       VARCHAR(36)           COMMENT '结案人ID (管理员)',
    `resolved_at`       DATETIME              COMMENT '结案时间',
    `created_at`        DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
    `updated_at`        DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    PRIMARY KEY (`id`),
    UNIQUE KEY `uk_order_id` (`order_id`),
    INDEX `idx_status` (`status`),
    CONSTRAINT `fk_dispute_order` FOREIGN KEY (`order_id`) REFERENCES `order_ticket`(`id`) ON DELETE CASCADE,
    CONSTRAINT `fk_dispute_resolver` FOREIGN KEY (`resolved_by`) REFERENCES `user_account`(`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='纠纷工单表';


-- ============================================================================
-- 4. 评价与治理模块
-- ============================================================================

-- 4.1 评价表 (review)
-- 对应领域类: 评价 | FR-08-01 ~ FR-08-05 | 数据字典: DD-24 ~ DD-25
CREATE TABLE IF NOT EXISTS `review` (
    `id`                VARCHAR(36)  NOT NULL COMMENT '评价编号',
    `order_id`          VARCHAR(36)  NOT NULL COMMENT '订单ID',
    `reviewer_id`       VARCHAR(36)  NOT NULL COMMENT '评价人ID',
    `reviewee_id`       VARCHAR(36)  NOT NULL COMMENT '被评价人ID',
    `rating`            TINYINT      NOT NULL COMMENT '评分 (1-5 整数, DD-24)',
    `content`           VARCHAR(500)          COMMENT '评价内容 (≤500字, DD-25)',
    `is_anonymous`      TINYINT(1)   NOT NULL DEFAULT 0 COMMENT '是否匿名展示',
    `created_at`        DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '评价时间',
    PRIMARY KEY (`id`),
    UNIQUE KEY `uk_order_reviewer` (`order_id`, `reviewer_id`) COMMENT '同一订单每人仅一条评价',
    INDEX `idx_reviewer_id` (`reviewer_id`),
    INDEX `idx_reviewee_id` (`reviewee_id`),
    CONSTRAINT `fk_review_order` FOREIGN KEY (`order_id`) REFERENCES `order_ticket`(`id`) ON DELETE CASCADE,
    CONSTRAINT `fk_review_reviewer` FOREIGN KEY (`reviewer_id`) REFERENCES `user_account`(`id`),
    CONSTRAINT `fk_review_reviewee` FOREIGN KEY (`reviewee_id`) REFERENCES `user_account`(`id`),
    CONSTRAINT `chk_review_rating` CHECK (`rating` >= 1 AND `rating` <= 5)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='评价表';

-- 4.2 举报单表 (report_ticket)
-- 对应领域类: 举报单 | FR-09-01 ~ FR-09-03 | 数据字典: DD-19 ~ DD-21
-- 举报状态 (SMRP-01): PENDING / VERIFYING / DISMISSED / DISPATCHED / APPEALING / EFFECTIVE
-- 举报类型: FALSE_INFO / CONTRABAND / FRAUD / HARASSMENT / INFRINGEMENT
CREATE TABLE IF NOT EXISTS `report_ticket` (
    `id`                VARCHAR(36)  NOT NULL COMMENT '举报编号',
    `reporter_id`       VARCHAR(36)  NOT NULL COMMENT '举报人ID (DD-20, 敏感隐藏)',
    `reported_user_id`  VARCHAR(36)           COMMENT '被举报用户ID (可为空, 若举报商品则关联商品)',
    `reported_item_id`  VARCHAR(36)           COMMENT '被举报商品ID (可为空)',
    `report_type`       VARCHAR(30)  NOT NULL COMMENT '举报类型: FALSE_INFO/CONTRABAND/FRAUD/HARASSMENT/INFRINGEMENT (DD-19)',
    `description`       TEXT         NOT NULL COMMENT '事实描述',
    `status`            VARCHAR(30)  NOT NULL DEFAULT 'PENDING'
                        COMMENT '举报状态: PENDING/VERIFYING/DISMISSED/DISPATCHED/APPEALING/EFFECTIVE (DD-21)',
    `reviewer_id`       VARCHAR(36)           COMMENT '审核员ID (领取人)',
    `reviewed_at`       DATETIME              COMMENT '审核完成时间',
    `created_at`        DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
    `updated_at`        DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    PRIMARY KEY (`id`),
    INDEX `idx_reporter_id` (`reporter_id`),
    INDEX `idx_reported_user_id` (`reported_user_id`),
    INDEX `idx_reported_item_id` (`reported_item_id`),
    INDEX `idx_status` (`status`),
    INDEX `idx_reviewer_id` (`reviewer_id`),
    INDEX `idx_created_at` (`created_at`),
    CONSTRAINT `fk_report_reporter` FOREIGN KEY (`reporter_id`) REFERENCES `user_account`(`id`),
    CONSTRAINT `fk_report_reported_user` FOREIGN KEY (`reported_user_id`) REFERENCES `user_account`(`id`),
    CONSTRAINT `fk_report_reported_item` FOREIGN KEY (`reported_item_id`) REFERENCES `item`(`id`),
    CONSTRAINT `fk_report_reviewer` FOREIGN KEY (`reviewer_id`) REFERENCES `user_account`(`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='举报单表';

-- 4.3 举报证据表 (report_evidence)
CREATE TABLE IF NOT EXISTS `report_evidence` (
    `id`                VARCHAR(36)  NOT NULL COMMENT '证据编号',
    `report_id`         VARCHAR(36)  NOT NULL COMMENT '举报单ID',
    `image_url`         VARCHAR(500) NOT NULL COMMENT '证据图片URL',
    `created_at`        DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (`id`),
    INDEX `idx_report_id` (`report_id`),
    CONSTRAINT `fk_evidence_report` FOREIGN KEY (`report_id`) REFERENCES `report_ticket`(`id`) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='举报证据表';

-- 4.4 处置记录表 (sanction_record)
-- 对应领域类: 处置记录 | FR-09-06 ~ FR-09-07 | BR-13 | 数据字典: DD-22 ~ DD-23
-- 处置类型: WARNING / DELIST_ITEM / FREEZE_ITEM / RESTRICT_ACCOUNT / BAN_ACCOUNT
-- 严重等级: 1(一级轻微) / 2(二级一般) / 3(三级严重) / 4(四级极其严重)
CREATE TABLE IF NOT EXISTS `sanction_record` (
    `id`                VARCHAR(36)  NOT NULL COMMENT '处置编号 (DD-22)',
    `report_id`         VARCHAR(36)           COMMENT '关联举报单ID (若由举报触发)',
    `user_id`           VARCHAR(36)  NOT NULL COMMENT '被处置人ID',
    `item_id`           VARCHAR(36)           COMMENT '被处置商品ID (商品级处置时填写)',
    `sanction_type`     VARCHAR(30)  NOT NULL COMMENT '处置类型: WARNING/DELIST_ITEM/FREEZE_ITEM/RESTRICT_ACCOUNT/BAN_ACCOUNT (DD-22)',
    `severity_level`    TINYINT      NOT NULL COMMENT '严重等级: 1/2/3/4 (BR-13)',
    `basis_items`       VARCHAR(500) NOT NULL COMMENT '依据条目 (规则编号列表, 如"BR-13①,BR-13②", DD-23)',
    `executed_by`       VARCHAR(36)  NOT NULL COMMENT '执行人ID (管理员)',
    `executed_at`       DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '执行时间',
    `start_date`        DATE                  COMMENT '开始日期',
    `end_date`          DATE                  COMMENT '结束日期 (限权/冻结等有时效的处置)',
    `note`              TEXT                  COMMENT '备注说明',
    `created_at`        DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
    `updated_at`        DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    PRIMARY KEY (`id`),
    INDEX `idx_report_id` (`report_id`),
    INDEX `idx_user_id` (`user_id`),
    INDEX `idx_item_id` (`item_id`),
    INDEX `idx_executed_by` (`executed_by`),
    INDEX `idx_sanction_type` (`sanction_type`),
    CONSTRAINT `fk_sanction_report` FOREIGN KEY (`report_id`) REFERENCES `report_ticket`(`id`),
    CONSTRAINT `fk_sanction_user` FOREIGN KEY (`user_id`) REFERENCES `user_account`(`id`),
    CONSTRAINT `fk_sanction_item` FOREIGN KEY (`item_id`) REFERENCES `item`(`id`),
    CONSTRAINT `fk_sanction_executor` FOREIGN KEY (`executed_by`) REFERENCES `user_account`(`id`),
    CONSTRAINT `chk_sanction_severity` CHECK (`severity_level` >= 1 AND `severity_level` <= 4)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='处置记录表';

-- 4.5 申诉单表 (appeal)
-- 对应领域类: 申诉单 | FR-09-08 ~ FR-09-09 | BR-14
CREATE TABLE IF NOT EXISTS `appeal` (
    `id`                VARCHAR(36)  NOT NULL COMMENT '申诉编号',
    `sanction_id`       VARCHAR(36)  NOT NULL COMMENT '被申诉的处置记录ID',
    `appellant_id`      VARCHAR(36)  NOT NULL COMMENT '申诉人ID (被处置人)',
    `reason`            TEXT         NOT NULL COMMENT '申诉理由',
    `status`            VARCHAR(20)  NOT NULL DEFAULT 'PENDING' COMMENT '申诉状态: PENDING/SUSTAINED/OVERTURNED',
    `reviewer_id`       VARCHAR(36)           COMMENT '复核人ID (管理员)',
    `review_comment`    TEXT                  COMMENT '复核意见',
    `reviewed_at`       DATETIME              COMMENT '复核时间',
    `created_at`        DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
    `updated_at`        DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    PRIMARY KEY (`id`),
    UNIQUE KEY `uk_sanction_id` (`sanction_id`) COMMENT '同一处置仅一次申诉',
    INDEX `idx_appellant_id` (`appellant_id`),
    INDEX `idx_status` (`status`),
    CONSTRAINT `fk_appeal_sanction` FOREIGN KEY (`sanction_id`) REFERENCES `sanction_record`(`id`) ON DELETE CASCADE,
    CONSTRAINT `fk_appeal_appellant` FOREIGN KEY (`appellant_id`) REFERENCES `user_account`(`id`),
    CONSTRAINT `fk_appeal_reviewer` FOREIGN KEY (`reviewer_id`) REFERENCES `user_account`(`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='申诉单表';

-- 4.6 审核记录表 (audit_record)
-- 对应领域类: 审核记录 | FR-09-04 ~ FR-09-05 | 数据字典: DD-28
CREATE TABLE IF NOT EXISTS `audit_record` (
    `id`                VARCHAR(36)  NOT NULL COMMENT '审核记录编号',
    `item_id`           VARCHAR(36)           COMMENT '商品ID (商品审核时填写)',
    `report_id`         VARCHAR(36)           COMMENT '举报单ID (举报初核时填写)',
    `auditor_id`        VARCHAR(36)  NOT NULL COMMENT '审核员ID',
    `audit_type`        VARCHAR(30)  NOT NULL COMMENT '审核类型: ITEM_AUDIT/REPORT_REVIEW',
    `conclusion`        VARCHAR(20)  NOT NULL COMMENT '结论: APPROVED/REJECTED',
    `reject_reason`     VARCHAR(300)          COMMENT '驳回/不通过理由 (条件必填, DD-28)',
    `created_at`        DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (`id`),
    INDEX `idx_item_id` (`item_id`),
    INDEX `idx_report_id` (`report_id`),
    INDEX `idx_auditor_id` (`auditor_id`),
    INDEX `idx_audit_type` (`audit_type`),
    INDEX `idx_created_at` (`created_at`),
    CONSTRAINT `fk_audit_item` FOREIGN KEY (`item_id`) REFERENCES `item`(`id`),
    CONSTRAINT `fk_audit_report` FOREIGN KEY (`report_id`) REFERENCES `report_ticket`(`id`),
    CONSTRAINT `fk_audit_auditor` FOREIGN KEY (`auditor_id`) REFERENCES `user_account`(`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='审核记录表';


-- ============================================================================
-- 5. 通知与状态历史模块
-- ============================================================================

-- 5.1 通知消息表 (notification)
-- FR-11-01 ~ FR-11-05 | DD-27
CREATE TABLE IF NOT EXISTS `notification` (
    `id`                VARCHAR(36)  NOT NULL COMMENT '通知编号',
    `recipient_id`      VARCHAR(36)  NOT NULL COMMENT '接收人ID',
    `title`             VARCHAR(100) NOT NULL COMMENT '通知标题',
    `summary`           VARCHAR(100) NOT NULL COMMENT '内容摘要 (≤100字, DD-27)',
    `is_read`           TINYINT(1)   NOT NULL DEFAULT 0 COMMENT '是否已读',
    `notification_type` VARCHAR(30)  NOT NULL COMMENT '通知类型: AUDIT_RESULT/ORDER_UPDATE/DELIVERY/REPORT_RESULT/APPEAL_RESULT/REMINDER',
    `related_entity_type` VARCHAR(30) COMMENT '关联实体类型: ITEM/ORDER/REPORT/SANCTION',
    `related_entity_id` VARCHAR(36)           COMMENT '关联实体ID',
    `created_at`        DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (`id`),
    INDEX `idx_recipient_id` (`recipient_id`),
    INDEX `idx_is_read` (`is_read`),
    INDEX `idx_created_at` (`created_at`),
    CONSTRAINT `fk_notification_recipient` FOREIGN KEY (`recipient_id`) REFERENCES `user_account`(`id`) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='通知消息表';

-- 5.2 状态变更日志表 (state_transition_log)
-- 用于记录商品/订单/举报/账号的状态变更历史，支持审计追溯 (QA-14)
CREATE TABLE IF NOT EXISTS `state_transition_log` (
    `id`                VARCHAR(36)  NOT NULL COMMENT '日志编号',
    `entity_type`       VARCHAR(20)  NOT NULL COMMENT '实体类型: ITEM/ORDER/REPORT/ACCOUNT',
    `entity_id`         VARCHAR(36)  NOT NULL COMMENT '实体ID',
    `from_status`       VARCHAR(30)           COMMENT '变更前状态',
    `to_status`         VARCHAR(30)  NOT NULL COMMENT '变更后状态',
    `operator_id`       VARCHAR(36)           COMMENT '操作人ID (系统操作为空)',
    `triggered_by`      VARCHAR(100)          COMMENT '触发事件描述 (如"买家创建订单""审核员通过审核")',
    `created_at`        DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (`id`),
    INDEX `idx_entity` (`entity_type`, `entity_id`),
    INDEX `idx_operator_id` (`operator_id`),
    INDEX `idx_created_at` (`created_at`),
    CONSTRAINT `fk_state_log_operator` FOREIGN KEY (`operator_id`) REFERENCES `user_account`(`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='状态变更日志表';


-- ============================================================================
-- 6. 统计模块
-- ============================================================================

-- 6.1 统计指标表 (statistics_metric)
-- FR-10-01 ~ FR-10-06 | DD-26 | 由定时器每日汇总生成
CREATE TABLE IF NOT EXISTS `statistics_metric` (
    `id`                VARCHAR(36)  NOT NULL COMMENT '统计编号',
    `metric_type`       VARCHAR(30)  NOT NULL COMMENT '指标类型: ITEM/ORDER/GOVERNANCE/USER',
    `metric_key`        VARCHAR(50)  NOT NULL COMMENT '指标键 (如 "daily_listed_count")',
    `metric_date`       DATE         NOT NULL COMMENT '统计日期',
    `dimension`         VARCHAR(50)           COMMENT '维度 (如分类名称)',
    `dimension_value`   VARCHAR(50)           COMMENT '维度值',
    `metric_value`      DECIMAL(15,2) NOT NULL COMMENT '指标值 (DD-26)',
    `created_at`        DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (`id`),
    UNIQUE KEY `uk_metric` (`metric_type`, `metric_key`, `metric_date`, `dimension`, `dimension_value`),
    INDEX `idx_metric_date` (`metric_date`),
    INDEX `idx_metric_type` (`metric_type`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='统计指标表';


-- ============================================================================
-- 7. 初始化数据 (基础分类)
-- ============================================================================

INSERT INTO `category` (`id`, `name`, `sort_order`) VALUES
('cat-textbook',       '教材',          1),
('cat-electronics',    '电子产品',      2),
('cat-sports',         '运动器材',      3),
('cat-daily',          '生活用品',      4),
('cat-ticket',         '票券',          5),
('cat-other',          '其他',          6)
ON DUPLICATE KEY UPDATE `name` = VALUES(`name`);