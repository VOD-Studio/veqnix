-- 群任务清单。发布任务时一次写入，之后只改变完成状态。
CREATE TABLE im_group_task_item (
    id BIGINT NOT NULL AUTO_INCREMENT COMMENT '清单项ID',
    task_id BIGINT NOT NULL COMMENT '任务ID',
    sort_no TINYINT UNSIGNED NOT NULL COMMENT '展示顺序，从 1 开始',
    content VARCHAR(60) NOT NULL COMMENT '清单项内容',
    assignee_id BIGINT DEFAULT NULL COMMENT '负责人，空为任何人都可以完成',
    done_by BIGINT DEFAULT NULL COMMENT '完成人，空为未完成',
    done_time DATETIME(3) DEFAULT NULL COMMENT '完成时间',
    PRIMARY KEY (id),
    UNIQUE KEY uk_im_group_task_item_sort (task_id, sort_no)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_bin COMMENT='IM 群任务清单';
