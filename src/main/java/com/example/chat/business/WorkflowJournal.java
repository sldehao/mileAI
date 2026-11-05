package com.example.chat.business;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.sql.*;
import java.util.*;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.http.HttpStatus;

/** Durable workflow and append-only attempts. Epoch milliseconds avoid JDBC timezone ambiguity. */
public class WorkflowJournal {
    public record Event(int attempt, String tool, String phase, String argument, String code, long time) {}
    public record Trace(String workflowId, String status, int attempts, long leaseUntil,
                        OrderAfterSalesWorkflow.Outcome result, List<Event> events) {}
    public record Claim(String id, String orderNo, String token, int attempt) {}
    private final JdbcBusinessQueries.Connections connections;
    private final ObjectMapper json;
    public WorkflowJournal(JdbcBusinessQueries.Connections connections, ObjectMapper json) {
        this.connections=connections; this.json=json;
    }
    public String create(String user, String orderNo) {
        String id=UUID.randomUUID().toString();
        try(var c=connections.open();var s=c.prepareStatement("INSERT INTO cs_workflows(id,user_id,order_no,status,attempts,lease_until) VALUES(?,?,?,'PENDING',0,0)")) {
            s.setString(1,id);s.setString(2,user);s.setString(3,orderNo);s.executeUpdate();return id;
        } catch(SQLException e) { throw unavailable(); }
    }
    public Claim claim(String user,String id) {
        try(var c=connections.open()) {
            c.setAutoCommit(false);
            try(var s=c.prepareStatement("SELECT order_no,status,attempts,lease_until FROM cs_workflows WHERE id=? AND user_id=? FOR UPDATE")) {
                s.setString(1,id);s.setString(2,user);
                try(var r=s.executeQuery()) {
                    if(!r.next()) throw missing();
                    String status=r.getString(2);int attempt=r.getInt(3);
                    if("SUCCEEDED".equals(status) || ("RUNNING".equals(status) && r.getLong(4)>System.currentTimeMillis()))
                        throw new ResponseStatusException(HttpStatus.CONFLICT,"任务已完成或正在执行");
                    if(attempt>=5) throw new ResponseStatusException(HttpStatus.CONFLICT,"恢复次数达到上限");
                    String order=r.getString(1), token=UUID.randomUUID().toString();
                    try(var u=c.prepareStatement("UPDATE cs_workflows SET status='RUNNING',attempts=?,lease_until=?,token=? WHERE id=?")) {
                        u.setInt(1,attempt+1);u.setLong(2,System.currentTimeMillis()+180000);u.setString(3,token);u.setString(4,id);u.executeUpdate();
                    }
                    c.commit();return new Claim(id,order,token,attempt+1);
                }
            } finally { c.rollback(); }
        } catch(SQLException e) { throw unavailable(); }
    }
    public void event(Claim claim,String tool,String phase,String argument,String code) {
        mutate(claim,(c)-> {
            try(var s=c.prepareStatement("INSERT INTO cs_workflow_events(workflow_id,attempt,tool,phase,argument,code,event_time) VALUES(?,?,?,?,?,?,?)")) {
                s.setString(1,claim.id());s.setInt(2,claim.attempt());s.setString(3,tool);s.setString(4,phase);
                s.setString(5,argument);s.setString(6,code);s.setLong(7,System.currentTimeMillis());s.executeUpdate();
            }
        });
    }
    public void finish(Claim claim,OrderAfterSalesWorkflow.Outcome outcome) {
        final String payload;
        try { payload=outcome==null?null:json.writeValueAsString(outcome); } catch(Exception e) { throw unavailable(); }
        mutate(claim,c->{
            try(var s=c.prepareStatement("UPDATE cs_workflows SET status=?,result_json=?,lease_until=0 WHERE id=?")) {
                s.setString(1,outcome==null?"FAILED":outcome.status().name());s.setString(2,payload);s.setString(3,claim.id());s.executeUpdate();
            }
        });
    }
    @FunctionalInterface private interface Change { void apply(Connection c) throws SQLException; }
    private void mutate(Claim claim,Change change) {
        try(var c=connections.open()) {
            c.setAutoCommit(false);
            try {
                try(var s=c.prepareStatement("SELECT token,status FROM cs_workflows WHERE id=? FOR UPDATE")) {
                    s.setString(1,claim.id());try(var r=s.executeQuery()) {
                        if(!r.next() || !claim.token().equals(r.getString(1)) || !"RUNNING".equals(r.getString(2)))
                            throw new ResponseStatusException(HttpStatus.CONFLICT,"执行权已失效");
                    }
                }
                change.apply(c);c.commit();
            } finally { c.rollback(); }
        } catch(SQLException e) { throw unavailable(); }
    }
    public Trace get(String user,String id) {
        try(var c=connections.open()) {
            c.setAutoCommit(false);c.setTransactionIsolation(Connection.TRANSACTION_REPEATABLE_READ);
            try(var s=c.prepareStatement("SELECT status,attempts,lease_until,result_json FROM cs_workflows WHERE id=? AND user_id=?")) {
                s.setString(1,id);s.setString(2,user);
                try(var r=s.executeQuery()) {
                    if(!r.next()) throw missing();
                    String status=r.getString(1);int attempts=r.getInt(2);long lease=r.getLong(3);
                    String raw=r.getString(4);
                    var result=raw==null?null:json.readValue(raw,OrderAfterSalesWorkflow.Outcome.class);
                    List<Event> events=new ArrayList<>();
                    try(var e=c.prepareStatement("SELECT attempt,tool,phase,argument,code,event_time FROM cs_workflow_events WHERE workflow_id=? ORDER BY id")) {
                        e.setString(1,id);try(var rows=e.executeQuery()) {while(rows.next()) events.add(new Event(rows.getInt(1),rows.getString(2),rows.getString(3),rows.getString(4),rows.getString(5),rows.getLong(6)));}
                    }
                    c.commit();return new Trace(id,status,attempts,lease,result,List.copyOf(events));
                }
            } finally { c.rollback(); }
        } catch(ResponseStatusException e) { throw e; } catch(Exception e) { throw unavailable(); }
    }
    private static ResponseStatusException missing() { return new ResponseStatusException(HttpStatus.NOT_FOUND,"任务不存在或无权访问"); }
    private static ResponseStatusException unavailable() { return new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,"任务记录存储暂不可用"); }
}
