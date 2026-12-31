package com.ruoyi.system.service.impl;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import com.ruoyi.common.constant.CacheConstants;
import com.ruoyi.common.core.redis.RedisCache;
import com.ruoyi.common.exception.ServiceException;
import com.ruoyi.common.utils.DateUtils;
import com.ruoyi.common.utils.StringUtils;
import com.ruoyi.common.utils.spring.SpringUtils;
import com.ruoyi.system.domain.AppGoodsRelated;
import com.ruoyi.system.domain.AppGoodsSku;
import com.ruoyi.system.domain.AppGoodsSkuOption;
import com.ruoyi.system.domain.AppGoodsEducationExt;
import com.ruoyi.system.domain.GoodsSalePrice;
import com.ruoyi.system.domain.vo.AppGoodsVo;
import com.ruoyi.system.mapper.AppGoodsRelatedMapper;
import com.ruoyi.system.mapper.AppGoodsSkuMapper;
import com.ruoyi.system.mapper.AppGoodsSkuOptionMapper;
import com.ruoyi.system.mapper.AppGoodsEducationExtMapper;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import com.ruoyi.system.mapper.AppGoodsMapper;
import com.ruoyi.system.domain.AppGoods;
import com.ruoyi.system.service.IAppGoodsService;

/**
 * 商品Service业务层处理
 * 
 * @author lankong
 * @date 2025-03-31
 */
@Service
public class AppGoodsServiceImpl implements IAppGoodsService 
{
    @Autowired
    private AppGoodsMapper appGoodsMapper;
    @Autowired
    private AppGoodsSkuMapper appGoodsSkuMapper;
    @Autowired
    private AppGoodsSkuOptionMapper appGoodsSkuOptionMapper;
    @Autowired
    private AppGoodsRelatedMapper appGoodsRelatedMapper;
    @Autowired
    private AppGoodsEducationExtMapper appGoodsEducationExtMapper;

    /**
     * 查询商品
     * 
     * @param goodsId 商品主键
     * @return 商品
     */
    @Override
    public AppGoods selectAppGoodsByGoodsId(Long goodsId)
    {
        AppGoods retgoods = appGoodsMapper.selectAppGoodsByGoodsId(goodsId);
        if (retgoods == null) return null;
        AppGoodsRelated querelated = new AppGoodsRelated();
        querelated.setGoodsId(goodsId);
        List<AppGoodsRelated> relatedList = appGoodsRelatedMapper.selectAppGoodsRelatedList(querelated);
        retgoods.setFeatures(relatedList);
        AppGoodsSku querySku = new AppGoodsSku();
        querySku.setGoodsId(goodsId);
        List<AppGoodsSku> skuList = appGoodsSkuMapper.selectAppGoodsSkuList(querySku);
        if(null!=skuList && skuList.size()>0){
            for (int i = 0; i < skuList.size(); i++){
                AppGoodsSkuOption queryOption = new AppGoodsSkuOption();
                queryOption.setSkuId(skuList.get(i).getSkuId());
                List<AppGoodsSkuOption> optionList = appGoodsSkuOptionMapper.selectAppGoodsSkuOptionList(queryOption);
                if(null!=optionList && optionList.size()>0){
                    skuList.get(i).setOptions(optionList);
                }
            }
            retgoods.setOptionList(skuList);
        }
        if ("education".equals(retgoods.getGoodsType())) {
            retgoods.setEducationExt(appGoodsEducationExtMapper.selectAppGoodsEducationExtByGoodsId(goodsId));
        }
        return retgoods;
    }

    /**
     * 查询商品列表
     * 
     * @param appGoods 商品
     * @return 商品
     */
    @Override
    public List<AppGoods> selectAppGoodsList(AppGoods appGoods)
    {
        List<AppGoods> list = appGoodsMapper.selectAppGoodsList(appGoods);
        if (list != null && !list.isEmpty()) {
            List<Long> educationGoodsIds = new ArrayList<Long>();
            for (AppGoods goods : list) {
                if (goods != null && "education".equals(goods.getGoodsType()) && goods.getGoodsId() != null) {
                    educationGoodsIds.add(goods.getGoodsId());
                }
            }
            if (!educationGoodsIds.isEmpty()) {
                List<AppGoodsEducationExt> extList = appGoodsEducationExtMapper.selectAppGoodsEducationExtByGoodsIds(educationGoodsIds);
                Map<Long, AppGoodsEducationExt> extByGoodsId = new HashMap<Long, AppGoodsEducationExt>();
                if (extList != null) {
                    for (AppGoodsEducationExt ext : extList) {
                        if (ext != null && ext.getGoodsId() != null) {
                            extByGoodsId.put(ext.getGoodsId(), ext);
                        }
                    }
                }
                for (AppGoods goods : list) {
                    if (goods != null && "education".equals(goods.getGoodsType()) && goods.getGoodsId() != null) {
                        goods.setEducationExt(extByGoodsId.get(goods.getGoodsId()));
                    }
                }
            }
        }
        return list;
    }

