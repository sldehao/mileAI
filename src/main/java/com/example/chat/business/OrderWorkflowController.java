package com.example.chat.business;

import java.security.Principal;
import org.springframework.context.annotation.Profile;
import org.springframework.web.bind.annotation.*;
import reactor.core.publisher.Mono;
import reactor.core.scheduler.Schedulers;

/**
 * 固定两步查询接口：返回订单、售后及每步状态，不提供跨请求恢复。
 */
@RestController
@Profile("mysql-tools")
@RequestMapping("/api/business")
public class OrderWorkflowController {
    private final OrderAfterSalesWorkflow workflow;
    public OrderWorkflowController(OrderAfterSalesWorkflow workflow) { this.workflow = workflow; }
    /**
     * 两步查询入参：只提供订单号，售后单号从订单结果中读取。
     */
    public record Input(String orderNo) {}
    @PostMapping("/order-after-sales")
    public Mono<OrderAfterSalesWorkflow.Outcome> query(@RequestBody Input input, Principal principal) {
        var user = principal == null ? null : new BusinessQueries.User(principal.getName());
        return Mono.fromCallable(() -> workflow.execute(user, input.orderNo()))
                .subscribeOn(Schedulers.boundedElastic());
    }
}
