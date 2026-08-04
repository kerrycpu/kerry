package com.example.demo.service.joke;

/**
 * 笑话/段子查询服务。
 */
public interface JokeService {

    /**
     * 获取随机笑话。
     *
     * @return 笑话结果
     */
    JokeOutcome random();
}
