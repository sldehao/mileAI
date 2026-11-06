package com.example.chat.business;

import java.security.Principal;
import java.util.Map;
import org.springframework.context.annotation.Profile;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

/**
 * 身份验证探测接口：供页面确认凭据有效，不返回用户详情。
 */
@RestController
@Profile("mysql-tools")
public class BusinessIdentityController {
    /**
     * 检查过滤器是否已提供可信身份；只返回验证状态，不泄露用户详情。
     */
    @GetMapping("/api/business/identity")
    public Map<String,Boolean> identity(Principal principal) {
        if(principal==null) throw new ResponseStatusException(HttpStatus.UNAUTHORIZED);
        return Map.of("authenticated",true);
    }
}
