package com.example.demo.service.stock;

/**
 * 股票行情查询服务。
 */
public interface StockService {

    /**
     * 查询 A 股实时行情。
     *
     * @param code 股票代码（如 sh600519）或中文名（如「茅台」）
     * @return 行情结果
     */
    StockOutcome query(String code);
}
