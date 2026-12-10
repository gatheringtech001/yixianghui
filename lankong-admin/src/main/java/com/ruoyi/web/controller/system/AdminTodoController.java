package com.ruoyi.web.controller.system;

import com.ruoyi.common.core.domain.AjaxResult;
import com.ruoyi.common.utils.SecurityUtils;
import com.ruoyi.framework.web.service.PermissionService;
import com.ruoyi.web.service.AdminTodoService;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/system/admin-todos")
@PreAuthorize("isAuthenticated()")
public class AdminTodoController {
    private final AdminTodoService todos;
    private final PermissionService permissions;

    public AdminTodoController(AdminTodoService todos, PermissionService permissions) {
        this.todos = todos;
        this.permissions = permissions;
    }

    @GetMapping
    public AjaxResult list(@RequestParam(defaultValue = "all") String scope,
                           @RequestParam(defaultValue = "1") int page) {
        if (!"all".equals(scope) && !"payment".equals(scope) && !"afterSale".equals(scope) && !"approval".equals(scope)) {
            return AjaxResult.error("待办分类无效");
        }
        return AjaxResult.success(todos.snapshot(SecurityUtils.getUserId(), permissions::hasPermi, scope, page));
    }

    @PutMapping("/seen/all")
    public AjaxResult markAllSeen() {
        todos.markAllSeen(SecurityUtils.getUserId(), permissions::hasPermi);
        return AjaxResult.success();
    }

    @PutMapping("/seen/{kind}/{id}")
    public AjaxResult markSeen(@PathVariable String kind, @PathVariable long id) {
        todos.markSeen(SecurityUtils.getUserId(), permissions::hasPermi, kind, id);
        return AjaxResult.success();
    }
}
