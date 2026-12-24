USE metro2_toilet;

-- 令牌版本号：修改密码时递增，使此前签发的管理令牌立即失效。
ALTER TABLE admin_user ADD COLUMN token_version INT NOT NULL DEFAULT 0 AFTER status;