-- 历史软删除账号仍占用登录标识唯一键。保留正常、停用账号及归属不明的记录。
DELETE s FROM sys_user_social s
JOIN sys_user u ON u.user_id = s.user_id
WHERE u.del_flag = '2';
