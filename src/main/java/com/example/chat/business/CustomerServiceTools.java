package com.example.chat.business;

import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;
import static com.example.chat.business.BusinessQueries.*;

/** Create a fresh instance per authenticated request. Never register a mutable global user. */
public final class CustomerServiceTools {
    private final BusinessQueries queries;
    private final User user;
    public CustomerServiceTools(BusinessQueries queries, User trustedUser) {
        this.queries = queries;
        this.user = trustedUser;
    }
    @Tool(name = "query_order", description = "只读查询当前用户的订单状态。必须提供用户明确给出的订单号，缺少时先追问，不得猜测。失败不能编造状态。")
    public Result<Order> queryOrder(@ToolParam(description = "订单号，1至64个英文字母、数字、下划线或短横线") String orderNo) {
        return queries.queryOrder(user, orderNo);
    }
    @Tool(name = "query_after_sales", description = "只读查询当前用户的售后进度。必须提供明确售后单号，不能把订单号当售后单号。失败不能编造进度或到账时间。")
    public Result<AfterSales> queryAfterSales(@ToolParam(description = "售后单号，1至64个英文字母、数字、下划线或短横线") String afterSalesNo) {
        return queries.queryAfterSales(user, afterSalesNo);
    }
}
