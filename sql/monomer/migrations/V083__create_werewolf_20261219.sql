-- 适用：monomer-lxq-cloud 单库。通过 deploy/lxq-dt/migrate-db.sh 执行。
-- 狼人杀（2026-12-19）：4 张表 + game_type 注册 + 快捷消息预置 12 条 + 后台菜单动态分配编号 挂 2124 游戏管理 + 角色 108 授权。
-- 复用既有表：game_invite（game_type='werewolf'）、game_user_stat（'werewolf' 维度 UPSERT）、game_quick_message（'werewolf' 预置）。
-- 幂等：CREATE TABLE IF NOT EXISTS，game_type/快捷消息 ON DUPLICATE KEY，按父级和功能定位菜单，保留其他角色的授权。
-- 回滚：按下方查询确认狼人杀两个菜单的编号，先撤销相应角色关联再删除这两个菜单，DELETE game_type WHERE type_code='werewolf'，
--       DELETE game_quick_message WHERE game_type='werewolf'，
--       DROP TABLE game_werewolf_room_message, game_werewolf_move, game_werewolf_seat, game_werewolf_room（按此顺序）。
-- 注意：COMMENT 内不要写 ASCII 分号（DbCli 按分号切语句）。

CREATE TABLE IF NOT EXISTS game_werewolf_room (
    id             bigint       NOT NULL AUTO_INCREMENT COMMENT '房间ID',
    room_no        varchar(20)  COLLATE utf8mb4_bin NOT NULL COMMENT '房间号（W+时间戳+随机，用户展示与按号加入）',
    game_type      varchar(32)  COLLATE utf8mb4_bin NOT NULL DEFAULT 'werewolf' COMMENT '游戏类型编码（冗余，恒为 werewolf）',
    owner_id       bigint       NOT NULL COMMENT '房主用户ID（建房人，固定 0 号座位）',
    status         varchar(16)  COLLATE utf8mb4_bin NOT NULL DEFAULT 'WAITING' COMMENT '状态（WAITING/PLAYING/SETTLED/CANCELED/ABORTED/EXPIRED）',
    rule_json      text         COLLATE utf8mb4_bin NOT NULL COMMENT '板子配置 JSON（RuleConfig 全量，开局后不可改，房间页如实展示）',
    player_count   tinyint unsigned NOT NULL DEFAULT 9 COMMENT '板子人数（6~12，列表筛选冗余列）',
    day_no         int          NOT NULL DEFAULT 1 COMMENT '天数（审计分组，第一夜=1）',
    phase          varchar(16)  COLLATE utf8mb4_bin DEFAULT NULL COMMENT '当前阶段（GUARD/WOLF/SEER/WITCH/SPEECH/VOTE/SHOT，终局置 NULL）',
    current_seat   smallint unsigned DEFAULT NULL COMMENT '当前首个待动作座位（终局置 NULL）',
    deadline       datetime(3)  DEFAULT NULL COMMENT '当前动作截止时间（超时自动兜底，重启由启动扫描重挂）',
    state_version  int          NOT NULL DEFAULT 0 COMMENT '状态版本号（每次动作路径 +1，条件 UPDATE 乐观锁）',
    state_json     longtext     COLLATE utf8mb4_bin COMMENT '全量状态快照 JSON（内存权威引擎序列化：全部玩家身份/存活/夜晚中间态/投票/公开日志，含最高机密，严禁直出客户端）',
    result         varchar(16)  COLLATE utf8mb4_bin DEFAULT NULL COMMENT '结果（GOOD_WIN 好人胜/WOLF_WIN 狼人胜）',
    move_count     int          NOT NULL DEFAULT 0 COMMENT '审计动作数（与 game_werewolf_move 行数一致，条件 UPDATE 乐观锁辅助字段）',
    start_time     datetime(3)  DEFAULT NULL COMMENT '开局时间（身份分配）',
    end_time       datetime(3)  DEFAULT NULL COMMENT '结束时间',
    create_time    datetime(3)  NOT NULL DEFAULT CURRENT_TIMESTAMP(3) COMMENT '创建时间',
    update_time    datetime(3)  NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3) COMMENT '更新时间',
    PRIMARY KEY (id),
    UNIQUE KEY uk_game_werewolf_room_no (room_no),
    KEY idx_game_werewolf_room_owner (owner_id, status),
    KEY idx_game_werewolf_room_status (status, player_count),
    KEY idx_game_werewolf_room_create (create_time)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_bin COMMENT='狼人杀房间表（6~12 人，隐藏身份，局面事实来源=state_json 快照）';

