package com.example.chat.business;
import java.security.Principal;
import org.springframework.context.annotation.Profile;
import org.springframework.web.bind.annotation.*;
import reactor.core.publisher.Mono;
import reactor.core.scheduler.Schedulers;
/**
 * 可恢复流程接口：创建任务、按所属用户查询轨迹，以及显式恢复失败任务。
 */
@RestController
@Profile("mysql-tools")
@RequestMapping("/api/business/workflows")
public class WorkflowRecoveryController {
    private final RecoverableOrderWorkflow service;
    public WorkflowRecoveryController(RecoverableOrderWorkflow service) {this.service=service;}
    /**
     * 创建可恢复任务的入参，任务归属由服务端身份确定。
     */
    public record Input(String orderNo) {}
    private BusinessQueries.User user(Principal p) {return p==null?null:new BusinessQueries.User(p.getName());}
    @PostMapping public Mono<WorkflowJournal.Trace> start(@RequestBody Input input,Principal p) {
        return Mono.fromCallable(()->service.start(user(p),input.orderNo())).subscribeOn(Schedulers.boundedElastic());
    }
    @GetMapping("/{id}") public Mono<WorkflowJournal.Trace> get(@PathVariable String id,Principal p) {
        return Mono.fromCallable(()->service.get(user(p),id)).subscribeOn(Schedulers.boundedElastic());
    }
    @PostMapping("/{id}/resume") public Mono<WorkflowJournal.Trace> resume(@PathVariable String id,Principal p) {
        return Mono.fromCallable(()->service.resume(user(p),id)).subscribeOn(Schedulers.boundedElastic());
    }
}
