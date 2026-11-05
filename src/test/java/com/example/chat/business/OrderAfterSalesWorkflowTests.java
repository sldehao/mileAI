package com.example.chat.business;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import static com.example.chat.business.BusinessQueries.*;
import static com.example.chat.business.OrderAfterSalesWorkflow.*;

class OrderAfterSalesWorkflowTests {
    private final BusinessQueries queries = mock(BusinessQueries.class);
    private final User user = new User("alice");
    private final OrderAfterSalesWorkflow flow = new OrderAfterSalesWorkflow(queries);
    private void order(String caseNo) {
        when(queries.queryOrder(user,"O1")).thenReturn(new Result<>(Code.OK,"MYSQL",new Order("O1",OrderStatus.SHIPPED,caseNo,"now")));
    }
    @Test void executesInOrderWithSameIdentityAndReturnedCaseNumber() {
        order("A1");
        when(queries.queryAfterSales(user,"A1")).thenReturn(new Result<>(Code.OK,"MYSQL",new AfterSales("A1","O1",AfterSalesStatus.PROCESSING,"审核中","等待","now")));
        var result = flow.execute(user,"O1");
        assertEquals(Status.SUCCEEDED,result.status());
        assertEquals("A1",result.afterSales().afterSalesNo());
        var sequence=inOrder(queries);
        sequence.verify(queries).queryOrder(user,"O1");
        sequence.verify(queries).queryAfterSales(user,"A1");
        sequence.verifyNoMoreInteractions();
    }
    @Test void failedOrderStopsSecondStep() {
        for (Code code : new Code[]{Code.RESOURCE_NOT_FOUND,Code.UNAUTHENTICATED,Code.INVALID_ARGUMENT,Code.TOOL_TIMEOUT,Code.TOOL_UNAVAILABLE}) {
            when(queries.queryOrder(user,"O1")).thenReturn(new Result<>(code,"MYSQL",null));
            var result=flow.execute(user,"O1");
            assertEquals(Status.FAILED,result.status());
            assertEquals(StepStatus.SKIPPED,result.steps().get(1).status());
        }
        verify(queries,never()).queryAfterSales(any(),any());
    }
    @Test void noCaseIsSuccessfulSkip() {
        order(null);
        var result=flow.execute(user,"O1");
        assertEquals("NO_AFTER_SALES",result.code());
        assertEquals(Status.SUCCEEDED,result.status());
        verify(queries,never()).queryAfterSales(any(),any());
    }
    @Test void secondStepFailureKeepsOrderButNeverInventsProgress() {
        order("A1");
        for (Code code : new Code[]{Code.TOOL_TIMEOUT,Code.TOOL_UNAVAILABLE,Code.RESOURCE_NOT_FOUND}) {
            when(queries.queryAfterSales(user,"A1")).thenReturn(new Result<>(code,"MYSQL",null));
            var result=flow.execute(user,"O1");
            assertEquals(Status.PARTIAL_SUCCESS,result.status());
            assertNotNull(result.order()); assertNull(result.afterSales());
            assertEquals(code.name(),result.code());
        }
    }
    @Test void rejectsMismatchedOrderAndDoesNotLeakCase() {
        order("A1");
        when(queries.queryAfterSales(user,"A1")).thenReturn(new Result<>(Code.OK,"MYSQL",new AfterSales("A1","OTHER",AfterSalesStatus.PROCESSING,"private","private","now")));
        var result=flow.execute(user,"O1");
        assertEquals("INVALID_TOOL_RESULT",result.code());
        assertNull(result.afterSales());
    }
    @Test void stateIsIndependentAndImmutable() {
        order(null);
        var first=flow.execute(user,"O1"); var second=flow.execute(user,"O1");
        assertNotEquals(first.workflowId(),second.workflowId());
        assertEquals(2,second.steps().size());
        assertThrows(UnsupportedOperationException.class,()-> first.steps().clear());
    }
    @Test void anonymousHttpRequestDoesNotReachDatabase() {
        var jdbc=new JdbcBusinessQueries(()->{throw new AssertionError("anonymous database access");});
        var client=org.springframework.test.web.reactive.server.WebTestClient.bindToController(
            new OrderWorkflowController(new OrderAfterSalesWorkflow(jdbc))).build();
        client.post().uri("/api/business/order-after-sales").header("X-User-Id","alice")
            .bodyValue(new OrderWorkflowController.Input("O1")).exchange().expectStatus().isOk()
            .expectBody().jsonPath("$.code").isEqualTo("UNAUTHENTICATED")
            .jsonPath("$.steps[1].status").isEqualTo("SKIPPED");
    }
}
