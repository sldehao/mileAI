package com.example.chat.business;

import com.fasterxml.jackson.databind.*;
import com.fasterxml.jackson.databind.json.JsonMapper;
import org.springframework.ai.support.ToolCallbacks;
import org.springframework.ai.tool.ToolCallback;
import java.util.*;

/**
 * 请求级工具分发器：固定工具白名单、严格参数结构、服务端可信身份。
 */
public final class AllowedToolDispatcher {
    private final Map<String,ToolCallback> tools=new HashMap<>();
    private final ObjectMapper json=JsonMapper.builder().enable(com.fasterxml.jackson.core.StreamReadFeature.STRICT_DUPLICATE_DETECTION).enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS).build();
    public AllowedToolDispatcher(BusinessQueries queries,BusinessQueries.User user) {
        if(user==null || user.id()==null || user.id().isBlank()) throw new SecurityException("UNAUTHENTICATED");
        for(var cb:ToolCallbacks.from(new CustomerServiceTools(queries,user))) {
            String name=cb.getToolDefinition().name();
            if(Set.of("query_order","query_after_sales").contains(name)) tools.put(name,cb);
        }
    }
    /**
     * 校验工具白名单及参数 JSON 后执行；拒绝额外字段、重复字段、非法编号和尾随内容。
     * @param name 模型请求的工具名称
     * @param arguments 模型生成的参数 JSON，不包含可信用户身份
     * @return 业务查询结果的 JSON 字符串
     */
    public String execute(String name,String arguments) {
        ToolCallback tool=tools.get(name);
        if(tool==null) throw new SecurityException("TOOL_NOT_ALLOWED");
        if(arguments==null || arguments.length()>512) throw new IllegalArgumentException("INVALID_TOOL_ARGUMENTS");
        String key=name.equals("query_order")?"orderNo":"afterSalesNo";
        try {
            JsonNode input=json.readTree(arguments);
            if(input==null || !input.isObject() || input.size()!=1 || !input.has(key) || !input.get(key).isTextual()
                || !input.get(key).asText().matches("[A-Za-z0-9_-]{1,64}")) throw new IllegalArgumentException("INVALID_TOOL_ARGUMENTS");
            return tool.call(json.writeValueAsString(input));
        } catch(com.fasterxml.jackson.core.JsonProcessingException e) {throw new IllegalArgumentException("INVALID_TOOL_ARGUMENTS");}
    }
}
