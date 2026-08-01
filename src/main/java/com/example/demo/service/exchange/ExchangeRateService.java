package com.example.demo.service.exchange;

/**
 * 汇率查询服务接口。
 */
public interface ExchangeRateService {

    /**
     * 查询汇率并转换金额。
     *
     * @param from   源货币代码（CNY/USD/EUR/JPY...）
     * @param to     目标货币代码
     * @param amount 金额
     * @return 汇率结果
     */
    ExchangeRateOutcome convert(String from, String to, double amount);
}
