package com.example.chat.service;

import com.example.chat.config.LlmProperties;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.web.client.RestClient;
import java.util.List;
import static org.junit.jupiter.api.Assertions.*;

class ConversationServiceTests {
    LargeModelClient model = new LargeModelClient(new LlmProperties("test","https://example.com","demo",null,100,1000,1000),RestClient.create());
    ConversationService service(int rounds,int budget) {
        return new ConversationService(null,model,new ObjectMapper(),rounds,budget,60);
    }
    @Test void keepsRecentCompleteRounds() {
        var history=List.of(new ConversationService.Turn("old","old-answer"),
                new ConversationService.Turn("new","new-answer"));
        assertEquals(List.of(history.get(1)),service(1,8192).select(history,"hi"));
    }
    @Test void dropsOldestToFitBudget() {
        var recent=new ConversationService.Turn("new","answer");
        int budget=(int)(model.baseBudget("hi")+LargeModelClient.estimate("new")+LargeModelClient.estimate("answer"));
        assertEquals(List.of(recent),service(5,budget).select(
                List.of(new ConversationService.Turn("older","answer"),recent),"hi"));
    }
    @Test void rejectsOversizedCurrentMessage() {
        assertThrows(LargeModelClient.ChatFailure.class,()->service(5,1).select(List.of(),"hi"));
    }
}
