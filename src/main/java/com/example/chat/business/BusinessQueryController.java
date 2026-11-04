package com.example.chat.business;
import org.springframework.context.annotation.Profile;
import org.springframework.web.bind.annotation.*;
import reactor.core.publisher.Mono;
import reactor.core.scheduler.Schedulers;
import java.security.Principal;
import static com.example.chat.business.BusinessQueries.*;

@RestController
@Profile("mysql-tools")
@RequestMapping("/api/business")
public class BusinessQueryController {
    private final BusinessQueries queries;
    public BusinessQueryController(BusinessQueries queries) { this.queries=queries; }
    public record OrderInput(String orderNo) {}
    public record AfterSalesInput(String afterSalesNo) {}
    private User user(Principal principal) { return principal==null?null:new User(principal.getName()); }
    @PostMapping("/order") public Mono<Result<Order>> order(@RequestBody OrderInput input,Principal principal) {
        return Mono.fromCallable(() -> queries.queryOrder(user(principal),input.orderNo())).subscribeOn(Schedulers.boundedElastic());
    }
    @PostMapping("/after-sales") public Mono<Result<AfterSales>> afterSales(@RequestBody AfterSalesInput input,Principal principal) {
        return Mono.fromCallable(() -> queries.queryAfterSales(user(principal),input.afterSalesNo())).subscribeOn(Schedulers.boundedElastic());
    }
}
