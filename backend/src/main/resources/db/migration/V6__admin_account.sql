-- V0.5 管理后台账号体系：管理员账号、服务端会话、操作审计。
-- 正式后台不再依赖单一 ADMIN_API_TOKEN；审核人身份来自已认证会话。

CREATE TABLE IF NOT EXISTS admin_user (
  id BIGINT PRIMARY KEY AUTO_INCREMENT,
  username VARCHAR(64) NOT NULL UNIQUE COMMENT '登录名',
  password_hash VARCHAR(100) NOT NULL COMMENT 'BCrypt散列，不保存明文',
  display_name VARCHAR(100) NOT NULL COMMENT '显示姓名',
  role_code VARCHAR(40) NOT NULL COMMENT 'SUPER_ADMIN/DATA_ADMIN/DATA_REVIEWER/PUBLISH_REVIEWER',
  status VARCHAR(20) NOT NULL DEFAULT 'ACTIVE' COMMENT 'ACTIVE/DISABLED',
  must_change_password TINYINT(1) NOT NULL DEFAULT 0 COMMENT '首次登录或重置后必须改密',
  failed_login_count INT NOT NULL DEFAULT 0 COMMENT '连续登录失败次数',
  locked_until DATETIME NULL COMMENT '锁定到期时间',
  password_updated_at DATETIME NULL,
  last_login_at DATETIME NULL,
  last_login_ip VARCHAR(64) NULL,
  created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  KEY idx_admin_user_role (role_code, status)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE IF NOT EXISTS admin_session (
  id BIGINT PRIMARY KEY AUTO_INCREMENT,
  session_hash CHAR(64) NOT NULL UNIQUE COMMENT '会话令牌SHA-256，不保存原始令牌',
  user_id BIGINT NOT NULL,
  csrf_token CHAR(64) NOT NULL COMMENT '与Cookie配套的CSRF随机值',
  ip_address VARCHAR(64) NULL,
  user_agent VARCHAR(300) NULL,
  created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  last_seen_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  expires_at DATETIME NOT NULL,
  revoked_at DATETIME NULL,
  CONSTRAINT fk_session_user FOREIGN KEY (user_id) REFERENCES admin_user(id),
  KEY idx_session_expiry (expires_at, revoked_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE IF NOT EXISTS admin_audit_log (
  id BIGINT PRIMARY KEY AUTO_INCREMENT,
  user_id BIGINT NULL COMMENT '登录失败等场景可为空',
  username VARCHAR(64) NOT NULL,
  role_code VARCHAR(40) NULL,
  action VARCHAR(60) NOT NULL COMMENT '操作类型',
  target_type VARCHAR(40) NULL COMMENT '操作对象类型',
  target_id VARCHAR(64) NULL COMMENT '操作对象标识',
  detail VARCHAR(2000) NULL COMMENT '操作摘要，不含口令和令牌',
  client_ip VARCHAR(64) NULL,
  user_agent VARCHAR(300) NULL,
  result VARCHAR(20) NOT NULL DEFAULT 'SUCCESS' COMMENT 'SUCCESS/FAILED/DENIED',
  created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  CONSTRAINT fk_audit_user FOREIGN KEY (user_id) REFERENCES admin_user(id),
  KEY idx_audit_created (created_at),
  KEY idx_audit_user_created (user_id, created_at),
  KEY idx_audit_target (target_type, target_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
