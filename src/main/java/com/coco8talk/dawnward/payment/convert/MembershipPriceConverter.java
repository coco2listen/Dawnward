package com.coco8talk.dawnward.payment.convert;

import com.coco8talk.dawnward.payment.model.vo.MembershipPriceVO;
import com.coco8talk.dawnward.payment.model.entity.MembershipPrice;
import org.mapstruct.Mapper;
import org.mapstruct.ReportingPolicy;
import org.mapstruct.factory.Mappers;

import java.util.List;

/**
 * 会员价格实体与视图对象的映射转换接口
 */
@Mapper(unmappedTargetPolicy = ReportingPolicy.IGNORE)
public interface MembershipPriceConverter {
    MembershipPriceConverter INSTANCE = Mappers.getMapper(MembershipPriceConverter.class);

    /**
     * 将 MembershipPrice 实体列表转换为 MembershipPriceVO 列表
     *
     * @param prices 待转换的实体列表
     * @return 转换完成的视图对象列表
     */
    List<MembershipPriceVO> entitiesToVos(List<MembershipPrice> prices);
}