    /**
     * 新增商品
     * 
     * @param appGoods 商品
     * @return 结果
     */
    @Override
    @Transactional
    public int insertAppGoods(AppGoods appGoods)
    {
        validateNewSkuLinks(appGoods.getOptionList());
        prepareSalePrice(appGoods, null);
        appGoods.setGoodsId(null);
        appGoods.setCreateTime(DateUtils.getNowDate());
        int inserted = appGoodsMapper.insertAppGoods(appGoods);
        if (inserted == 0) return 0;
        saveSkus(appGoods, true);
        List<AppGoodsRelated> features = appGoods.getFeatures();
        if(null!=features){
            for(int i = 0; i < features.size(); i++){
                AppGoodsRelated feature = features.get(i);
                feature.setId(null);
                feature.setGoodsId(appGoods.getGoodsId());
                feature.setSortOrder(i+1);
                feature.setCreateTime(DateUtils.getNowDate());
                appGoodsRelatedMapper.insertAppGoodsRelated(feature);
            }
        }
        saveEducationExt(appGoods);
        return inserted;
    }

    /**
     * 修改商品
     * 
     * @param appGoods 商品
     * @return 结果
     */
    @Override
    @Transactional
    public int updateAppGoods(AppGoods appGoods)
    {
        // This existing mapper query locks by goods ID, regardless of type. Use the same
        // row lock as quick publication so a partial PUT can't validate against stale prices.
        AppGoods previous = appGoodsMapper.selectRetailGoodsForUpdate(appGoods.getGoodsId());
        if (previous == null) return 0;
        prepareSalePrice(appGoods, previous);
        int retint = appGoodsMapper.updateAppGoods(appGoods);
        saveSkus(appGoods, false);
        removeTravelSkus(appGoods);
        List<AppGoodsRelated> features = appGoods.getFeatures();
        appGoodsRelatedMapper.deleteByProductId(appGoods.getGoodsId());
        if(null!=features){
            for(int i = 0; i < features.size(); i++){
                AppGoodsRelated feature = features.get(i);
                feature.setGoodsId(appGoods.getGoodsId());
                feature.setSortOrder(i+1);
                feature.setCreateTime(DateUtils.getNowDate());
                appGoodsRelatedMapper.insertAppGoodsRelated(feature);
            }
        }
        saveEducationExt(appGoods);
        return retint;
    }

    private static void prepareSalePrice(AppGoods changes, AppGoods previous) {
        Integer isSku = changes.getIsSku();
        if (isSku == null && previous != null) isSku = previous.getIsSku();
        if (Integer.valueOf(1).equals(isSku)) return;

        BigDecimal price = changes.getPrice();
        String status = changes.getStatus();
        BigDecimal vipPrice = changes.getVipPrice();
        if (previous != null) {
            if (price == null) price = previous.getPrice();
            if (status == null) status = previous.getStatus();
            if (vipPrice == null) {
                vipPrice = previous.getVipPrice();
                // Preserve an omitted custom price on a partial update, but follow regular
                // price changes when the persisted VIP price was the old default.
                if (vipPrice != null && previous.getPrice() != null
                        && vipPrice.compareTo(previous.getPrice()) == 0 && changes.getPrice() != null) {
                    vipPrice = null;
                }
            }
        }
        if ("1".equals(status)) GoodsSalePrice.requirePublishedPrice(price);
        if (!GoodsSalePrice.isPositive(vipPrice) && GoodsSalePrice.isPositive(price)) {
            changes.setVipPrice(GoodsSalePrice.defaultVipPrice(price, vipPrice));
        }
    }

