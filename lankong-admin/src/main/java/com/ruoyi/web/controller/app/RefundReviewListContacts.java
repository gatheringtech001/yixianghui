package com.ruoyi.web.controller.app;

import com.alibaba.fastjson2.JSON;
import com.alibaba.fastjson2.JSONException;
import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonUnwrapped;
import com.ruoyi.common.utils.StringUtils;
import com.ruoyi.system.domain.AppGoodsOrderAfter;
import com.ruoyi.system.domain.AppUserAddress;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Component;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/** Batch-load only the contact fields for the authorized admin list page. */
@Component
public class RefundReviewListContacts {
    private static final int BATCH_SIZE = 250;
    private static final String QUERY =
            "select r.after_id, r.user_id, r.order_id, r.business_type, u.nick_name, u.phonenumber, "
            + "g.contact_name, g.contact_phone, a.sign_name, a.sign_mobile, d.link_person, d.link_mobile, s.address_snapshot "
            + "from app_goods_order_after r "
            + "left join sys_user u on u.user_id = r.user_id and u.del_flag = '0' "
            + "left join app_goods_order g on (r.business_type = '2' or r.business_type is null) "
            + "and g.order_id = r.order_id and g.user_id = r.user_id and r.order_id > 0 "
            + "left join app_activity_order a on r.business_type = '3' "
            + "and a.order_id = r.order_id and a.user_id = r.user_id and r.order_id > 0 "
            + "left join app_user_address d on d.address_id = g.address_id and d.user_id = g.user_id and g.address_id > 0 "
            + "left join app_supplier_order s on s.order_id = g.order_id and s.user_id = g.user_id "
            + "where r.after_id in (:ids) and r.user_id > 0";

    private final NamedParameterJdbcTemplate jdbc;

    public RefundReviewListContacts(JdbcTemplate jdbc) {
        this.jdbc = new NamedParameterJdbcTemplate(jdbc);
    }

    List<Row> rows(List<AppGoodsOrderAfter> applications) {
        Map<Long, AppGoodsOrderAfter> currentPage = new LinkedHashMap<>();
        for (AppGoodsOrderAfter application : applications) {
            Long id = application.getAfterId();
            if (id != null && id > 0) currentPage.put(id, application);
        }
        List<Long> ids = new ArrayList<>(currentPage.keySet());
        Map<Long, Contact> contacts = new HashMap<>();
        for (int i = 0; i < ids.size(); i += BATCH_SIZE) {
            List<Long> batch = ids.subList(i, Math.min(i + BATCH_SIZE, ids.size()));
            jdbc.query(QUERY, Collections.singletonMap("ids", batch), (ResultSet rs) -> {
                long id = rs.getLong("after_id");
                AppGoodsOrderAfter row = currentPage.get(id);
                // Do not mix contacts into an older row if its application linkage changed mid-request.
                if (row != null && Objects.equals(row.getUserId(), rs.getObject("user_id", Long.class))
                        && Objects.equals(row.getOrderId(), rs.getObject("order_id", Long.class))
                        && Objects.equals(row.getBusinessType(), rs.getString("business_type"))) {
                    contacts.put(id, readContact(rs));
                }
            });
        }
        List<Row> result = new ArrayList<>(applications.size());
        for (AppGoodsOrderAfter application : applications) {
            result.add(new Row(application, contacts.getOrDefault(application.getAfterId(), Contact.EMPTY)));
        }
        return result;
    }

    private static Contact readContact(ResultSet rs) throws SQLException {
        String name = nonBlank(rs.getString("sign_name"), rs.getString("contact_name"));
        String phone = nonBlank(rs.getString("sign_mobile"), rs.getString("contact_phone"));
        boolean needName = StringUtils.isBlank(name);
        boolean needPhone = StringUtils.isBlank(phone) || phone.contains("*") || phone.contains("＊");
        if (needName || needPhone) {
            String snapshot = rs.getString("address_snapshot");
            if (snapshot == null) {
                if (needName) name = rs.getString("link_person");
                if (needPhone) phone = rs.getString("link_mobile");
            } else {
                AppUserAddress address = readSnapshot(snapshot);
                if (address != null && Long.valueOf(rs.getLong("user_id")).equals(address.getUserId())) {
                    if (needName) name = address.getLinkPerson();
                    if (needPhone) phone = address.getLinkMobile();
                }
            }
        }
        return new Contact(AdminMiniProgramNicknames.recordedNickname(rs.getString("nick_name")),
                name, rs.getString("phonenumber"), phone);
    }

    private static String nonBlank(String preferred, String alternate) {
        return StringUtils.isBlank(preferred) ? alternate : preferred;
    }

    private static AppUserAddress readSnapshot(String snapshot) {
        try {
            return JSON.parseObject(snapshot, AppUserAddress.class);
        } catch (JSONException ignored) {
            // A malformed legacy snapshot must not hide the rest of the review queue.
            return null;
        }
    }

    public static final class Row {
        @JsonUnwrapped
        private final AppGoodsOrderAfter application;
        private final Contact contact;

        private Row(AppGoodsOrderAfter application, Contact contact) {
            this.application = application;
            this.contact = contact;
        }

        public Contact getContact() { return contact; }
    }

    @JsonInclude(JsonInclude.Include.NON_EMPTY)
    public static final class Contact {
        private static final Contact EMPTY = new Contact(null, null, null, null);
        private final String miniProgramNickname;
        private final String contactName;
        private final String buyerPhone;
        private final String contactPhone;

        private Contact(String miniProgramNickname, String contactName, String buyerPhone, String contactPhone) {
            this.miniProgramNickname = miniProgramNickname;
            this.contactName = contactName;
            this.buyerPhone = buyerPhone;
            this.contactPhone = contactPhone;
        }

        public String getMiniProgramNickname() { return miniProgramNickname; }
        public String getContactName() { return contactName; }
        public String getBuyerPhone() { return buyerPhone; }
        public String getContactPhone() { return contactPhone; }
    }
}
