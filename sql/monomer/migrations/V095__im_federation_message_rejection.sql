-- 归属站永久拒绝的本站消息不会再有回声，保留错误码供界面说明原因。
ALTER TABLE im_federation_message
    ADD COLUMN reject_code VARCHAR(64) NULL;
