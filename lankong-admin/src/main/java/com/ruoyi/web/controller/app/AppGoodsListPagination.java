package com.ruoyi.web.controller.app;

import com.github.pagehelper.PageHelper;
import com.ruoyi.common.core.page.PageDomain;
import com.ruoyi.common.core.page.TableSupport;
import com.ruoyi.system.domain.AppGoods;

/** Keeps catalog ordering in MyBatis, not PageHelper's SQL order-by rewriter. */
public final class AppGoodsListPagination
{
    private AppGoodsListPagination() { }

    public static void startPage(AppGoods goods)
    {
        PageDomain page = TableSupport.buildPageRequest();
        // Never trust a client-supplied params value for the internal sort option.
        goods.getParams().remove("catalogPriceDirection");
        if ("price".equals(page.getOrderByColumn())
                && ("asc".equals(page.getIsAsc()) || "desc".equals(page.getIsAsc())))
        {
            goods.getParams().put("catalogPriceDirection", page.getIsAsc());
        }
        // The mapper retains the catalog's natural/default order unless price is selected.
        // In particular, do not send orderBy to PageHelper: its parser cannot rewrite
        // the MySQL REGEXP/window expressions used by the production catalog order.
        PageHelper.startPage(page.getPageNum(), page.getPageSize())
                .setReasonable(page.getReasonable());
    }
}
