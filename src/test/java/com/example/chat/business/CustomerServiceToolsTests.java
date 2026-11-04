package com.example.chat.business;
import org.junit.jupiter.api.*;
import java.sql.*;
import org.springframework.ai.support.ToolCallbacks;
import static org.junit.jupiter.api.Assertions.*;
import static com.example.chat.business.BusinessQueries.*;
class CustomerServiceToolsTests {
    JdbcBusinessQueries queries;
    @BeforeEach void database() throws Exception {
        String url="jdbc:h2:mem:"+java.util.UUID.randomUUID()+";MODE=MySQL;DB_CLOSE_DELAY=-1";
        queries=new JdbcBusinessQueries(()->DriverManager.getConnection(url));
        try(var c=DriverManager.getConnection(url);var s=c.createStatement()) {
            s.execute("CREATE TABLE cs_orders(order_no VARCHAR(64),user_id VARCHAR(128),status VARCHAR(32),after_sales_no VARCHAR(64),updated_at TIMESTAMP)");
            s.execute("CREATE TABLE cs_after_sales(after_sales_no VARCHAR(64),order_no VARCHAR(64),user_id VARCHAR(128),status VARCHAR(32),latest_progress VARCHAR(1000),next_action VARCHAR(1000),updated_at TIMESTAMP)");
            s.execute("INSERT INTO cs_orders VALUES('ORDER-1','alice','SHIPPED','AS-1',CURRENT_TIMESTAMP)");
            s.execute("INSERT INTO cs_after_sales VALUES('AS-1','ORDER-1','alice','PROCESSING','已受理','等待审核',CURRENT_TIMESTAMP)");
        }
    }
    @Test void readsDatabase() {
        assertEquals(OrderStatus.SHIPPED,queries.queryOrder(new User("alice"),"ORDER-1").data().status());
        assertEquals(AfterSalesStatus.PROCESSING,queries.queryAfterSales(new User("alice"),"AS-1").data().status());
        assertEquals("MYSQL",queries.queryOrder(new User("alice"),"ORDER-1").dataSource());
    }
    @Test void preventsCrossUserReads() {
        assertEquals(Code.RESOURCE_NOT_FOUND,queries.queryOrder(new User("bob"),"ORDER-1").code());
        assertEquals(Code.RESOURCE_NOT_FOUND,queries.queryAfterSales(new User("bob"),"AS-1").code());
        assertNull(queries.queryAfterSales(new User("bob"),"AS-1").data());
    }
    @Test void rejectsInvalidIdentityAndInput() {
        assertEquals(Code.UNAUTHENTICATED,queries.queryOrder(null,"ORDER-1").code());
        assertEquals(Code.INVALID_ARGUMENT,queries.queryOrder(new User("alice"),"' OR 1=1").code());
        assertEquals(Code.INVALID_ARGUMENT,queries.queryAfterSales(new User("alice"),null).code());
    }
    @Test void outagesNeverBecomeMissingOrders() {
        var unavailable=new JdbcBusinessQueries(()->{throw new SQLException();});
        assertEquals(Code.TOOL_UNAVAILABLE,unavailable.queryOrder(new User("alice"),"ORDER-1").code());
        var timeout=new JdbcBusinessQueries(()->{throw new SQLTimeoutException();});
        assertEquals(Code.TOOL_TIMEOUT,timeout.queryAfterSales(new User("alice"),"AS-1").code());
    }
    @Test void toolsExecuteSqlWithoutModelIdentityArguments() {
        var callbacks=ToolCallbacks.from(new CustomerServiceTools(queries,new User("alice")));
        assertEquals(2,callbacks.length);
        for(var cb:callbacks) {
            assertFalse(cb.getToolDefinition().inputSchema().contains("userId"));
            var result=cb.call(cb.getToolDefinition().name().equals("query_order")?"{\"orderNo\":\"ORDER-1\"}":"{\"afterSalesNo\":\"AS-1\"}");
            assertTrue(result.contains("MYSQL")); assertTrue(result.contains("OK"));
        }
    }
    @Test void noAuthenticatedPrincipalMeansNoData() {
        var controller=new BusinessQueryController(queries);
        assertEquals(Code.UNAUTHENTICATED,controller.order(new BusinessQueryController.OrderInput("ORDER-1"),null).block().code());
    }
}
