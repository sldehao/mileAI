package com.example.chat.business;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.BeforeEach;
import java.sql.*;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.web.server.ResponseStatusException;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import static com.example.chat.business.BusinessQueries.*;
class WorkflowRecoveryTests {
    JdbcBusinessQueries.Connections db;
    WorkflowJournal journal;
    BusinessQueries queries;
    RecoverableOrderWorkflow service;
    User alice=new User("alice");
    @BeforeEach void setup() throws Exception {
        String url="jdbc:h2:mem:"+java.util.UUID.randomUUID()+";MODE=MySQL;DB_CLOSE_DELAY=-1";
        db=()->DriverManager.getConnection(url);
        try(var c=db.open();var s=c.createStatement()) {
            s.execute("CREATE TABLE cs_workflows(id VARCHAR(36) PRIMARY KEY,user_id VARCHAR(128),order_no VARCHAR(64),status VARCHAR(32),attempts INT,lease_until BIGINT,token VARCHAR(36),result_json CLOB)");
            s.execute("CREATE TABLE cs_workflow_events(id BIGINT AUTO_INCREMENT PRIMARY KEY,workflow_id VARCHAR(36),attempt INT,tool VARCHAR(64),phase VARCHAR(32),argument VARCHAR(64),code VARCHAR(64),event_time BIGINT)");
        }
        journal=new WorkflowJournal(db,new ObjectMapper());queries=mock(BusinessQueries.class);
        service=new RecoverableOrderWorkflow(queries,journal);
        when(queries.queryOrder(alice,"O1")).thenReturn(new Result<>(Code.OK,"MYSQL",new Order("O1",OrderStatus.SHIPPED,"A1","now")));
    }
    private void success() {doReturn(new Result<>(Code.OK,"MYSQL",new AfterSales("A1","O1",AfterSalesStatus.PROCESSING,"审核","等待","now"))).when(queries).queryAfterSales(alice,"A1");}
    @Test void failedAttemptIsPreservedAndNewServiceCanResume() {
        when(queries.queryAfterSales(alice,"A1")).thenReturn(new Result<>(Code.TOOL_TIMEOUT,"MYSQL",null));
        var first=service.start(alice,"O1");assertEquals("PARTIAL_SUCCESS",first.status());assertEquals(4,first.events().size());
        success();
        var restarted=new RecoverableOrderWorkflow(queries,new WorkflowJournal(db,new ObjectMapper()));
        var second=restarted.resume(alice,first.workflowId());
        assertEquals(first.workflowId(),second.workflowId());assertEquals("SUCCEEDED",second.status());
        assertEquals(2,second.attempts());assertEquals(8,second.events().size());
        assertEquals("TOOL_TIMEOUT",second.events().get(3).code());
        verify(queries,times(2)).queryOrder(alice,"O1");
        assertThrows(ResponseStatusException.class,()->restarted.resume(alice,first.workflowId()));
    }
    @Test void deniedOwnerCannotReadOrResume() {
        success();var trace=service.start(alice,"O1");
        assertEquals(404,assertThrows(ResponseStatusException.class,()->service.get(new User("bob"),trace.workflowId())).getStatusCode().value());
        assertEquals(404,assertThrows(ResponseStatusException.class,()->service.resume(new User("bob"),trace.workflowId())).getStatusCode().value());
        assertEquals(401,assertThrows(ResponseStatusException.class,()->service.start(null,"O1")).getStatusCode().value());
    }
    @Test void activeClaimRejectsSecondExecutorAndExpiredClaimIsFenced() throws Exception {
        String id=journal.create("alice","O1");var old=journal.claim("alice",id);
        assertThrows(ResponseStatusException.class,()->journal.claim("alice",id));
        try(var c=db.open();var s=c.prepareStatement("UPDATE cs_workflows SET lease_until=0 WHERE id=?")) {s.setString(1,id);s.executeUpdate();}
        success();assertEquals("SUCCEEDED",service.resume(alice,id).status());
        assertThrows(ResponseStatusException.class,()->journal.event(old,"query_order","FINISHED","O1","OK"));
    }
    @Test void recoveryRechecksAuthorizationBeforeSecondTool() {
        when(queries.queryAfterSales(alice,"A1")).thenReturn(new Result<>(Code.TOOL_UNAVAILABLE,"MYSQL",null));
        var trace=service.start(alice,"O1");
        when(queries.queryOrder(alice,"O1")).thenReturn(new Result<>(Code.RESOURCE_NOT_FOUND,"MYSQL",null));
        var resumed=service.resume(alice,trace.workflowId());assertEquals("FAILED",resumed.status());
        assertNull(resumed.result().order());verify(queries,times(1)).queryAfterSales(alice,"A1");
    }
    @Test void unexpectedToolExceptionLeavesRecoverableFailure() {
        when(queries.queryAfterSales(alice,"A1")).thenThrow(new IllegalStateException("failure"));
        String id=journal.create("alice","O1");assertThrows(IllegalStateException.class,()->service.resume(alice,id));
        assertEquals("FAILED",service.get(alice,id).status());
        success();assertEquals("SUCCEEDED",service.resume(alice,id).status());
    }
    @Test void attemptLimitStopsEndlessRecovery() {
        when(queries.queryOrder(alice,"O1")).thenReturn(new Result<>(Code.TOOL_TIMEOUT,"MYSQL",null));
        var trace=service.start(alice,"O1");for(int n=0;n<4;n++) service.resume(alice,trace.workflowId());
        assertThrows(ResponseStatusException.class,()->service.resume(alice,trace.workflowId()));
        assertEquals(5,service.get(alice,trace.workflowId()).attempts());
    }
}
