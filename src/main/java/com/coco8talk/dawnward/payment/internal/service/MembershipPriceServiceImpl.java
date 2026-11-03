package com.coco8talk.dawnward.payment.internal.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.coco8talk.dawnward.payment.internal.convert.MembershipPriceMapStruct;
import com.coco8talk.dawnward.payment.internal.model.vo.MembershipPriceVO;
import com.coco8talk.dawnward.payment.internal.persistence.MembershipPrice;
import com.coco8talk.dawnward.payment.internal.persistence.MembershipPriceMapper;
import org.springframework.stereotype.Service;

import java.util.List;

@Service
public class MembershipPriceServiceImpl implements MembershipPriceService {

    private static final int STATUS_ENABLED = 1;

    private final MembershipPriceMapper membershipPriceMapper;

    public MembershipPriceServiceImpl(MembershipPriceMapper membershipPriceMapper) {
        this.membershipPriceMapper = membershipPriceMapper;
    }

    @Override
    public List<MembershipPriceVO> listEnabledPrices() {
        List<MembershipPrice> prices = membershipPriceMapper.selectList(
            new LambdaQueryWrapper<MembershipPrice>()
                .eq(MembershipPrice::getStatus, STATUS_ENABLED)
                .orderByAsc(MembershipPrice::getLevelId)
                .orderByAsc(MembershipPrice::getDurationValue)
                .orderByAsc(MembershipPrice::getId));
        return MembershipPriceMapStruct.INSTANCE.entitiesToVos(prices);
    }
}
