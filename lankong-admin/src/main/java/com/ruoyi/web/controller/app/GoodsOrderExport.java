package com.ruoyi.web.controller.app;

import com.ruoyi.common.annotation.Excel;
import com.ruoyi.common.utils.poi.ExcelUtil;
import com.ruoyi.system.domain.AdminOrderListRow;
import com.ruoyi.system.domain.AppGoodsOrder;
import com.ruoyi.system.domain.AppUserAddress;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.beans.BeanUtils;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Component;

/** Enriches only the goods rows already selected for an authorized export. */
@Component
class GoodsOrderExport {
    private static final int BATCH_SIZE = 500;
    private static final String CONTACTS_SQL =
            "select o.order_id, u.nick_name, u.phonenumber, "
            + "case when s.order_id is null then a.link_person else "
            + "nullif(json_unquote(json_extract(if(json_valid(s.address_snapshot), s.address_snapshot, null), '$.linkPerson')), 'null') end as address_name, "
            + "case when s.order_id is null then a.link_mobile else "
            + "nullif(json_unquote(json_extract(if(json_valid(s.address_snapshot), s.address_snapshot, null), '$.linkMobile')), 'null') end as address_phone "
            + "from app_goods_order o "
            + "left join sys_user u on u.user_id = o.user_id and u.del_flag = '0' "
            + "left join app_user_address a on a.address_id = o.address_id and a.user_id = o.user_id "
            + "left join app_supplier_order s on s.order_id = o.order_id and s.user_id = o.user_id "
            + "where o.order_id in (:orderIds)";

    private static final String ACTIVITY_CONTACTS_SQL =
            "select o.order_id, u.nick_name, u.phonenumber, null as address_name, null as address_phone "
            + "from app_activity_order o "
            + "left join sys_user u on u.user_id = o.user_id and u.del_flag = '0' "
            + "where o.order_id in (:orderIds)";

    private final NamedParameterJdbcTemplate jdbc;

    GoodsOrderExport(JdbcTemplate jdbc) {
        this.jdbc = new NamedParameterJdbcTemplate(jdbc);
    }

    Map<Long, Contact> contacts(List<AppGoodsOrder> orders) {
        return contacts(orders, CONTACTS_SQL);
    }

    private Map<Long, Contact> contacts(List<? extends AppGoodsOrder> orders, String sql) {
        List<Long> ids = orders.stream().map(AppGoodsOrder::getOrderId)
                .filter(Objects::nonNull).filter(id -> id > 0).distinct().collect(Collectors.toList());
        Map<Long, Contact> result = new HashMap<>();
        for (int i = 0; i < ids.size(); i += BATCH_SIZE) {
            List<Long> batch = ids.subList(i, Math.min(i + BATCH_SIZE, ids.size()));
            jdbc.query(sql, Collections.singletonMap("orderIds", batch), rs -> {
                result.put(rs.getLong("order_id"), new Contact(
                        AdminMiniProgramNicknames.recordedNickname(rs.getString("nick_name")),
                        rs.getString("phonenumber"), rs.getString("address_name"), rs.getString("address_phone")));
            });
        }
        return result;
    }

    static boolean isActivity(AppGoodsOrder order) {
        return order instanceof AdminOrderListRow && "activity".equals(((AdminOrderListRow) order).getOrderSource());
    }

    Function<AppGoodsOrder, Contact> contactsBySource(List<? extends AppGoodsOrder> orders) {
        List<AppGoodsOrder> goods = new ArrayList<>();
        List<AppGoodsOrder> activities = new ArrayList<>();
        for (AppGoodsOrder order : orders) {
            (isActivity(order) ? activities : goods).add(order);
        }
        Map<Long, Contact> goodsContacts = contacts(goods);
        Map<Long, Contact> activityContacts = contacts(activities, ACTIVITY_CONTACTS_SQL);
        return order -> (isActivity(order) ? activityContacts : goodsContacts).get(order.getOrderId());
    }

