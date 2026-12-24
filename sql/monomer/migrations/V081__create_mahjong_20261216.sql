-- 适用：monomer-lxq-cloud 单库。通过 deploy/lxq-dt/migrate-db.sh 执行。
-- 红中麻将（2026-12-16）：4 张表 + game_type 注册 + 快捷消息预置 12 条 + 后台菜单 2148/2149 挂 2124 游戏管理 + 角色 108 授权。
-- 复用既有表：game_invite（game_type='mahjong'）、game_user_stat（'mahjong' 维度 UPSERT）、game_quick_message（'mahjong' 预置）。
-- 幂等：CREATE TABLE IF NOT EXISTS，game_type/快捷消息 ON DUPLICATE KEY，菜单先清后插（重跑会把两项菜单的角色授权恢复为初始状态）。
-- 回滚：DELETE sys_role_menu/sys_menu WHERE menu_id IN (2148, 2149)，DELETE game_type WHERE type_code='mahjong'，
--       DELETE game_quick_message WHERE game_type='mahjong'，
--       DROP TABLE game_mahjong_room_message, game_mahjong_move, game_mahjong_seat, game_mahjong_room（按此顺序）。
-- 注意：COMMENT 内不要写 ASCII 分号（DbCli 按分号切语句）。

CREATE TABLE IF NOT EXISTS game_mahjong_room (
    id             bigint       NOT NULL AUTO_INCREMENT COMMENT '房间ID',
    room_no        varchar(20)  COLLATE utf8mb4_bin NOT NULL COMMENT '房间号（M+时间戳+随机，用户展示与按号加入）',
    game_type      varchar(32)  COLLATE utf8mb4_bin NOT NULL DEFAULT 'mahjong' COMMENT '游戏类型编码（冗余，恒为 mahjong）',
    owner_id       bigint       NOT NULL COMMENT '房主用户ID（建房人，固定 0 号座位=庄家先摸牌）',
    status         varchar(16)  COLLATE utf8mb4_bin NOT NULL DEFAULT 'WAITING' COMMENT '状态（WAITING/PLAYING/SETTLED/CANCELED/ABORTED/EXPIRED）',
    rule_json      text         COLLATE utf8mb4_bin NOT NULL COMMENT '规则配置 JSON（RuleConfig 全量，开局后不可改，房间页如实展示）',
    include_honors tinyint unsigned NOT NULL DEFAULT 0 COMMENT '是否含东南西北发白字牌（0=112 张，1=136 张，列表筛选冗余列）',
    turn_no        int          NOT NULL DEFAULT 0 COMMENT '摸牌次数（回合计数，审计分组）',
    phase          varchar(16)  COLLATE utf8mb4_bin DEFAULT NULL COMMENT '当前阶段（DRAWN 待出牌/CLAIM 碰杠窗口，终局置 NULL）',
    current_seat   tinyint unsigned DEFAULT NULL COMMENT '当前首个待动作座位（终局置 NULL）',
    deadline       datetime(3)  DEFAULT NULL COMMENT '当前动作截止时间（超时自动出牌/过，重启由启动扫描重挂）',
    state_version  int          NOT NULL DEFAULT 0 COMMENT '状态版本号（每次动作路径 +1，条件 UPDATE 乐观锁）',
    state_json     longtext     COLLATE utf8mb4_bin COMMENT '全量状态快照 JSON（内存权威引擎序列化：手牌/牌墙/副露/弃牌河/应答窗口/日志，含隐藏信息，严禁直出客户端）',
    result         varchar(16)  COLLATE utf8mb4_bin DEFAULT NULL COMMENT '结果（WIN 自摸胡/DRAW 流局）',
    winner_seat    tinyint unsigned DEFAULT NULL COMMENT '胡牌座位（流局 NULL）',
    move_count     int          NOT NULL DEFAULT 0 COMMENT '审计动作数（与 game_mahjong_move 行数一致，条件 UPDATE 乐观锁辅助字段）',
    start_time     datetime(3)  DEFAULT NULL COMMENT '开局时间（发牌）',
    end_time       datetime(3)  DEFAULT NULL COMMENT '结束时间',
    create_time    datetime(3)  NOT NULL DEFAULT CURRENT_TIMESTAMP(3) COMMENT '创建时间',
    update_time    datetime(3)  NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3) COMMENT '更新时间',
    PRIMARY KEY (id),
    UNIQUE KEY uk_game_mahjong_room_no (room_no),
    KEY idx_game_mahjong_room_owner (owner_id, status),
    KEY idx_game_mahjong_room_status (status, include_honors),
    KEY idx_game_mahjong_room_create (create_time)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_bin COMMENT='红中麻将房间表（4 人，红中赖子，局面事实来源=state_json 快照）';

