package com.example.demo.service.search;

/**
 * 搜索结果——标题 + 摘要 + 链接。
 */
public record SearchResult(String title, String snippet, String url) {}
