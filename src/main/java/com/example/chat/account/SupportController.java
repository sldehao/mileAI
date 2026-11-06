package com.example.chat.account;

import com.example.chat.business.*;
import org.springframework.web.bind.annotation.*;
import org.springframework.context.annotation.Profile;
import reactor.core.publisher.Mono;
import reactor.core.scheduler.Schedulers;
import java.security.Principal;
import java.util.List;

/** 人工客服工作台；普通用户与 AI 工具不拥有此代查权限。 */
@RestController
@Profile("mysql-tools")
@RequestMapping("/api/support")
public class SupportController {
    private final AccountService accounts;
    private final JdbcBusinessQueries queries;
    public SupportController(AccountService accounts,JdbcBusinessQueries.Connections db){this.accounts=accounts;this.queries=new JdbcBusinessQueries(db);}
    public record OrderInput(String orderNo) {}
    public record CaseInput(String afterSalesNo) {}
    @GetMapping("/customers")
    public Mono<List<AccountService.Customer>> customers(Principal principal){return Mono.fromCallable(()->accounts.customers(AccountService.identity(principal))).subscribeOn(Schedulers.boundedElastic());}
    @PostMapping("/order")
    public Mono<BusinessQueries.Result<BusinessQueries.Order>> order(@RequestBody OrderInput input,Principal principal){return Mono.fromCallable(()->{
        var user=AccountService.identity(principal);AccountService.support(user);
        return queries.queryAssignedOrder(new BusinessQueries.User(user.userId()),input.orderNo());
    }).subscribeOn(Schedulers.boundedElastic());}
    @PostMapping("/after-sales")
    public Mono<BusinessQueries.Result<BusinessQueries.AfterSales>> afterSales(@RequestBody CaseInput input,Principal principal){return Mono.fromCallable(()->{
        var user=AccountService.identity(principal);AccountService.support(user);
        return queries.queryAssignedAfterSales(new BusinessQueries.User(user.userId()),input.afterSalesNo());
    }).subscribeOn(Schedulers.boundedElastic());}
}