    // A POST can only link a child to a new parent in the same request, never to a
    // persisted ID from the original listing. Validate before inserting the parent goods row.
    private static void validateNewSkuLinks(List<AppGoodsSku> skus) {
        if (skus == null) return;
        Map<String, AppGoodsSku> draftParents = new HashMap<>();
        for (AppGoodsSku sku : skus) {
            if (isTemporarySkuId(sku.getTmpSkuId()) && draftParents.put(sku.getTmpSkuId(), sku) != null) {
                throw new ServiceException("规格临时标识重复，请重新打开商品编辑");
            }
            String parentId = sku.getParSkuId();
            if (StringUtils.isNotEmpty(parentId) && !"0".equals(parentId)) {
                throw new ServiceException("新增商品的规格不能引用已有商品的规格");
            }
        }
        for (AppGoodsSku sku : skus) {
            if (!isTemporarySkuId(sku.getTmpParSkuId())) continue;
            AppGoodsSku parent = draftParents.get(sku.getTmpParSkuId());
            if (parent == null || isTemporarySkuId(parent.getTmpParSkuId())) {
                throw new ServiceException("未找到有效的规格父级，请重新选择");
            }
        }
    }

    private void saveSkus(AppGoods goods, boolean insertingGoods) {
        List<AppGoodsSku> submitted = goods.getOptionList();
        if (submitted == null || submitted.isEmpty()) return;
        Long goodsId = goods.getGoodsId();
        boolean travel = "hotel".equals(goods.getGoodsType());
        List<AppGoodsSku> skus = new ArrayList<>(submitted);
        if (travel) {
            for (int i = 0; i < skus.size(); i++) {
                if (skus.get(i).getSortOrder() == null) skus.get(i).setSortOrder(i + 1);
            }
        } else {
            skus.sort(Comparator.comparing(AppGoodsSku::getSkuType, Comparator.nullsFirst(Comparator.naturalOrder())));
        }
        if (travel || insertingGoods) {
            // Resolve generated parent IDs first without changing the travel rank used on readback.
            skus.sort(Comparator.comparing(sku -> isTemporarySkuId(sku.getTmpParSkuId())));
        }
        Map<String, Long> newSkuIds = new HashMap<>();
        for (int i = 0; i < skus.size(); i++) {
            AppGoodsSku sku = skus.get(i);
            boolean newSku = insertingGoods || sku.getSkuId() == null || sku.getSkuId() <= 0;
            if (isTemporarySkuId(sku.getTmpParSkuId())) {
                Long parentId = newSkuIds.get(sku.getTmpParSkuId());
                if (parentId != null) {
                    sku.setParSkuId(parentId.toString());
                } else if (travel || insertingGoods) {
                    throw new ServiceException("未找到规格的父级，请重新选择");
                }
            }
            if (newSku) {
                sku.setSkuId(null);
                sku.setGoodsId(goodsId);
                if (!travel) sku.setSortOrder(i + 1);
                sku.setCreateTime(DateUtils.getNowDate());
                appGoodsSkuMapper.insertAppGoodsSku(sku);
            } else {
                if (travel) {
                    AppGoodsSku existing = appGoodsSkuMapper.selectAppGoodsSkuBySkuId(sku.getSkuId());
                    if (existing == null || !goodsId.equals(existing.getGoodsId())) {
                        throw new ServiceException("规格已变更，请刷新后再试");
                    }
                    sku.setGoodsId(goodsId);
                }
                appGoodsSkuMapper.updateAppGoodsSku(sku);
            }
            if (isTemporarySkuId(sku.getTmpSkuId())) newSkuIds.put(sku.getTmpSkuId(), sku.getSkuId());
            saveSkuOptions(goodsId, sku, newSku);
        }
    }

    private void saveSkuOptions(Long goodsId, AppGoodsSku sku, boolean newSku) {
        List<AppGoodsSkuOption> options = sku.getOptions();
        if (options == null) return;
        for (int i = 0; i < options.size(); i++) {
            AppGoodsSkuOption option = options.get(i);
            if (!newSku && option.getOptionId() != null && option.getOptionId() > 0) {
                appGoodsSkuOptionMapper.updateAppGoodsSkuOption(option);
            } else {
                option.setOptionId(null);
                option.setGoodsId(goodsId);
                option.setSkuId(sku.getSkuId());
                option.setOptionSort(i + 1);
                option.setCreateTime(DateUtils.getNowDate());
                appGoodsSkuOptionMapper.insertAppGoodsSkuOption(option);
            }
        }
    }

