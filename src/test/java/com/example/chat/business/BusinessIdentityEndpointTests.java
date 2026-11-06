package com.example.chat.business;
import org.junit.jupiter.api.Test;
import com.example.chat.security.BusinessIdentityFilter;
import com.example.chat.controller.ApiExceptionHandler;
import org.springframework.test.web.reactive.server.WebTestClient;
import java.security.MessageDigest;
import java.nio.charset.StandardCharsets;
import java.util.HexFormat;
class BusinessIdentityEndpointTests {
    @Test void identityCheckRequiresRealCredentialAndRevealsNoUserId() throws Exception {
        String token="local-test-token-01234567890123456789";
        String digest=HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(token.getBytes(StandardCharsets.UTF_8)));
        var client=WebTestClient.bindToController(new BusinessIdentityController()).controllerAdvice(new ApiExceptionHandler())
            .webFilter(new BusinessIdentityFilter(digest+"=alice")).build();
        client.get().uri("/api/business/identity").exchange().expectStatus().isUnauthorized();
        client.get().uri("/api/business/identity").header("Authorization","Bearer "+token).exchange().expectStatus().isOk()
            .expectBody().jsonPath("$.authenticated").isEqualTo(true).jsonPath("$.userId").doesNotExist();
    }
}
