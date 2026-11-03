package com.coco8talk.dawnward.payment.internal.service;

import com.coco8talk.dawnward.payment.internal.model.vo.MembershipPriceVO;

import java.util.List;

/**
 * 会员价格查询服务
 */
public interface MembershipPriceService {

    /**
     * 查询所有启用的会员价格，按等级、时长数值、主键升序。
     *
     * @return 启用的会员价格列表
     */
    List<MembershipPriceVO> listEnabledPrices();
}
