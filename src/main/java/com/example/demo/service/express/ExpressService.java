package com.example.demo.service.express;

/**
 * 快递物流查询服务。
 */
public interface ExpressService {

    /**
     * 按单号查询物流轨迹。
     *
     * @param trackingNo 快递单号
     * @param company    快递公司编码或中文名（如 圆通、顺丰）；为空则自动识别
     * @param phoneTail  收寄人手机后四位（顺丰、中通等必填）
     * @return 查询结果
     */
    ExpressOutcome track(String trackingNo, String company, String phoneTail);
}
