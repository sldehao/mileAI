package com.example.chat.security;

/**
 * 对业务工具返回的自由文本进行格式脱敏；这不是提示注入检测器。
 */
public final class SensitiveData {
    private SensitiveData() {}
    /**
     * 按常见格式替换自由文本中的凭据与个人信息；不修改数据库原始值。
     */
    public static String redact(String text) {
        if(text==null) return null;
        return text.replaceAll("(?i)\\bBearer\\s+[A-Za-z0-9._~+/=-]+", "Bearer [REDACTED]")
            .replaceAll("(?i)\\bsk-[A-Za-z0-9_-]+", "[REDACTED_KEY]")
            .replaceAll("[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,}", "[REDACTED_EMAIL]")
            .replaceAll("(?<![0-9])[0-9]{17}[0-9Xx](?![0-9])", "[REDACTED_ID]")
            .replaceAll("(?<![0-9])1[3-9][0-9]{9}(?![0-9])", "[REDACTED_PHONE]");
    }
}
