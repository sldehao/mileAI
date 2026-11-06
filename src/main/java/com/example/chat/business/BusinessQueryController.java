package com.example.chat.business;
import org.springframework.context.annotation.Profile;
import org.springframework.web.bind.annotation.*;
import reactor.core.publisher.Mono;
import reactor.core.scheduler.Schedulers;
import java.security.Principal;
import static com.example.chat.business.BusinessQueries.*;

/**
 * 订单和售后查询接口：从服务端 Principal 获取身份，再调用只读业务服务。
 */
@RestController
@Profile("mysql-tools")
@RequestMapping("/api/business")
public class BusinessQueryController {
    private final BusinessQueries queries;
    public BusinessQueryController(BusinessQueries queries) { this.queries=queries; }
    /**
     * 订单查询入参，只需订单号；用户身份从 Principal 获取。
     */
    public record OrderInput(String orderNo) {}
    /**
     * 售后查询入参，只需售后单号，不接受客户端指定用户。
     */
    public record AfterSalesInput(String afterSalesNo) {}
    /**
     * 将认证后的 Principal 转成业务身份；未认证时返回空，由业务层拒绝。
     */
    private User user(Principal principal) { return principal==null?null:new User(principal.getName()); }
    @PostMapping("/order") public Mono<Result<Order>> order(@RequestBody OrderInput input,Principal principal) {
        return Mono.fromCallable(() -> queries.queryOrder(user(principal),input.orderNo())).subscribeOn(Schedulers.boundedElastic());
    }
    @PostMapping("/after-sales") public Mono<Result<AfterSales>> afterSales(@RequestBody AfterSalesInput input,Principal principal) {
        return Mono.fromCallable(() -> queries.queryAfterSales(user(principal),input.afterSalesNo())).subscribeOn(Schedulers.boundedElastic());
    }
}
