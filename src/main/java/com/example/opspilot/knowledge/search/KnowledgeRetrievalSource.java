package com.example.opspilot.knowledge.search;

/**
 * 标识知识片段进入候选集的召回通道。
 *
 * <p>该信息会随检索结果返回，便于评测系统区分纯语义命中、纯关键词命中和双通道命中，
 * 同时不会暴露数据库查询语句或内部向量。</p>
 */
public enum KnowledgeRetrievalSource {

    /** 由 pgvector 余弦相似度召回。 */
    VECTOR,

    /** 由精确词项或子串检索召回。 */
    KEYWORD
}