CREATE TABLE IF NOT EXISTS game_werewolf_seat (
    id          bigint       NOT NULL AUTO_INCREMENT COMMENT '记录ID',
    room_id     bigint       NOT NULL COMMENT '房间ID',
    seat_no     smallint unsigned NOT NULL COMMENT '座位号（0=房主）',
    user_id     bigint       NOT NULL COMMENT '入座用户ID（机器人为负数虚拟 ID=-(座位号+1)）',
    is_bot      tinyint unsigned NOT NULL DEFAULT 0 COMMENT '是否机器人（1=机器人，昵称服务端生成）',
    bot_level   varchar(10)  COLLATE utf8mb4_bin DEFAULT NULL COMMENT '机器人难度（预留，本期仅简单机器人）',
    ready       tinyint unsigned NOT NULL DEFAULT 0 COMMENT '等待期准备标记（仅展示，满员房主即可开始）',
    role        varchar(16)  COLLATE utf8mb4_bin DEFAULT NULL COMMENT '最终身份（WEREWOLF/SEER/WITCH/HUNTER/GUARD/VILLAGER，结算固化，供后台审计，进行中只在 state_json）',
    death_day   int          NOT NULL DEFAULT 0 COMMENT '死亡天数（存活 0，结算固化）',
    death_cause varchar(16)  COLLATE utf8mb4_bin DEFAULT NULL COMMENT '死因（WOLF_KILL/POISON/EXILE/SHOT，存活 NULL，结算固化）',
    is_winner   tinyint unsigned NOT NULL DEFAULT 0 COMMENT '是否胜方（结算写入）',
    rematch     tinyint unsigned NOT NULL DEFAULT 0 COMMENT '再来一局意愿（全员确认后自动建新房同座次）',
    create_time datetime(3)  NOT NULL DEFAULT CURRENT_TIMESTAMP(3) COMMENT '入座时间',
    PRIMARY KEY (id),
    UNIQUE KEY uk_game_werewolf_seat_room_user (room_id, user_id),
    UNIQUE KEY uk_game_werewolf_seat_room_seat (room_id, seat_no),
    KEY idx_game_werewolf_seat_user (user_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_bin COMMENT='狼人杀座位表（房间成员/机器人标记/准备/结算固化身份）';

CREATE TABLE IF NOT EXISTS game_werewolf_move (
    id          bigint       NOT NULL AUTO_INCREMENT COMMENT '记录ID',
    room_id     bigint       NOT NULL COMMENT '房间ID',
    day_no      int          NOT NULL COMMENT '天数（动作发生时，第一夜=1）',
    move_no     int          NOT NULL COMMENT '动作序号（房间内从 1 递增，与 move_count 一致）',
    seat_no     smallint unsigned DEFAULT NULL COMMENT '动作座位（系统动作 NULL）',
    user_id     bigint       DEFAULT NULL COMMENT '动作用户ID（系统动作 NULL，超时/机器人自动动作为座位玩家）',
    action      varchar(16)  COLLATE utf8mb4_bin NOT NULL COMMENT '动作（START开局/GUARD守护/WOLF_KILL袭击/WOLF_CHAT狼频道/SEER查验/WITCH_SAVE解药/WITCH_POISON毒药/WITCH_SKIP不用药/DAWN天亮/SPEECH发言/VOTE投票/EXILE放逐/EXILE_TIE平票/HUNT开枪/SETTLE终局）',
    detail_json text         COLLATE utf8mb4_bin COMMENT '行为摘要 JSON（袭击目标/查验结果/投票指向等含机密，门户时间线进行中按查看者身份脱敏，仅后台审计与终局可见）',
    auto_flag   tinyint unsigned NOT NULL DEFAULT 0 COMMENT '是否自动动作（1=超时系统代跑/机器人）',
    create_time datetime(3)  NOT NULL DEFAULT CURRENT_TIMESTAMP(3) COMMENT '动作时间',
    PRIMARY KEY (id),
    UNIQUE KEY uk_game_werewolf_move_room_no (room_id, move_no),
    KEY idx_game_werewolf_move_room_day (room_id, day_no),
    KEY idx_game_werewolf_move_user (user_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_bin COMMENT='狼人杀动作审计日志表（进行中按查看者脱敏，实时局面以 state_json 为准）';

CREATE TABLE IF NOT EXISTS game_werewolf_room_message (
    id          bigint       NOT NULL AUTO_INCREMENT COMMENT '消息ID',
    room_id     bigint       NOT NULL COMMENT '房间ID（独立成表避免与其他游戏房间消息自增 ID 混用）',
    sender_id   bigint       NOT NULL COMMENT '发送者用户ID（入座成员与终局后查看者）',
    content     varchar(500) COLLATE utf8mb4_bin NOT NULL COMMENT '消息内容（纯文本，1~500 字符）',
    create_time datetime(3)  NOT NULL DEFAULT CURRENT_TIMESTAMP(3) COMMENT '发送时间',
    PRIMARY KEY (id),
    KEY idx_game_werewolf_room_message_room (room_id, id),
    KEY idx_game_werewolf_room_message_sender (sender_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_bin COMMENT='狼人杀房间聊天消息表（白天公共频道，夜晚狼频道走 WS 瞬态帧不入库）';

-- ============ 游戏类型注册：狼人杀（幂等：重复执行刷新文案） ============
INSERT INTO `monomer-lxq-cloud`.`game_type` (`type_code`, `name`, `description`, `enabled`, `sort`)
VALUES ('werewolf', '狼人杀', '6~12 人社交推理：狼人夜晚袭击，预言家查验、女巫用药、猎人开枪、守卫守护，白天发言投票放逐，支持机器人补位', 1, 5)
ON DUPLICATE KEY UPDATE `name` = VALUES(`name`), `description` = VALUES(`description`),
  `enabled` = VALUES(`enabled`), `sort` = VALUES(`sort`);

-- ============ 快捷消息预置（幂等） ============
INSERT INTO `monomer-lxq-cloud`.`game_quick_message`
  (`game_type`, `content`, `sort`, `enabled`, `create_by`, `update_by`) VALUES
('werewolf', '我是个好人，请大家相信我！', 10, 1, 'admin', 'admin'),
('werewolf', '昨晚是平安夜，大家稳住。', 20, 1, 'admin', 'admin'),
('werewolf', '我这里的消息很关键，听我说完。', 30, 1, 'admin', 'admin'),
('werewolf', '后置位的发言我重点听了，有问题。', 40, 1, 'admin', 'admin'),
('werewolf', '请对跳身份的把逻辑讲清楚。', 50, 1, 'admin', 'admin'),
('werewolf', '我先过，把时间留给有信息的人。', 60, 1, 'admin', 'admin'),
('werewolf', '这轮发言信息量很大，慢慢盘。', 70, 1, 'admin', 'admin'),
('werewolf', '我是预言家，昨晚验的是好人。', 80, 1, 'admin', 'admin'),
('werewolf', '别急着一票带走，再听一轮。', 90, 1, 'admin', 'admin'),
('werewolf', '投票请大家集中火力，别分票。', 100, 1, 'admin', 'admin'),
('werewolf', '这张身份牌我认了，但局面还有机会！', 110, 1, 'admin', 'admin'),
('werewolf', '赢了一起狂，输了背锅我上。', 120, 1, 'admin', 'admin')
ON DUPLICATE KEY UPDATE `sort` = VALUES(`sort`), `enabled` = VALUES(`enabled`),
  `update_by` = VALUES(`update_by`), `update_time` = CURRENT_TIMESTAMP(3);

-- 菜单编号由数据库分配，避免与各站点自行添加的权限冲突。只追加游戏管理员缺少的授权。
START TRANSACTION;

INSERT INTO sys_menu
    (menu_name, parent_id, order_num, path, component, query, route_name, is_frame, is_cache,
     menu_type, visible, status, perms, icon, create_by, create_time, remark)
SELECT '狼人杀记录', 2124, 6, 'werewolfrecord', 'game/werewolfrecord/index', NULL, 'GameWerewolfRecord', 1, 0,
       'C', '0', '0', 'game:record:list', 'clipboard', 'admin', NOW(), '狼人杀对局记录'
WHERE NOT EXISTS (SELECT 1 FROM sys_menu WHERE parent_id=2124 AND path='werewolfrecord');
SET @werewolf_menu = (SELECT menu_id FROM sys_menu WHERE parent_id=2124 AND path='werewolfrecord'
    AND component='game/werewolfrecord/index' AND menu_type='C' AND perms='game:record:list');

INSERT INTO sys_menu
    (menu_name, parent_id, order_num, path, component, query, route_name, is_frame, is_cache,
     menu_type, visible, status, perms, icon, create_by, create_time, remark)
SELECT '查看狼人杀', @werewolf_menu, 1, '', NULL, NULL, '', 1, 0,
       'F', '0', '0', 'game:record:query', '#', 'admin', NOW(), '查看狼人杀对局明细'
WHERE NOT EXISTS (SELECT 1 FROM sys_menu WHERE parent_id=@werewolf_menu AND menu_type='F' AND perms='game:record:query');
SET @werewolf_detail = (SELECT menu_id FROM sys_menu WHERE parent_id=@werewolf_menu AND menu_type='F' AND perms='game:record:query');

INSERT INTO sys_role_menu (role_id, menu_id)
VALUES (108, @werewolf_menu), (108, @werewolf_detail)
ON DUPLICATE KEY UPDATE role_id=108;
COMMIT;

-- 复核：4 张新表、1 个游戏类型、12 条快捷消息、2 行菜单及角色 108 的两项授权。
-- SELECT menu_id, menu_name, perms FROM sys_menu WHERE menu_id IN (@werewolf_menu, @werewolf_detail);
