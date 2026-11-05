package com.example.chat.business;

import java.util.*;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Service;
import static com.example.chat.business.BusinessQueries.*;

/** Request-local, read-only workflow. No global mutable state or automatic retries. */
@Service
@Profile("mysql-tools")
public class OrderAfterSalesWorkflow {
    public enum Status { SUCCEEDED, FAILED, PARTIAL_SUCCESS }
    public enum StepStatus { SUCCEEDED, FAILED, SKIPPED }
    public record Step(String name, StepStatus status, String code) {}
    public record Outcome(String workflowId, Status status, String code, Order order,
                          AfterSales afterSales, List<Step> steps) {
        public Outcome { steps = List.copyOf(steps); }
    }
    private final BusinessQueries queries;
    public OrderAfterSalesWorkflow(BusinessQueries queries) { this.queries = queries; }

    public Outcome execute(User user, String orderNo) {
        String id = UUID.randomUUID().toString();
        List<Step> steps = new ArrayList<>();
        Result<Order> orderResult = queries.queryOrder(user, orderNo);
        if (orderResult.code() != Code.OK || orderResult.data() == null) {
            String code = orderResult.code() == Code.OK ? "INVALID_TOOL_RESULT" : orderResult.code().name();
            steps.add(new Step("QUERY_ORDER", StepStatus.FAILED, code));
            steps.add(new Step("QUERY_AFTER_SALES", StepStatus.SKIPPED, "ORDER_QUERY_FAILED"));
            return new Outcome(id, Status.FAILED, code, null, null, steps);
        }
        Order order = orderResult.data();
        if (!Objects.equals(orderNo, order.orderNo())) {
            steps.add(new Step("QUERY_ORDER", StepStatus.FAILED, "INVALID_TOOL_RESULT"));
            steps.add(new Step("QUERY_AFTER_SALES", StepStatus.SKIPPED, "ORDER_QUERY_FAILED"));
            return new Outcome(id, Status.FAILED, "INVALID_TOOL_RESULT", null, null, steps);
        }
        steps.add(new Step("QUERY_ORDER", StepStatus.SUCCEEDED, "OK"));
        if (order.afterSalesNo() == null || order.afterSalesNo().isBlank()) {
            steps.add(new Step("QUERY_AFTER_SALES", StepStatus.SKIPPED, "NO_AFTER_SALES"));
            return new Outcome(id, Status.SUCCEEDED, "NO_AFTER_SALES", order, null, steps);
        }
        // The second argument comes ONLY from the authorized first query.
        Result<AfterSales> result = queries.queryAfterSales(user, order.afterSalesNo());
        String code = result.code().name();
        if (result.code() == Code.OK && (result.data() == null
                || !Objects.equals(order.orderNo(), result.data().orderNo())
                || !Objects.equals(order.afterSalesNo(), result.data().afterSalesNo()))) {
            code = "INVALID_TOOL_RESULT";
        }
        if (!"OK".equals(code)) {
            steps.add(new Step("QUERY_AFTER_SALES", StepStatus.FAILED, code));
            return new Outcome(id, Status.PARTIAL_SUCCESS, code, order, null, steps);
        }
        steps.add(new Step("QUERY_AFTER_SALES", StepStatus.SUCCEEDED, "OK"));
        return new Outcome(id, Status.SUCCEEDED, "OK", order, result.data(), steps);
    }
}
