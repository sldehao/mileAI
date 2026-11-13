package com.example.chat.im;

import com.example.chat.account.AccountService;
import org.springframework.context.annotation.Profile;
import org.springframework.web.bind.annotation.*;
import reactor.core.publisher.Mono;
import reactor.core.scheduler.Schedulers;
import java.security.Principal;
import java.util.List;

/** IM HTTP可靠消息接口：身份与CSRF由公共登录过滤器校验。响应成功才表示持久化成功。 */
@RestController
@Profile("mysql-tools")
@RequestMapping("/api/im")
public class ImMessageController {
    private final ImMessageService service;
    public ImMessageController(ImMessageService service){this.service=service;}
    public record Open(String peerId) {}
    public record Send(String clientMessageId,String content) {}
    public record Ack(String status) {}
    @PostMapping("/conversations")
    public Mono<ImMessageService.Conversation> open(@RequestBody Open input,Principal user){return work(()->service.open(AccountService.identity(user),input.peerId()));}
    @PostMapping("/conversations/{room}/messages")
    public Mono<ImMessageService.Sent> send(@PathVariable String room,@RequestBody Send input,Principal user){return work(()->service.send(AccountService.identity(user),room,input.clientMessageId(),input.content()));}
    @GetMapping("/conversations/{room}/messages")
    public Mono<List<ImMessageService.Message>> list(@PathVariable String room,@RequestParam(defaultValue="0") long afterSeq,@RequestParam(defaultValue="50") int limit,Principal user){return work(()->service.list(AccountService.identity(user),room,afterSeq,limit));}
    @PostMapping("/conversations/{room}/messages/{message}/ack")
    public Mono<ImMessageService.Message> ack(@PathVariable String room,@PathVariable String message,@RequestBody Ack input,Principal user){return work(()->service.ack(AccountService.identity(user),room,message,input.status()));}
    private <T> Mono<T> work(java.util.concurrent.Callable<T> action){return Mono.fromCallable(action).subscribeOn(Schedulers.boundedElastic());}
}
