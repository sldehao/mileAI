package com.example.chat.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.http.HttpStatus;
import org.springframework.http.client.ClientHttpResponse;
import org.springframework.web.client.ResponseErrorHandler;
import java.io.IOException;
import java.util.Set;

/** 模型接口错误分类：仅记录状态和允许的错误码，不输出上游正文、密钥或对话。 */
final class ModelResponseErrorHandler implements ResponseErrorHandler {
    private static final Set<String> SAFE_CODES = Set.of("insufficient_quota", "rate_limit_exceeded",
            "invalid_api_key", "model_not_found", "unsupported_parameter", "unsupported_value",
            "invalid_request_error", "context_length_exceeded");
    @Override public boolean hasError(ClientHttpResponse response) throws IOException {
        return response.getStatusCode().isError();
    }
    @Override public void handleError(ClientHttpResponse response) throws IOException {
        int status = response.getStatusCode().value();
        String providerCode = "unknown";
        // 限制读取大小；未知错误正文不透传到日志或浏览器。
        byte[] body = response.getBody().readNBytes(16384);
        try {
            String value = new ObjectMapper().readTree(body).path("error").path("code").asText();
            if (SAFE_CODES.contains(value)) providerCode = value;
        } catch (Exception ignored) { /* 非 JSON 错误也按 HTTP 状态处理。 */ }
        org.slf4j.LoggerFactory.getLogger(ModelResponseErrorHandler.class)
                .warn("Model API rejected request: upstreamStatus={} providerCode={}", status, providerCode);
        String code = "MODEL_HTTP_ERROR";
        String message = "模型服务调用失败，请稍后重试";
        HttpStatus downstream = HttpStatus.BAD_GATEWAY;
        if (status == 401) message = "模型服务密钥无效或已失效，请检查服务端配置";
        else if (status == 403) message = "模型服务拒绝访问，请检查模型权限或访问限制";
        else if (status == 429) {
            downstream = HttpStatus.SERVICE_UNAVAILABLE;
            code = "insufficient_quota".equals(providerCode) ? "MODEL_QUOTA_EXHAUSTED" : "MODEL_RATE_LIMITED";
            message = "insufficient_quota".equals(providerCode) ? "模型服务额度不足，请检查 API 账户额度" : "模型服务请求受限，请稍后重试";
        } else if (status == 400 || status == 404 || status == 422) {
            code = "MODEL_REQUEST_REJECTED";
            message = "模型服务不接受当前模型、参数或工具配置，请检查后端模型错误日志";
        }
        throw new LargeModelClient.ChatFailure(downstream, code, message);
    }
}