    List<FullRow> fullRows(List<? extends AppGoodsOrder> orders) {
        Function<AppGoodsOrder, Contact> contacts = contactsBySource(orders);
        List<FullRow> rows = new ArrayList<>(orders.size());
        for (AppGoodsOrder order : orders) {
            Contact contact = Contact.forOrder(order, contacts.apply(order));
            FullRow row = new FullRow();
            BeanUtils.copyProperties(order, row);
            row.item = item(order);
            row.source = isActivity(order) ? "聚会活动" : "商品订单";
            row.nickname = contact.nickname;
            row.orderContact = contact.name;
            row.orderPhone = contact.phone;
            row.buyerPhone = contact.buyerPhone;
            row.createdAt = order.getCreateTime();
            row.paidAt = order.getPayTime();
            row.orderRemark = order.getRemark();
            row.payment = AppOrderRosterExportController.payment(order.getPayStatus());
            row.orderStatus = orderStatus(order.getStatus());
            rows.add(row);
        }
        return rows;
    }

    static ExcelUtil<FullRow> fullWorkbook() {
        ExcelUtil<FullRow> util = new ExcelUtil<>(FullRow.class);
        util.hideColumn("contactName", "contactPhone", "payTime", "payStatus", "status");
        return util;
    }

    static String item(AppGoodsOrder order) {
        String title = first(order.getGoodsName(), order.getTravelBaseName());
        return title != null ? title : "商品 #" + order.getGoodsId();
    }

    static String orderStatus(String code) {
        if ("0".equals(code)) return "待支付";
        if ("1".equals(code)) return "已支付";
        if ("2".equals(code)) return "已取消";
        if ("3".equals(code)) return "退款中";
        if ("4".equals(code)) return "退款成功";
        return code == null || code.isEmpty() ? "未记录" : code;
    }

    private static String text(String value) {
        return value == null || value.trim().isEmpty() ? null : value.trim();
    }

    private static String first(String a, String b) {
        return text(a) == null ? text(b) : text(a);
    }

    private static String fullPhone(String value) {
        return value == null || value.indexOf('*') >= 0 || value.indexOf('＊') >= 0 ? null : text(value);
    }

    static final class Contact {
        final String nickname;
        final String buyerPhone;
        final String name;
        final String phone;

        Contact(String nickname, String buyerPhone, String name, String phone) {
            this.nickname = nickname;
            this.buyerPhone = fullPhone(buyerPhone);
            this.name = text(name);
            this.phone = fullPhone(phone);
        }

        static Contact forOrder(AppGoodsOrder order, Contact linked) {
            AppUserAddress address = order.getAddressInfo();
            String name = linked != null ? linked.name : address == null ? null : address.getLinkPerson();
            String phone = linked != null ? linked.phone : address == null ? null : address.getLinkMobile();
            return new Contact(linked == null ? null : linked.nickname, linked == null ? null : linked.buyerPhone,
                    first(order.getContactName(), name), first(fullPhone(order.getContactPhone()), phone));
        }
    }

    public static class FullRow extends AppGoodsOrder {
        @Excel(name = "商品名称", width = 40, sort = 1) public String item;
        @Excel(name = "业务来源", width = 18, sort = 6) public String source;
        @Excel(name = "小程序昵称", width = 24, sort = 2) public String nickname;
        @Excel(name = "联系人姓名", width = 22, sort = 3) public String orderContact;
        @Excel(name = "联系人电话", width = 22, sort = 4) public String orderPhone;
        @Excel(name = "账号手机号", width = 22, sort = 5) public String buyerPhone;
        @Excel(name = "下单时间", width = 24, dateFormat = "yyyy-MM-dd HH:mm:ss") public Date createdAt;
        @Excel(name = "支付时间", width = 24, dateFormat = "yyyy-MM-dd HH:mm:ss") public Date paidAt;
        @Excel(name = "是否已支付") public String payment;
        @Excel(name = "订单状态") public String orderStatus;
        @Excel(name = "备注", width = 36) public String orderRemark;
    }

    public static class RosterRow extends AppOrderRosterExportController.RosterRow {
        @Excel(name = "小程序昵称", width = 24, sort = 3) public String nickname;
        @Excel(name = "订单联系人", width = 22, sort = 4) public String orderContact;
        @Excel(name = "账号手机号", width = 22, sort = 6) public String buyerPhone;
        @Excel(name = "订单状态") public String orderStatus;
        @Excel(name = "备注", width = 36) public String orderRemark;
    }
}
