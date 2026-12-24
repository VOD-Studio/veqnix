ALTER TABLE forum_post
    MODIFY COLUMN content MEDIUMTEXT CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci NOT NULL DEFAULT ('')
        COMMENT '帖子正文（可空，纯图/视频帖）';

ALTER TABLE forum_comment
    MODIFY COLUMN content MEDIUMTEXT CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci NOT NULL DEFAULT ('')
        COMMENT '评论内容（纯文字，可空当仅图片时）';