    private static boolean isTemporarySkuId(String id) {
        return id != null && id.startsWith("temp_");
    }

    private void removeTravelSkus(AppGoods goods) {
        if (!"hotel".equals(goods.getGoodsType()) || goods.getRemovedSkuIds() == null) return;
        Long goodsId = goods.getGoodsId();
        for (Long skuId : new LinkedHashSet<>(goods.getRemovedSkuIds())) {
            if (skuId == null || skuId <= 0) continue;
            AppGoodsSku children = new AppGoodsSku();
            children.setGoodsId(goodsId);
            children.setParSkuId(skuId.toString());
            if (appGoodsSkuMapper.selectAppGoodsSkuList(children).isEmpty()
                    && appGoodsSkuMapper.deleteUnorderedHotelSku(goodsId, skuId) > 0) {
                appGoodsSkuOptionMapper.deleteOptionsForSku(goodsId, skuId);
            } else {
                // Preserve both the historical order join and any remaining child relationships.
                appGoodsSkuMapper.retireHotelSku(goodsId, skuId);
            }
        }
    }

    /**
     * 批量删除商品
     * 
     * @param goodsIds 需要删除的商品主键
     * @return 结果
     */
    @Override
    public int deleteAppGoodsByGoodsIds(Long[] goodsIds)
    {
        return appGoodsMapper.deleteAppGoodsByGoodsIds(goodsIds);
    }

    /**
     * 删除商品信息
     * 
     * @param goodsId 商品主键
     * @return 结果
     */
    @Override
    public int deleteAppGoodsByGoodsId(Long goodsId)
    {
        return appGoodsMapper.deleteAppGoodsByGoodsId(goodsId);
    }

    @Override
    public AppGoods getCacheAppGoodsById(Long goodsId) {
        AppGoods appGoods = SpringUtils.getBean(RedisCache.class).getCacheObject(CacheConstants.APP_GOODS+"id:"+goodsId);
        if(null==appGoods){
            appGoods = appGoodsMapper.selectAppGoodsByGoodsId(goodsId);
            if(null!=appGoods){
                SpringUtils.getBean(RedisCache.class).setCacheObject(CacheConstants.APP_GOODS+"id:"+goodsId, appGoods);
            }
        }
        return appGoods;
    }

    @Override
    @Transactional(isolation = Isolation.READ_COMMITTED, rollbackFor = Exception.class)
    public String changeEducationSignup(Long goodsId, boolean ended) {
        // Lock the parent even when a legacy course has no extension row yet.
        if (appGoodsMapper.selectEducationGoodsIdForUpdate(goodsId) == null) {
            throw new ServiceException("未找到课程");
        }
        AppGoodsEducationExt previous = appGoodsEducationExtMapper.selectAppGoodsEducationExtByGoodsId(goodsId);
        if (previous != null && StringUtils.isNotEmpty(previous.getSignupEnd())) {
            throw new ServiceException("报名状态由截止日期决定");
        }
        boolean alreadyEnded = previous != null && Boolean.TRUE.equals(previous.getSignupClosed());
        if (alreadyEnded == ended) {
            throw new ServiceException("报名状态没有变化，请刷新后再试");
        }
        appGoodsEducationExtMapper.changeUndatedCourseSignup(goodsId, ended);
        AppGoodsEducationExt saved = appGoodsEducationExtMapper.selectAppGoodsEducationExtByGoodsId(goodsId);
        if (saved == null || StringUtils.isNotEmpty(saved.getSignupEnd())
                || Boolean.TRUE.equals(saved.getSignupClosed()) != ended) {
            throw new ServiceException("报名设置已变更，请刷新后再试");
        }
        return saved.getSignupPhase();
    }

    private void saveEducationExt(AppGoods appGoods) {
        if (!"education".equals(appGoods.getGoodsType())) {
            return;
        }
        AppGoodsEducationExt ext = appGoods.getEducationExt();
        if (ext == null) {
            return;
        }
        ext.setGoodsId(appGoods.getGoodsId());
        AppGoodsEducationExt existing = appGoodsEducationExtMapper.selectAppGoodsEducationExtByGoodsId(appGoods.getGoodsId());
        if (existing != null) {
            appGoodsEducationExtMapper.updateAppGoodsEducationExt(ext);
        } else {
            ext.setExtId(null);
            appGoodsEducationExtMapper.insertAppGoodsEducationExt(ext);
        }
    }
}
