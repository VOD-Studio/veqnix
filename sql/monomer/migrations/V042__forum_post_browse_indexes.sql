-- InnoDB 在二级索引尾部附加主键 post_id，同时间或同评论数仍可按帖子 ID 排序。
ALTER TABLE forum_post
    ADD INDEX idx_forum_post_visible_time (del_flag, create_time),
    ADD INDEX idx_forum_post_visible_hot (del_flag, comment_count, create_time),
    ADD INDEX idx_forum_post_user_visible_time (user_id, del_flag, create_time),
    ALGORITHM=INPLACE,
    LOCK=NONE;
