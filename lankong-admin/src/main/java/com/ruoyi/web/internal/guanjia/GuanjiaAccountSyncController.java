package com.ruoyi.web.internal.guanjia;

import java.util.Map;
import javax.servlet.http.HttpServletResponse;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import com.ruoyi.common.core.domain.AjaxResult;

/**
 * 聚英管家 ↔ 逸享荟老后台内部账号同步控制器（由 GuanjiaSyncHmacFilter 强制 HMAC 鉴权）
 */
@RestController
@RequestMapping("/internal/guanjia-sync")
public class GuanjiaAccountSyncController
{
    @Autowired
    private GuanjiaAccountSyncService syncService;

    @GetMapping("/health")
    public AjaxResult health(HttpServletResponse response)
    {
        response.setHeader("Cache-Control", "no-store");
        AjaxResult res = AjaxResult.success();
        res.putAll(syncService.health());
        return res;
    }

    @PostMapping("/members/upsert")
    public AjaxResult upsert(@RequestBody Map<String, Object> body, HttpServletResponse response)
    {
        response.setHeader("Cache-Control", "no-store");
        AjaxResult res = AjaxResult.success();
        res.putAll(syncService.upsertMember(body));
        return res;
    }

    @PostMapping("/members/unbind-wechat")
    public AjaxResult unbindWechat(@RequestBody Map<String, Object> body, HttpServletResponse response)
    {
        response.setHeader("Cache-Control", "no-store");
        AjaxResult res = AjaxResult.success();
        res.putAll(syncService.unbindWechat(body));
        return res;
    }

    @GetMapping("/members/{guanjiaAccountId}")
    public AjaxResult memberStatus(@PathVariable("guanjiaAccountId") String guanjiaAccountId,
            HttpServletResponse response)
    {
        response.setHeader("Cache-Control", "no-store");
        AjaxResult res = AjaxResult.success();
        res.putAll(syncService.getMemberStatus(guanjiaAccountId));
        return res;
    }

    @ExceptionHandler(GuanjiaSyncApiException.class)
    public ResponseEntity<AjaxResult> handleSyncException(GuanjiaSyncApiException e)
    {
        return ResponseEntity.status(e.getHttpStatus())
                .body(AjaxResult.error(e.getHttpStatus(), e.getMessage()));
    }
}
