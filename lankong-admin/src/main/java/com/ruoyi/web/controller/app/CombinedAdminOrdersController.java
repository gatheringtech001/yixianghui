package com.ruoyi.web.controller.app;

import com.github.pagehelper.PageHelper;
import com.ruoyi.common.annotation.Log;
import com.ruoyi.common.core.controller.BaseController;
import com.ruoyi.common.core.page.TableDataInfo;
import com.ruoyi.common.enums.BusinessType;
import com.ruoyi.common.utils.poi.ExcelUtil;
import com.ruoyi.framework.web.service.PermissionService;
import com.ruoyi.system.domain.AdminOrderListRow;
import com.ruoyi.system.domain.AppGoodsOrder;
import com.ruoyi.system.mapper.AppGoodsOrderMapper;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;
import javax.servlet.http.HttpServletResponse;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.WebDataBinder;
import org.springframework.web.bind.annotation.*;

/** Native admin read model only. Writes and source-specific details stay on their original APIs. */
@RestController
@RequestMapping("/system/app_goods_order/combined")
public class CombinedAdminOrdersController extends BaseController {
    private static final String READ_ACCESS =
            "@ss.hasPermi('system:app_goods_order:list') and @ss.hasPermi('system:app_activity_order:list')";

    private final AppGoodsOrderMapper orders;
    private final AdminMiniProgramNicknames nicknames;
    private final GoodsOrderExport export;
    private final PermissionService permissions;

    public CombinedAdminOrdersController(AppGoodsOrderMapper orders, AdminMiniProgramNicknames nicknames,
                                         GoodsOrderExport export, PermissionService permissions) {
        this.orders = orders;
        this.nicknames = nicknames;
        this.export = export;
        this.permissions = permissions;
    }

    @InitBinder("filter")
    public void bindFilters(WebDataBinder binder) {
        binder.setAllowedFields("deptId", "categoryId", "goodsName", "orderNo", "payStatus", "status",
                "isComment", "isApplyCancel", "isCash", "params[createdFrom]", "params[createdThrough]");
    }

    @PreAuthorize(READ_ACCESS)
    @GetMapping("/list")
    public TableDataInfo list(@ModelAttribute("filter") AppGoodsOrder filter,
                              @RequestParam(defaultValue = "false") boolean activityOnly,
                              @RequestParam(defaultValue = "1") int pageNum,
                              @RequestParam(defaultValue = "10") int pageSize) {
        filter.getParams().put("activityOnly", activityOnly);
        List<AdminOrderListRow> rows;
        PageHelper.startPage(Math.max(pageNum, 1), Math.max(1, Math.min(pageSize, 100)));
        try { rows = orders.selectCombinedAdminOrderList(filter); }
        finally { PageHelper.clearPage(); }
        TableDataInfo table = getDataTable(rows);
        table.setRows(nicknames.rows(rows, AppGoodsOrder::getUserId));
        return table;
    }

    @PreAuthorize(READ_ACCESS)
    @Log(title = "统一订单", businessType = BusinessType.EXPORT)
    @PostMapping("/export")
    public void full(HttpServletResponse response, @ModelAttribute("filter") AppGoodsOrder filter,
                     @RequestParam(defaultValue = "false") boolean activityOnly) {
        List<AdminOrderListRow> rows = exportOrders(filter, activityOnly);
        GoodsOrderExport.fullWorkbook().exportExcel(response, export.fullRows(rows), "订单数据");
    }

    @PreAuthorize(READ_ACCESS)
    @Log(title = "统一报名名单", businessType = BusinessType.EXPORT)
    @PostMapping("/roster")
    public void roster(HttpServletResponse response, @ModelAttribute("filter") AppGoodsOrder filter,
                       @RequestParam(defaultValue = "false") boolean activityOnly) {
        List<AdminOrderListRow> orders = exportOrders(filter, activityOnly);
        Function<AppGoodsOrder, GoodsOrderExport.Contact> contacts = export.contactsBySource(orders);
        List<GoodsOrderExport.RosterRow> rows = new ArrayList<>(orders.size());
        for (AdminOrderListRow order : orders) {
            rows.add(AppOrderRosterExportController.goodsRow(order, contacts.apply(order)));
        }
        ExcelUtil<GoodsOrderExport.RosterRow> workbook = new ExcelUtil<>(GoodsOrderExport.RosterRow.class);
        workbook.hideColumn("name");
        workbook.exportExcel(response, rows, "报名名单");
    }

    private List<AdminOrderListRow> exportOrders(AppGoodsOrder filter, boolean activityOnly) {
        if (!permissions.hasPermi("system:app_activity_order:export")
                || (!activityOnly && !permissions.hasPermi("system:app_goods_order:export"))) {
            throw new AccessDeniedException("无权导出所选订单");
        }
        filter.getParams().put("activityOnly", activityOnly);
        List<AdminOrderListRow> rows;
        PageHelper.startPage(1, AppOrderRosterExportController.LIMIT + 1, false);
        try { rows = orders.selectCombinedAdminOrderList(filter); }
        finally { PageHelper.clearPage(); }
        AppOrderRosterExportController.checkLimit(rows.size());
        return rows;
    }
}
