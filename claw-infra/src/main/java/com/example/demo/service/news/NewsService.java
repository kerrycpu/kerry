package com.example.demo.service.news;

/**
 * 新闻查询服务。
 */
public interface NewsService {

    /**
     * 查询每日新闻。
     *
     * @param type  新闻类型：国内/国际/科技/体育/财经
     * @param count 返回条数，1-10
     * @return 新闻结果
     */
    NewsOutcome query(String type, int count);
}