CREATE TABLE IF NOT EXISTS game_mahjong_seat (
    id          bigint       NOT NULL AUTO_INCREMENT COMMENT '记录ID',
    room_id     bigint       NOT NULL COMMENT '房间ID',
    seat_no     tinyint unsigned NOT NULL COMMENT '座位号（0=房主/庄家，出牌顺序 0→1→2→3 循环）',
    user_id     bigint       NOT NULL COMMENT '入座用户ID（机器人为负数虚拟 ID=-(座位号+1)）',
    is_bot      tinyint unsigned NOT NULL DEFAULT 0 COMMENT '是否机器人（1=机器人，昵称服务端生成）',
    bot_level   varchar(10)  COLLATE utf8mb4_bin DEFAULT NULL COMMENT '机器人难度（预留，本期仅简单机器人）',
    ready       tinyint unsigned NOT NULL DEFAULT 0 COMMENT '等待期准备标记（仅展示，满 4 人房主即可开始）',
    score       int          DEFAULT NULL COMMENT '结局分值（正赢负输，结算固化）',
    fan_total   int          DEFAULT NULL COMMENT '结局总番（胡者，结算固化）',
    is_winner   tinyint unsigned NOT NULL DEFAULT 0 COMMENT '是否胡牌（结算写入）',
    is_dealer   tinyint unsigned NOT NULL DEFAULT 0 COMMENT '是否庄家（0 号位首摸）',
    rematch     tinyint unsigned NOT NULL DEFAULT 0 COMMENT '再来一局意愿（全员确认后自动建新房同座次）',
    create_time datetime(3)  NOT NULL DEFAULT CURRENT_TIMESTAMP(3) COMMENT '入座时间',
    PRIMARY KEY (id),
    UNIQUE KEY uk_game_mahjong_seat_room_user (room_id, user_id),
    UNIQUE KEY uk_game_mahjong_seat_room_seat (room_id, seat_no),
    KEY idx_game_mahjong_seat_user (user_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_bin COMMENT='红中麻将座位表（房间成员/机器人标记/准备/结算冗余列）';

CREATE TABLE IF NOT EXISTS game_mahjong_move (
    id          bigint       NOT NULL AUTO_INCREMENT COMMENT '记录ID',
    room_id     bigint       NOT NULL COMMENT '房间ID',
    turn_no     int          NOT NULL COMMENT '摸牌次数（动作发生时）',
    move_no     int          NOT NULL COMMENT '动作序号（房间内从 1 递增，与 move_count 一致）',
    seat_no     tinyint unsigned DEFAULT NULL COMMENT '动作座位（系统动作 NULL）',
    user_id     bigint       DEFAULT NULL COMMENT '动作用户ID（系统动作 NULL，超时/机器人自动动作为座位玩家）',
    action      varchar(16)  COLLATE utf8mb4_bin NOT NULL COMMENT '动作（START开局/DRAW摸牌/DISCARD出牌/PENG碰/GANG杠/PASS过/HU自摸胡/DRAW_GAME流局/SETTLE终局）',
    detail_json text         COLLATE utf8mb4_bin COMMENT '行为摘要 JSON（DRAW/HU/SETTLE 行含隐藏信息，门户时间线进行中脱敏，仅后台审计与终局可见）',
    auto_flag   tinyint unsigned NOT NULL DEFAULT 0 COMMENT '是否自动动作（1=超时系统代跑/机器人）',
    create_time datetime(3)  NOT NULL DEFAULT CURRENT_TIMESTAMP(3) COMMENT '动作时间',
    PRIMARY KEY (id),
    UNIQUE KEY uk_game_mahjong_move_room_no (room_id, move_no),
    KEY idx_game_mahjong_move_room_turn (room_id, turn_no),
    KEY idx_game_mahjong_move_user (user_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_bin COMMENT='红中麻将动作审计日志表（进行中脱敏，终局行全量，实时局面以 state_json 为准）';

CREATE TABLE IF NOT EXISTS game_mahjong_room_message (
    id          bigint       NOT NULL AUTO_INCREMENT COMMENT '消息ID',
    room_id     bigint       NOT NULL COMMENT '房间ID（独立成表避免与其他游戏房间消息自增 ID 混用）',
    sender_id   bigint       NOT NULL COMMENT '发送者用户ID（入座成员与终局后查看者）',
    content     varchar(500) COLLATE utf8mb4_bin NOT NULL COMMENT '消息内容（纯文本，1~500 字符）',
    create_time datetime(3)  NOT NULL DEFAULT CURRENT_TIMESTAMP(3) COMMENT '发送时间',
    PRIMARY KEY (id),
    KEY idx_game_mahjong_room_message_room (room_id, id),
    KEY idx_game_mahjong_room_message_sender (sender_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_bin COMMENT='红中麻将房间聊天消息表（对局内文字聊天，独立于 IM 体系）';

-- ============ 游戏类型注册：红中麻将（幂等：重复执行刷新文案） ============
INSERT INTO `monomer-lxq-cloud`.`game_type` (`type_code`, `name`, `description`, `enabled`, `sort`)
VALUES ('mahjong', '红中麻将', '4 人休闲麻将：红中固定为赖子，可选是否加入东南西北发白（112/136 张），默认仅自摸，可选吃牌和点炮胡，支持机器人补位', 1, 4)
ON DUPLICATE KEY UPDATE `name` = VALUES(`name`), `description` = VALUES(`description`),
  `enabled` = VALUES(`enabled`), `sort` = VALUES(`sort`);

-- ============ 快捷消息预置（幂等） ============
INSERT INTO `monomer-lxq-cloud`.`game_quick_message`
  (`game_type`, `content`, `sort`, `enabled`, `create_by`, `update_by`) VALUES
('mahjong', '快点啊，我等的花都谢了！', 10, 1, 'admin', 'admin'),
('mahjong', '大家好，很高兴见到各位！', 20, 1, 'admin', 'admin'),
('mahjong', '红中到手，天下我有！', 30, 1, 'admin', 'admin'),
('mahjong', '别碰别碰，让我摸一把！', 40, 1, 'admin', 'admin'),
('mahjong', '这张牌打得漂亮！', 50, 1, 'admin', 'admin'),
('mahjong', '稳住，我们能赢！', 60, 1, 'admin', 'admin'),
('mahjong', '不好意思，刚才走神了。', 70, 1, 'admin', 'admin'),
('mahjong', '再来一局，谁也别跑！', 80, 1, 'admin', 'admin'),
('mahjong', '哎呀，就差一张！', 90, 1, 'admin', 'admin'),
('mahjong', '你的牌运太好了吧！', 100, 1, 'admin', 'admin'),
('mahjong', '别急，让我好好想想。', 110, 1, 'admin', 'admin'),
('mahjong', '海底捞月，佩服佩服！', 120, 1, 'admin', 'admin')
ON DUPLICATE KEY UPDATE `sort` = VALUES(`sort`), `enabled` = VALUES(`enabled`),
  `update_by` = VALUES(`update_by`), `update_time` = CURRENT_TIMESTAMP(3);

-- ============ 后台菜单（挂 2124 游戏管理；先清后插保证幂等；2148/2149 为 2100 段空闲号，2150~2154 已被 V064 占用） ============
START TRANSACTION;

DELETE FROM `monomer-lxq-cloud`.`sys_role_menu` WHERE menu_id IN (2148, 2149);
DELETE FROM `monomer-lxq-cloud`.`sys_menu` WHERE menu_id IN (2148, 2149);

INSERT INTO `monomer-lxq-cloud`.`sys_menu`
    (menu_id, menu_name, parent_id, order_num, path, component, query, route_name, is_frame, is_cache,
     menu_type, visible, status, perms, icon, create_by, create_time, remark)
VALUES
    (2148, '麻将记录', 2124, 5, 'mahjongrecord', 'game/mahjongrecord/index', NULL, 'GameMahjongRecord', 1, 0, 'C', '0', '0', 'game:record:list', 'clipboard', 'admin', NOW(), '红中麻将对局记录（复用 game:record:list 权限口径，独立页面，route_name 必填防与门户路由撞名 404）'),
    (2149, '查看麻将', 2148, 1, '', NULL, NULL, '', 1, 0, 'F', '0', '0', 'game:record:query', '#', 'admin', NOW(), '查看红中麻将对局明细（四家手牌全亮）');

-- 游戏管理员 108 追加授权（不动既有授权）
INSERT INTO `monomer-lxq-cloud`.`sys_role_menu` (role_id, menu_id) VALUES
    (108, 2148), (108, 2149);

COMMIT;

-- 复核（应返回 4 张新表 + mahjong 一行类型 + 12 条快捷消息 + 2 行菜单 + 角色 108 共 2 条新增授权）：
-- SELECT type_code, name, enabled, sort FROM `monomer-lxq-cloud`.game_type WHERE type_code = 'mahjong';
-- SELECT COUNT(*) FROM `monomer-lxq-cloud`.game_quick_message WHERE game_type = 'mahjong';
-- SELECT menu_id, menu_name, perms FROM `monomer-lxq-cloud`.sys_menu WHERE menu_id IN (2148, 2149);
