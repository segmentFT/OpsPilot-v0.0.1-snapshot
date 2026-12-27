package com.example.opspilot.knowledge.storage;

/**
 * 原始知识文件保存后的结果。
 *
 * @param storageKey 可持久化到数据库的相对存储键
 * @param size 文件字节数
 * @param checksumSha256 文件内容的 SHA-256 摘要
 */
public record StoredDocument(String storageKey, long size, String checksumSha256) {
}
