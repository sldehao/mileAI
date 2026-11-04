package com.example.chat.business;

/** Stable business contracts; user identity must come from the server, never model arguments. */
public interface BusinessQueries {
    record User(String id) {}
    enum Code { OK, UNAUTHENTICATED, INVALID_ARGUMENT, RESOURCE_NOT_FOUND, TOOL_TIMEOUT, TOOL_UNAVAILABLE }
    enum OrderStatus { UNPAID, SHIPPED, COMPLETED }
    enum AfterSalesStatus { PENDING_REVIEW, PROCESSING, COMPLETED }
    record Order(String orderNo, OrderStatus status, String afterSalesNo, String updatedAt) {}
    record AfterSales(String afterSalesNo, String orderNo, AfterSalesStatus status,
                      String latestProgress, String nextAction, String updatedAt) {}
    record Result<T>(Code code, String dataSource, T data) {}
    Result<Order> queryOrder(User user, String orderNo);
    Result<AfterSales> queryAfterSales(User user, String afterSalesNo);
}
