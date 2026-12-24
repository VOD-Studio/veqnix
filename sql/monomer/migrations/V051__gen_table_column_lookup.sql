-- 代码生成配置、同步和生成文件均按表 ID 读取有序字段。
ALTER TABLE gen_table_column
    ADD INDEX idx_gen_column_table_sort (table_id, sort),
    ALGORITHM=INPLACE,
    LOCK=NONE;
