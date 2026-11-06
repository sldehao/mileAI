package com.example.chat.business;

import java.util.*;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Service;
import static com.example.chat.business.BusinessQueries.*;

/**
 * 请求内的只读两步流程，状态互不共享；不自动重试，也不持久化执行记录。
 */
@Service
@Profile("mysql-tools")
public class OrderAfterSalesWorkflow {
    /**
     * 整体流程状态：成功、失败或部分成功。
     */
    public enum Status { SUCCEEDED, FAILED, PARTIAL_SUCCESS }
    /**
     * 单步状态：成功、失败或因前置条件不满足而跳过。
     */
    public enum StepStatus { SUCCEEDED, FAILED, SKIPPED }
    /**
     * 单步执行结果，记录步骤名、状态和可供程序判断的结果码。
     */
    public record Step(String name, StepStatus status, String code) {}
    /**
     * 两步查询快照；steps 使用不可变副本，防止返回后被其他代码修改。
     */
    public record Outcome(String workflowId, Status status, String code, Order order,
                          AfterSales afterSales, List<Step> steps) {
        public Outcome { steps = List.copyOf(steps); }
    }
    private final BusinessQueries queries;
    public OrderAfterSalesWorkflow(BusinessQueries queries) { this.queries = queries; }

    /**
     * 按顺序执行查询：订单失败立即结束；售后失败保留已授权订单并标记部分成功。
     */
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
        // 第二步只使用已授权订单返回的售后编号，不能接受客户端另传的关联编号。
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
