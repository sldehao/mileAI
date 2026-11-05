package com.example.chat.business;
import java.sql.*;
import static com.example.chat.business.BusinessQueries.*;

/** SQL always filters ownership. No cached/fixture fallback on failure. */
public final class JdbcBusinessQueries implements BusinessQueries {
    @FunctionalInterface public interface Connections { Connection open() throws SQLException; }
    @FunctionalInterface private interface Mapping<T> { T read(ResultSet row) throws SQLException; }
    private final Connections connections;
    public JdbcBusinessQueries(Connections connections) { this.connections=connections; }
    public Result<Order> queryOrder(User user,String no) {
        return query(user,no,"SELECT order_no,status,after_sales_no,updated_at FROM cs_orders WHERE order_no=? AND user_id=?",
            r -> new Order(r.getString(1),OrderStatus.valueOf(r.getString(2)),r.getString(3),time(r,4)));
    }
    public Result<AfterSales> queryAfterSales(User user,String no) {
        return query(user,no,"SELECT a.after_sales_no,a.order_no,a.status,a.latest_progress,a.next_action,a.updated_at FROM cs_after_sales a JOIN cs_orders o ON a.order_no=o.order_no AND a.user_id=o.user_id WHERE a.after_sales_no=? AND a.user_id=?",
            r -> new AfterSales(r.getString(1),r.getString(2),AfterSalesStatus.valueOf(r.getString(3)),com.example.chat.security.SensitiveData.redact(r.getString(4)),com.example.chat.security.SensitiveData.redact(r.getString(5)),time(r,6)));
    }
    private static String time(ResultSet r,int column) throws SQLException {
        return r.getTimestamp(column,java.util.Calendar.getInstance(java.util.TimeZone.getTimeZone("UTC"))).toInstant().toString();
    }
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
