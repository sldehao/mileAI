package com.example.chat.business;

import org.springframework.stereotype.Service;
import org.springframework.context.annotation.Profile;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;
import static com.example.chat.business.BusinessQueries.*;

@Service
@Profile("mysql-tools")
public class RecoverableOrderWorkflow {
    private final BusinessQueries queries;
    private final WorkflowJournal journal;
    public RecoverableOrderWorkflow(BusinessQueries queries,WorkflowJournal journal) { this.queries=queries;this.journal=journal; }
    private String owner(User user) {
        if(user==null || user.id()==null || user.id().isBlank()) throw new ResponseStatusException(HttpStatus.UNAUTHORIZED,"请先登录");
        return user.id();
    }
    public WorkflowJournal.Trace start(User user,String orderNo) {
        String uid=owner(user);
        if(orderNo==null || !orderNo.matches("[A-Za-z0-9_-]{1,64}")) throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"订单号格式无效");
        return resume(user,journal.create(uid,orderNo));
    }
    public WorkflowJournal.Trace get(User user,String id) { return journal.get(owner(user),id); }
    public WorkflowJournal.Trace resume(User user,String id) {
        String uid=owner(user);
        var claim=journal.claim(uid,id);
        BusinessQueries traced=new BusinessQueries() {
            public Result<Order> queryOrder(User u,String no) {
                journal.event(claim,"query_order","STARTED",no,null);
                var r=queries.queryOrder(u,no);
                journal.event(claim,"query_order","FINISHED",no,r.code().name());return r;
            }
            public Result<AfterSales> queryAfterSales(User u,String no) {
                journal.event(claim,"query_after_sales","STARTED",no,null);
                var r=queries.queryAfterSales(u,no);
                journal.event(claim,"query_after_sales","FINISHED",no,r.code().name());return r;
            }
        };
        try {
            var result=new OrderAfterSalesWorkflow(traced).execute(user,claim.orderNo());
            var saved=new OrderAfterSalesWorkflow.Outcome(id,result.status(),result.code(),result.order(),result.afterSales(),result.steps());
            journal.finish(claim,saved);
        } catch(RuntimeException ex) {
            // A storage outage leaves RUNNING recoverable after its lease; never hide the failure.
            try {journal.event(claim,"workflow","FAILED",claim.orderNo(),"EXECUTION_ERROR");journal.finish(claim,null);}
            catch(RuntimeException ignored) { }
            throw ex;
        }
        return journal.get(uid,id);
    }
}
