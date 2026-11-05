package com.example.chat.security;

/** Conservative redaction for free text returned from business tools. Not an instruction detector. */
public final class SensitiveData {
    private SensitiveData() {}
    public static String redact(String text) {
        if(text==null) return null;
        return text.replaceAll("(?i)\\bBearer\\s+[A-Za-z0-9._~+/=-]+", "Bearer [REDACTED]")
            .replaceAll("(?i)\\bsk-[A-Za-z0-9_-]+", "[REDACTED_KEY]")
            .replaceAll("[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,}", "[REDACTED_EMAIL]")
            .replaceAll("(?<![0-9])[0-9]{17}[0-9Xx](?![0-9])", "[REDACTED_ID]")
            .replaceAll("(?<![0-9])1[3-9][0-9]{9}(?![0-9])", "[REDACTED_PHONE]");
    }
}
