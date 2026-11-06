package com.example.chat.service;
import com.example.chat.config.LlmProperties;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.http.*;
import org.springframework.web.client.RestClient;
import org.springframework.test.web.client.MockRestServiceServer;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.anything;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.junit.jupiter.api.Assertions.*;
class ModelErrorTests {
 @ParameterizedTest
 @CsvSource({"401,invalid_api_key,MODEL_HTTP_ERROR,502", "429,rate_limit_exceeded,MODEL_RATE_LIMITED,503", "429,insufficient_quota,MODEL_QUOTA_EXHAUSTED,503", "400,unsupported_parameter,MODEL_REQUEST_REJECTED,502", "500,unknown,MODEL_HTTP_ERROR,502"})
 void classifiesWithoutLeakingBody(int status,String provider,String expected,int downstream) {
  var builder=RestClient.builder(); var server=MockRestServiceServer.bindTo(builder).build();
  var model=new LargeModelClient(new LlmProperties("test","https://example.com/chat","demo",null,100,1000,1000),builder.build());
  server.expect(anything()).andRespond(withStatus(HttpStatus.valueOf(status)).contentType(MediaType.APPLICATION_JSON).body("{\"error\":{\"code\":\""+provider+"\",\"message\":\"secret-provider-detail\"}}"));
  var error=assertThrows(LargeModelClient.ChatFailure.class,()->model.chat("hi"));
  assertEquals(expected,error.code);assertEquals(downstream,error.status.value());assertFalse(error.getMessage().contains("secret-provider-detail"));server.verify();
 }
}
