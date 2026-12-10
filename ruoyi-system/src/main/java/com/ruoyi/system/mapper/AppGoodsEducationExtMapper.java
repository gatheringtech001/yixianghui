package com.ruoyi.system.mapper;

import com.ruoyi.system.domain.AppGoodsEducationExt;
import org.apache.ibatis.annotations.Param;

public interface AppGoodsEducationExtMapper
{
    AppGoodsEducationExt selectAppGoodsEducationExtByGoodsId(Long goodsId);

    int insertAppGoodsEducationExt(AppGoodsEducationExt ext);

    int updateAppGoodsEducationExt(AppGoodsEducationExt ext);

    int changeUndatedCourseSignup(@Param("goodsId") Long goodsId, @Param("ended") boolean ended);

    int deleteAppGoodsEducationExtByGoodsId(Long goodsId);
}
