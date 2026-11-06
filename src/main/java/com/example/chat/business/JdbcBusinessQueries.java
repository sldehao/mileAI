package com.example.chat.business;
import java.sql.*;
import static com.example.chat.business.BusinessQueries.*;

/**
 * SQL 始终过滤数据归属；查询失败时不使用缓存或模拟数据冒充成功结果。
 */
public final class JdbcBusinessQueries implements BusinessQueries {
    @FunctionalInterface public interface Connections { Connection open() throws SQLException; }
    @FunctionalInterface private interface Mapping<T> { T read(ResultSet row) throws SQLException; }
    private final Connections connections;
    public JdbcBusinessQueries(Connections connections) { this.connections=connections; }
    /**
     * 使用订单号和用户 ID 双条件查询订单，防止知道编号即可越权。
     */
    public Result<Order> queryOrder(User user,String no) {
        return query(user,no,"SELECT order_no,status,after_sales_no,updated_at FROM cs_orders WHERE order_no=? AND user_id=?",
            r -> new Order(r.getString(1),OrderStatus.valueOf(r.getString(2)),r.getString(3),time(r,4)));
    }
    /**
     * 关联订单校验售后归属，并在返回自由文本前脱敏。
     */
    public Result<AfterSales> queryAfterSales(User user,String no) {
        return query(user,no,"SELECT a.after_sales_no,a.order_no,a.status,a.latest_progress,a.next_action,a.updated_at FROM cs_after_sales a JOIN cs_orders o ON a.order_no=o.order_no AND a.user_id=o.user_id WHERE a.after_sales_no=? AND a.user_id=?",
            r -> new AfterSales(r.getString(1),r.getString(2),AfterSalesStatus.valueOf(r.getString(3)),com.example.chat.security.SensitiveData.redact(r.getString(4)),com.example.chat.security.SensitiveData.redact(r.getString(5)),time(r,6)));
    }
    /** 人工客服代查：在同一条 SQL 中校验当前分配，避免先校验再查询的时间窗口。 */
    public Result<Order> queryAssignedOrder(User support,String no) {
        return query(support,no,"SELECT o.order_no,o.status,o.after_sales_no,o.updated_at FROM cs_orders o WHERE o.order_no=? AND EXISTS (SELECT 1 FROM cs_support_assignments a JOIN cs_users u ON u.id=a.customer_id WHERE a.customer_id=o.user_id AND a.support_id=? AND u.enabled=TRUE AND u.role='CUSTOMER')",
            r->new Order(r.getString(1),OrderStatus.valueOf(r.getString(2)),r.getString(3),time(r,4)));
    }
    public Result<AfterSales> queryAssignedAfterSales(User support,String no) {
        return query(support,no,"SELECT x.after_sales_no,x.order_no,x.status,x.latest_progress,x.next_action,x.updated_at FROM cs_after_sales x JOIN cs_orders o ON o.order_no=x.order_no AND o.user_id=x.user_id WHERE x.after_sales_no=? AND EXISTS (SELECT 1 FROM cs_support_assignments a JOIN cs_users u ON u.id=a.customer_id WHERE a.customer_id=o.user_id AND a.support_id=? AND u.enabled=TRUE AND u.role='CUSTOMER')",
            r->new AfterSales(r.getString(1),r.getString(2),AfterSalesStatus.valueOf(r.getString(3)),com.example.chat.security.SensitiveData.redact(r.getString(4)),com.example.chat.security.SensitiveData.redact(r.getString(5)),time(r,6)));
    }
    private static String time(ResultSet r,int column) throws SQLException {
        return r.getTimestamp(column,java.util.Calendar.getInstance(java.util.TimeZone.getTimeZone("UTC"))).toInstant().toString();
    }
    /**
     * 共用 JDBC 查询模板：先校验身份和编号，再绑定参数；超时与故障分别映射结果码。
     */
    private <T> Result<T> query(User user,String number,String sql,Mapping<T> mapping) {
        if(user==null || user.id()==null || user.id().isBlank()) return result(Code.UNAUTHENTICATED,null);
        if(number==null || !number.matches("[A-Za-z0-9_-]{1,64}")) return result(Code.INVALID_ARGUMENT,null);
        try(var connection=connections.open();var statement=connection.prepareStatement(sql)) {
            statement.setQueryTimeout(5);
            statement.setString(1,number); statement.setString(2,user.id());
            try(var row=statement.executeQuery()) {
                return row.next()?result(Code.OK,mapping.read(row)):result(Code.RESOURCE_NOT_FOUND,null);
            }
        } catch(SQLTimeoutException ex) { return result(Code.TOOL_TIMEOUT,null);
        } catch(SQLException | IllegalArgumentException ex) { return result(Code.TOOL_UNAVAILABLE,null); }
    }
    private <T> Result<T> result(Code code,T data) { return new Result<>(code,"MYSQL",data); }
}
