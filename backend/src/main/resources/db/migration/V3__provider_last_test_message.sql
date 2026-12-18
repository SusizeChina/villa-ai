-- V3: 保存模型厂商最近一次连通性测试的完整详情（含测通模型、HTTP 状态码与上游真实错误）
ALTER TABLE ai_provider
    ADD COLUMN last_test_message VARCHAR(500) NULL AFTER last_test_latency;
