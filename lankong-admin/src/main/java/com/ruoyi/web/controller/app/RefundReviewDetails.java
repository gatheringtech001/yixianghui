package com.ruoyi.web.controller.app;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonUnwrapped;
import com.ruoyi.common.utils.StringUtils;
import com.ruoyi.system.domain.AppActivityOrder;
import com.ruoyi.system.domain.AppAttachments;
import com.ruoyi.system.domain.AppGoodsOrder;
import com.ruoyi.system.domain.AppGoodsOrderAfter;
import com.ruoyi.system.domain.AppUserAddress;
import com.ruoyi.system.service.IAppActivityOrderService;
import com.ruoyi.system.service.IAppAttachmentsService;
import com.ruoyi.system.service.IAppGoodsOrderService;
import com.ruoyi.system.service.IAppUserAddressService;
import com.ruoyi.system.service.impl.RetailOrderStore;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.util.List;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/** Admin-only detail projection; never attaches account, address or payment objects to the response. */
@Component
public class RefundReviewDetails {
    // Return only same-origin uploaded images, not arbitrary URLs saved by submission clients.
    private static final Pattern PROOF_IMAGE = Pattern.compile(
            "(?i)^/profile/upload/(?:[A-Za-z0-9_-]+/)*[\\p{L}\\p{M}\\p{N}_ .-]+\\.(?:png|jpe?g|gif|webp|bmp)$");

    private final AdminMiniProgramNicknames accounts;
    private final IAppGoodsOrderService goodsOrders;
    private final IAppActivityOrderService activityOrders;
    private final IAppUserAddressService addresses;
    private final RetailOrderStore retail;
    private final IAppAttachmentsService attachments;

    public RefundReviewDetails(AdminMiniProgramNicknames accounts, IAppGoodsOrderService goodsOrders,
            IAppActivityOrderService activityOrders, IAppUserAddressService addresses,
            RetailOrderStore retail, IAppAttachmentsService attachments) {
        this.accounts = accounts;
        this.goodsOrders = goodsOrders;
        this.activityOrders = activityOrders;
        this.addresses = addresses;
        this.retail = retail;
        this.attachments = attachments;
    }

    AdminMiniProgramNicknames.Row<Detail> forApplication(AppGoodsOrderAfter application) {
        if (application == null) return null;
        Detail detail = new Detail(application);
        Long applicant = application.getUserId();
        Long orderId = application.getOrderId();
        if (applicant != null && applicant > 0 && orderId != null && orderId > 0) {
            String type = application.getBusinessType();
            if ("3".equals(type)) {
                AppActivityOrder order = activityOrders.selectAppActivityOrderByOrderId(orderId);
                if (order != null && applicant.equals(order.getUserId())) {
                    detail.contactName = order.getSignName();
                    detail.contactPhone = order.getSignMobile();
                    detail.originalOrderNo = order.getOrderNo();
                    detail.originalPaidAmount = order.getPayMoney();
                }
            } else if (type == null || "2".equals(type)) {
                AppGoodsOrder order = goodsOrders.selectAppGoodsOrderByOrderId(orderId);
                if (order != null && applicant.equals(order.getUserId())) {
                    fillGoodsOrderContact(detail, order);
                }
            }
        }
        detail.proofImages = proofImages(application.getAfterId());
        // Membership requests have an account but no separate order contact.
        return accounts.detailWithAccount(detail, row -> row.application.getUserId());
    }

    private List<String> proofImages(Long id) {
        if (id == null || id <= 0) return java.util.Collections.emptyList();
        AppAttachments filter = new AppAttachments();
        filter.setBussId(id);
        filter.setBussType("001");
        filter.setAttStatus("1");
        return attachments.selectAppAttachmentsList(filter).stream().map(AppAttachments::getFilePath)
                .filter(path -> path != null && PROOF_IMAGE.matcher(path).matches())
                .distinct().collect(Collectors.toList());
    }

    private void fillGoodsOrderContact(Detail detail, AppGoodsOrder order) {
        detail.contactName = order.getContactName();
        detail.contactPhone = order.getContactPhone();
        detail.originalOrderNo = order.getOrderNo();
        detail.originalPaidAmount = order.getPayMoney();
        boolean needName = StringUtils.isBlank(detail.contactName);
        boolean needPhone = StringUtils.isBlank(detail.contactPhone)
                || detail.contactPhone.contains("*") || detail.contactPhone.contains("＊");
        if (!needName && !needPhone) return;

        AppUserAddress address = null;
        if (retail.enrich(order)) {
            address = order.getAddressInfo(); // Prefer the checkout snapshot to a mutable saved address.
        } else if (order.getAddressId() != null && order.getAddressId() > 0) {
            address = addresses.selectAppUserAddressByAddressId(order.getAddressId());
        }
        if (address != null && order.getUserId().equals(address.getUserId())) {
            if (needName) detail.contactName = address.getLinkPerson();
            if (needPhone) detail.contactPhone = address.getLinkMobile();
        }
    }

    @JsonInclude(JsonInclude.Include.NON_NULL)
    public static final class Detail {
        @JsonUnwrapped
        private final AppGoodsOrderAfter application;
        private String contactName;
        private String contactPhone;
        private String originalOrderNo;
        private BigDecimal originalPaidAmount;
        private List<String> proofImages;

        Detail(AppGoodsOrderAfter application) { this.application = application; }

        public String getContactName() { return contactName; }
        public String getContactPhone() { return contactPhone; }
        public String getOriginalOrderNo() { return originalOrderNo; }
        public BigDecimal getOriginalPaidAmount() { return originalPaidAmount; }
        @JsonInclude(JsonInclude.Include.NON_EMPTY)
        public List<String> getProofImages() { return proofImages; }
    }
}
