package com.villaai.provider;

import com.villaai.common.BusinessException;
import lombok.Getter;

/**
 * 上游大模型 API 调用异常，携带真实上游 HTTP 状态码、请求地址、模型编码与上游响应体，
 * 便于后台日志精准排查与管理端透出真实错误原因。
 */
@Getter
public class LlmApiException extends BusinessException {
    private final int upstreamStatus;
    private final String targetUrl;
    private final String modelCode;
    private final String upstreamBody;

    public LlmApiException(int upstreamStatus, String targetUrl, String modelCode, String upstreamBody, String message, Throwable cause) {
        super(message);
        if (cause != null) {
            initCause(cause);
        }
        this.upstreamStatus = upstreamStatus;
        this.targetUrl = targetUrl;
        this.modelCode = modelCode;
        this.upstreamBody = upstreamBody;
    }
}
