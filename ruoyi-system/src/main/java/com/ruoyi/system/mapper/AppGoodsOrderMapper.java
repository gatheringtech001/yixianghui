package com.ruoyi.system.mapper;

import java.util.List;
import java.util.Map;

import com.ruoyi.system.domain.AppGoodsOrder;
import com.ruoyi.system.domain.AdminOrderListRow;

/**
 * 商品订单Mapper接口
 * 
 * @author lankong
 * @date 2025-04-06
 */
public interface AppGoodsOrderMapper
{
    @org.apache.ibatis.annotations.Select("SELECT COUNT(*) FROM app_supplier_order WHERE order_id=#{orderId}")
    int countRetailOrder(@org.apache.ibatis.annotations.Param("orderId") Long orderId);
    /**
     * 查询商品订单
     * 
     * @param orderId 商品订单主键
     * @return 商品订单
     */
    public AppGoodsOrder selectAppGoodsOrderByOrderId(Long orderId);

    AppGoodsOrder selectAppGoodsOrderByOrderIdForUpdate(Long orderId);

    /**
     * 查询商品订单列表
     * 
     * @param appGoodsOrder 商品订单
     * @return 商品订单集合
     */
    public List<AppGoodsOrder> selectAppGoodsOrderList(AppGoodsOrder appGoodsOrder);

    List<AdminOrderListRow> selectCombinedAdminOrderList(AppGoodsOrder filter);

    /**
     * 新增商品订单
     * 
     * @param appGoodsOrder 商品订单
     * @return 结果
     */
    public int insertAppGoodsOrder(AppGoodsOrder appGoodsOrder);

    /**
     * 修改商品订单
     * 
     * @param appGoodsOrder 商品订单
     * @return 结果
     */
    public int updateAppGoodsOrder(AppGoodsOrder appGoodsOrder);

    /**
     * 删除商品订单
     * 
     * @param orderId 商品订单主键
     * @return 结果
     */
    public int deleteAppGoodsOrderByOrderId(Long orderId);

    /**
     * 批量删除商品订单
     * 
     * @param orderIds 需要删除的数据主键集合
     * @return 结果
     */
    public int deleteAppGoodsOrderByOrderIds(Long[] orderIds);

    /**
     * 查询商品订单
     * @return
     */
    AppGoodsOrder selectAppGoodsOrderByOrderNo(String orderNo);

    /**
     * 统计教育课程有效报名数
     */
    int countEducationActiveSignupByGoodsId(Long goodsId);

    /**
     * 查询商品订单统计数据
     * @return
     */
    Map selAppGoodsOrderStatData();

}
