package com.ruoyi.system.mapper;

import java.util.List;
import com.ruoyi.system.domain.AppGoodsEducationExt;
import org.apache.ibatis.annotations.Param;

public interface AppGoodsEducationExtMapper
{
    AppGoodsEducationExt selectAppGoodsEducationExtByGoodsId(Long goodsId);

    List<AppGoodsEducationExt> selectAppGoodsEducationExtByGoodsIds(@Param("goodsIds") List<Long> goodsIds);

    int insertAppGoodsEducationExt(AppGoodsEducationExt ext);

    int updateAppGoodsEducationExt(AppGoodsEducationExt ext);

    int changeUndatedCourseSignup(@Param("goodsId") Long goodsId, @Param("ended") boolean ended);

    int deleteAppGoodsEducationExtByGoodsId(Long goodsId);
}
