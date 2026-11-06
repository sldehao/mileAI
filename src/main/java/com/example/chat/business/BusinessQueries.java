package com.example.chat.business;

/**
 * 统一业务查询契约；用户身份必须来自服务端认证结果，不能来自模型参数。
 */
public interface BusinessQueries {
    /**
     * 可信用户身份。id 对应业务表 user_id，必须由认证层构造。
     */
    record User(String id) {}
    /**
     * 业务结果码；资源不存在和无权访问统一返回 RESOURCE_NOT_FOUND，避免泄露资源存在性。
     */
    enum Code { OK, UNAUTHENTICATED, INVALID_ARGUMENT, RESOURCE_NOT_FOUND, TOOL_TIMEOUT, TOOL_UNAVAILABLE }
    /**
     * 订单业务状态：待支付、已发货、已完成。
     */
    enum OrderStatus { UNPAID, SHIPPED, COMPLETED }
    /**
     * 售后业务状态：待审核、处理中、已完成。
     */
    enum AfterSalesStatus { PENDING_REVIEW, PROCESSING, COMPLETED }
    /**
     * 订单查询结果；afterSalesNo 可以为空，表示当前没有关联售后单。
     */
    record Order(String orderNo, OrderStatus status, String afterSalesNo, String updatedAt) {}
    /**
     * 售后查询结果；进度与下一步操作来自业务数据，不由模型编造。
     */
    record AfterSales(String afterSalesNo, String orderNo, AfterSalesStatus status,
                      String latestProgress, String nextAction, String updatedAt) {}
    /**
     * 统一业务返回：code 表示成功或失败，dataSource 标识数据源，失败时 data 为空。
     */
    record Result<T>(Code code, String dataSource, T data) {}
    /**
     * 查询指定用户所属的订单，不能只根据订单编号放行。
     */
    Result<Order> queryOrder(User user, String orderNo);
    /**
     * 查询指定用户所属的售后单，并验证其订单关联。
     */
    Result<AfterSales> queryAfterSales(User user, String afterSalesNo);
}
