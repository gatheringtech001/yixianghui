package com.ruoyi.web.controller.app;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonUnwrapped;
import com.ruoyi.common.core.domain.entity.SysUser;
import com.ruoyi.system.domain.AppGoodsOrder;
import com.ruoyi.system.mapper.SysUserMapper;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.regex.Pattern;
import org.springframework.stereotype.Component;

/** Adds the saved nickname to admin read responses without changing the shared order/customer models. */
@Component
public class AdminMiniProgramNicknames
{
    // Trim full-width and non-breaking spaces as well as ordinary whitespace.
    private static final Pattern EDGE_WHITESPACE = Pattern.compile("^[\\s\\p{Z}\\uFEFF]+|[\\s\\p{Z}\\uFEFF]+$");
    private static final Pattern GENERATED_NICKNAME = Pattern.compile("用户[0-9]{4}");

    private final SysUserMapper users;

    public AdminMiniProgramNicknames(SysUserMapper users)
    {
        this.users = users;
    }

    <T> List<Row<T>> rows(List<T> records, Function<T, Long> linkedUserId)
    {
        Set<Long> ids = new LinkedHashSet<>();
        for (T record : records)
        {
            Long id = linkedUserId.apply(record);
            if (id != null && id > 0)
            {
                ids.add(id);
            }
        }

        Map<Long, String> nicknames = new HashMap<>();
        if (!ids.isEmpty())
        {
            for (SysUser profile : users.selectNicknamesByUserIds(ids))
            {
                nicknames.put(profile.getUserId(), recordedNickname(profile.getNickName()));
            }
        }

        List<Row<T>> result = new ArrayList<>(records.size());
        for (T record : records)
        {
            result.add(new Row<>(record, nicknames.get(linkedUserId.apply(record))));
        }
        return result;
    }

    <T> Row<T> detail(T record, Function<T, Long> linkedUserId)
    {
        return record == null ? null : rows(Collections.singletonList(record), linkedUserId).get(0);
    }

    Row<AppGoodsOrder> goodsOrderDetail(AppGoodsOrder order)
    {
        return detailWithAccount(order, AppGoodsOrder::getUserId);
    }

    <T> Row<T> detailWithAccount(T order, Function<T, Long> linkedUserId)
    {
        if (order == null)
        {
            return null;
        }
        Long id = linkedUserId.apply(order);
        SysUser account = id != null && id > 0 ? users.selectUserById(id) : null;
        if (account == null || !"0".equals(account.getDelFlag()))
        {
            return new Row<>(order, null);
        }
        return new Row<>(order, recordedNickname(account.getNickName()), account.getPhonenumber());
    }

    static String recordedNickname(String saved)
    {
        if (saved == null)
        {
            return null;
        }
        String nickname = EDGE_WHITESPACE.matcher(saved).replaceAll("");
        return nickname.isEmpty() || "微信小程序用户".equals(nickname) || "微信用户".equals(nickname)
                || GENERATED_NICKNAME.matcher(nickname).matches() ? null : nickname;
    }

    public static final class Row<T>
    {
        @JsonUnwrapped
        private final T record;
        private final String miniProgramNickname;
        private final String buyerPhone;

        Row(T record, String miniProgramNickname)
        {
            this(record, miniProgramNickname, null);
        }

        Row(T record, String miniProgramNickname, String buyerPhone)
        {
            this.record = record;
            this.miniProgramNickname = miniProgramNickname;
            this.buyerPhone = buyerPhone;
        }

        @JsonInclude(JsonInclude.Include.NON_EMPTY)
        public String getBuyerPhone()
        {
            return buyerPhone;
        }

        public String getMiniProgramNickname()
        {
            return miniProgramNickname;
        }
    }
}
