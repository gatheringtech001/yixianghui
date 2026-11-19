package com.ruoyi.web.controller.app;

import com.ruoyi.common.exception.ServiceException;
import com.ruoyi.system.domain.AppGoods;
import com.ruoyi.system.domain.AppGoodsRelated;
import java.util.Arrays;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class EducationCopyPolicyTest
{
    private AppGoods goods(String type, String main, String description, AppGoodsRelated... sections)
    {
        AppGoods goods = new AppGoods();
        goods.setGoodsType(type);
        goods.setContent(main);
        goods.setDescription(description);
        goods.setFeatures(Arrays.asList(sections));
        return goods;
    }

    private AppGoodsRelated section(String id, String copy)
    {
        AppGoodsRelated section = new AppGoodsRelated();
        section.setSectionId(id);
        section.setContent(copy);
        return section;
    }

    @Test void cleanCourseAndEnrollmentLogisticsAreAllowed()
    {
        assertDoesNotThrow(() -> EducationCopyPolicy.validate(goods("education", "<p>补充介绍</p>", "适合初学者",
                section("signup_info", "<p>线下报名：共江路660号。</p><p>咨询工作日9:00-17:00。</p>"))));
    }

    @Test void blocksDuplicatedCourseHeadingOnCreateAndUpdateBeforeAnyServiceWrite()
    {
        String main = "<h2>课程内容</h2><p>肌肉训练</p>";
        AppGoods draft = goods("education", main, "适合初学者", section("course_content", "<p>肌肉训练</p>"));
        AppGoodsController controller = new AppGoodsController();
        assertTrue(assertThrows(ServiceException.class, () -> controller.add(draft)).getMessage().contains("与「课程内容」重复"));
        assertTrue(assertThrows(ServiceException.class, () -> controller.edit(draft)).getMessage().contains("与「课程内容」重复"));
        assertEquals(main, draft.getContent());
    }

    @Test void blocksCopiedTimeVenueAndCapacityButLeavesOtherGoodsAlone()
    {
        String description = "周一/周四上午9: 15-10: 15；共江路700号；满20人开班";
        AppGoods draft = goods("education", null, description);
        String error = assertThrows(ServiceException.class, () -> EducationCopyPolicy.validate(draft)).getMessage();
        assertTrue(error.contains("上课时间") && error.contains("授课地点") && error.contains("开班人数"));
        draft.setGoodsType("hotel");
        assertDoesNotThrow(() -> EducationCopyPolicy.validate(draft));
    }

    @Test void blocksDuplicateTabsAndVerbatimCopyWithoutHeadings()
    {
        AppGoodsRelated section = section("course_content", "<p>通过低负重的肌肉训练学习力量、平衡与身体姿态练习。</p>");
        AppGoods draft = goods("education", section.getContent(), "", section, section);
        String error = assertThrows(ServiceException.class, () -> EducationCopyPolicy.validate(draft)).getMessage();
        assertTrue(error.contains("重复栏目") && error.contains("与「课程内容」重复"));
    }
}
