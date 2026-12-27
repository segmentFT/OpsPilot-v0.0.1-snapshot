package com.example.opspilot.common.web;

/**
 * 统一 API 响应结构。
 *
 * <p>该结构用于让客户端稳定区分业务是否成功，并为后续错误码、链路追踪和分页响应保留统一入口。
 * 不在此结构中放置堆栈信息、数据库异常或模型内部内容。</p>
 *
 * @param <T> 成功响应的数据类型
 */
public record ApiResponse<T>(boolean success, String code, String message, T data) {

    /**
     * 创建一个表示成功的响应。
     *
     * @param data 成功返回的数据，可以为空
     * @param <T> 数据类型
     * @return 成功响应
     */
    public static <T> ApiResponse<T> success(T data) {
        return new ApiResponse<>(true, "OK", "操作成功", data);
    }

    /**
     * 创建一个表示失败的响应。
     *
     * @param code 稳定的业务错误码
     * @param message 面向客户端的安全错误说明
     * @param <T> 数据类型
     * @return 失败响应，数据字段为空
     */
    public static <T> ApiResponse<T> failure(String code, String message) {
        return new ApiResponse<>(false, code, message, null);
    }
}
