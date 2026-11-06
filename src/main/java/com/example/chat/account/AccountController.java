package com.example.chat.account;

import org.springframework.web.bind.annotation.*;
import org.springframework.context.annotation.Profile;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.*;
import org.springframework.web.server.ServerWebExchange;
import reactor.core.publisher.Mono;
import reactor.core.scheduler.Schedulers;
import java.security.Principal;
import java.util.Map;
import java.util.concurrent.Callable;

/** 登录凭据仅写入 HttpOnly Cookie；页面只接触身份与 CSRF 令牌。 */
@RestController
@Profile("mysql-tools")
@RequestMapping("/api/auth")
public class AccountController {
    private final AccountService accounts;
    private final boolean secureCookie;
    public AccountController(AccountService accounts,@Value("${business.auth.secure-cookie:false}") boolean secureCookie){this.accounts=accounts;this.secureCookie=secureCookie;}
    public record Credentials(String username,String password) {}
    public record Reset(String username,String recoveryCode,String newPassword) {}
    public record Change(String oldPassword,String newPassword) {}
    private <T> Mono<T> work(Callable<T> action){return Mono.fromCallable(action).subscribeOn(Schedulers.boundedElastic());}
    private void cookie(ServerWebExchange exchange,String value,long seconds){exchange.getResponse().addCookie(ResponseCookie.from("CS_SESSION",value).httpOnly(true).secure(secureCookie||"https".equals(exchange.getRequest().getURI().getScheme())).sameSite("Strict").path("/").maxAge(seconds).build());}
    private Map<String,Object> view(AccountService.Identity user){return Map.of("authenticated",true,"username",user.username(),"role",user.role(),"csrfToken",user.csrf());}
    @PostMapping(value="/register",consumes="application/json")
    public Mono<AccountService.Registered> register(@RequestBody Credentials input){return work(()->accounts.register(input.username(),input.password()));}
    @PostMapping(value="/login",consumes="application/json")
    public Mono<Map<String,Object>> login(@RequestBody Credentials input,ServerWebExchange exchange){return work(()->{var login=accounts.login(input.username(),input.password());cookie(exchange,login.token(),28800);return view(login.identity());});}
    @GetMapping("/me")
    public Map<String,Object> me(Principal principal){return view(AccountService.identity(principal));}
    @PostMapping("/logout")
    public Mono<Map<String,Boolean>> logout(Principal principal,ServerWebExchange exchange){return work(()->{accounts.logout(AccountService.identity(principal));cookie(exchange,"",0);return Map.of("success",true);});}
    @PostMapping(value="/reset-password",consumes="application/json")
    public Mono<AccountService.Registered> reset(@RequestBody Reset input,ServerWebExchange exchange){return work(()->{var result=accounts.reset(input.username(),input.recoveryCode(),input.newPassword());cookie(exchange,"",0);return result;});}
    @PostMapping(value="/change-password",consumes="application/json")
    public Mono<AccountService.Registered> change(@RequestBody Change input,Principal principal,ServerWebExchange exchange){return work(()->{var result=accounts.change(AccountService.identity(principal),input.oldPassword(),input.newPassword());cookie(exchange,"",0);return result;});}
}
