ALTER TABLE video_task
    ADD COLUMN complexity VARCHAR(16) NULL COMMENT 'BASIC / STANDARD / PREMIUM，历史任务及外部视频引擎为空',
    ADD COLUMN render_fee_cny DECIMAL(12,6) NOT NULL DEFAULT 0 COMMENT '提交时锁定的单条渲染服务费';
