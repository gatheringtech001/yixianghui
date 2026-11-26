package com.ruoyi.web.controller.app;

import com.ruoyi.common.constant.HttpStatus;
import com.ruoyi.common.core.domain.AjaxResult;
import com.ruoyi.system.domain.AppGoods;
import com.ruoyi.system.domain.AppGoodsRelated;
import com.ruoyi.system.service.IAppGoodsService;
import java.lang.reflect.Field;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;

class AppGoodsCourseSaveTest
{
    @Test void createsAndUpdatesCoursesWithRepeatedCopyWithoutRewritingIt() throws ReflectiveOperationException
    {
        String copy = "<h2>课程内容</h2><p>上课时间：周一9:15；本课程仅用于验证重复文案的保存。</p>";
        AppGoods draft = new AppGoods();
        draft.setGoodsType("education");
        draft.setContent(copy);
        draft.setDescription("上课时间：周一9:15");
        AppGoodsRelated section = new AppGoodsRelated();
        section.setSectionId("course_content");
        section.setSectionName("课程内容");
        section.setContent(copy);
        draft.setFeatures(Collections.singletonList(section));

        List<String> operations = new ArrayList<>();
        IAppGoodsService service = (IAppGoodsService) Proxy.newProxyInstance(
            IAppGoodsService.class.getClassLoader(), new Class<?>[] { IAppGoodsService.class }, (proxy, method, args) -> {
                operations.add(method.getName());
                assertSame(draft, args[0]);
                assertEquals(copy, draft.getContent());
                assertEquals("上课时间：周一9:15", draft.getDescription());
                assertEquals(copy, draft.getFeatures().get(0).getContent());
                return 1;
            });
        AppGoodsController controller = new AppGoodsController();
        Field field = AppGoodsController.class.getDeclaredField("appGoodsService");
        field.setAccessible(true);
        field.set(controller, service);

        assertEquals(HttpStatus.SUCCESS, controller.add(draft).get(AjaxResult.CODE_TAG));
        draft.setGoodsId(7L);
        assertEquals(HttpStatus.SUCCESS, controller.edit(draft).get(AjaxResult.CODE_TAG));
        assertEquals(Arrays.asList("insertAppGoods", "updateAppGoods"), operations);
    }
}
