package com.example.chat.business;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.*;
import static org.springframework.test.web.client.response.MockRestResponseCreators.*;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;
import org.springframework.http.MediaType;
import com.example.chat.service.LargeModelClient;
import com.example.chat.config.LlmProperties;
import static com.example.chat.business.BusinessQueries.*;
class AgentDemoTests {
    String toolResponse(String name,String args) {
        return "{\"model\":\"demo\",\"choices\":[{\"index\":0,\"finish_reason\":\"tool_calls\",\"message\":{\"role\":\"assistant\",\"content\":null,\"tool_calls\":[{\"id\":\"call_"+name+"\",\"type\":\"function\",\"function\":{\"name\":\""+name+"\",\"arguments\":\""+args.replace("\"","\\\"")+"\"}}]}}]}";
    }
    @Test void modelRequestsTwoToolsAndConsumesTheirResults() {
        var builder=RestClient.builder();var server=MockRestServiceServer.bindTo(builder).build();
        var model=new LargeModelClient(new LlmProperties("test-key","https://example.com/chat","gpt-6-luna",null,100,1000,1000),builder.build());
        var queries=mock(BusinessQueries.class);var user=new User("alice");
        when(queries.queryOrder(user,"O1")).thenReturn(new Result<>(Code.OK,"MYSQL",new Order("O1",OrderStatus.SHIPPED,"A1","now")));
        when(queries.queryAfterSales(user,"A1")).thenReturn(new Result<>(Code.OK,"MYSQL",new AfterSales("A1","O1",AfterSalesStatus.PROCESSING,"审核中","等待","now")));
        server.expect(anything()).andExpect(jsonPath("$.tools.length()").value(2))
            .andExpect(jsonPath("$.reasoning_effort").value("none"))
            .andRespond(withSuccess(toolResponse("query_order","{\"orderNo\":\"O1\"}"),MediaType.APPLICATION_JSON));
        server.expect(anything()).andExpect(content().string(org.hamcrest.Matchers.containsString("SHIPPED")))
            .andRespond(withSuccess(toolResponse("query_after_sales","{\"afterSalesNo\":\"A1\"}"),MediaType.APPLICATION_JSON));
        server.expect(anything()).andExpect(content().string(org.hamcrest.Matchers.containsString("PROCESSING")))
            .andRespond(withSuccess("{\"model\":\"demo\",\"choices\":[{\"index\":0,\"finish_reason\":\"stop\",\"message\":{\"role\":\"assistant\",\"content\":\"订单已发货，售后正在审核。\"}}]}",MediaType.APPLICATION_JSON));
        var reply=new AgentDemoController(queries,model).chat(new AgentDemoController.Input("查订单O1及售后"),()->"alice").block();
        assertNotNull(reply);assertEquals(2,reply.calls().size());assertTrue(reply.reply().contains("审核"));
        var order=inOrder(queries);order.verify(queries).queryOrder(user,"O1");order.verify(queries).queryAfterSales(user,"A1");
        server.verify();
    }
}
