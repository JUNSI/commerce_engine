-- Add CMS-facing fields for multi-channel campaign display
ALTER TABLE campaigns
  ADD COLUMN cover_image VARCHAR(512) COMMENT '封面图 URL，供官网/小程序展示',
  ADD COLUMN share_title VARCHAR(128) COMMENT '社交分享标题',
  ADD COLUMN share_image VARCHAR(512) COMMENT '分享图 URL',
  ADD COLUMN share_desc VARCHAR(256) COMMENT '分享描述',
  ADD COLUMN tags TEXT COMMENT '活动展示标签 JSON，如 ["新品首发","限时"]',
  ADD COLUMN sort_order INT NOT NULL DEFAULT 0 COMMENT '排序权重，越大越靠前',
  ADD COLUMN featured TINYINT(1) NOT NULL DEFAULT 0 COMMENT '是否首页推荐',
  ADD COLUMN display_status VARCHAR(16) NOT NULL DEFAULT 'VISIBLE' COMMENT '展示状态: VISIBLE/HIDDEN/SCHEDULED',
  ADD COLUMN view_count BIGINT NOT NULL DEFAULT 0 COMMENT '浏览量',
  ADD COLUMN enroll_count INT NOT NULL DEFAULT 0 COMMENT '报名人数/参与人数',
  ADD COLUMN enrollment_type VARCHAR(16) DEFAULT 'NONE' COMMENT '报名方式: NONE/REGISTER/RESERVE/CLAIM',
  ADD COLUMN enrollment_start_at DATETIME(3) COMMENT '报名开始时间',
  ADD COLUMN enrollment_end_at DATETIME(3) COMMENT '报名截止时间',
  ADD COLUMN cms_page_url VARCHAR(512) COMMENT 'CMS 活动页面链接',
  ADD INDEX idx_featured_sort (featured, sort_order),
  ADD INDEX idx_display_status (display_status),
  ADD INDEX idx_tags (tags(100));
