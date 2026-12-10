package com.ruoyi.system.domain;

/** Read-only projection for native administration; never passed to payment or order writes. */
public class AdminOrderListRow extends AppGoodsOrder {
    private String orderSource;

    public String getOrderSource() {
        return orderSource;
    }

    public void setOrderSource(String orderSource) {
        this.orderSource = orderSource;
    }
}
