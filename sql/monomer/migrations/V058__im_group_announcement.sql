-- 群公告与成员的公告已读版本。
ALTER TABLE im_group
  ADD COLUMN announcement VARCHAR(2000) NOT NULL DEFAULT '' COMMENT '群公告（空串=未设置）',
  ADD COLUMN announcement_updated_by BIGINT DEFAULT NULL COMMENT '最后修改人',
  ADD COLUMN announcement_updated_at DATETIME(3) DEFAULT NULL COMMENT '最后修改时间';

ALTER TABLE im_group_member
  ADD COLUMN announcement_read_at DATETIME(3) DEFAULT NULL COMMENT '本人最近一次确认公告时间';
