package com.ruoyi.system.service.impl;

import com.ruoyi.common.exception.ServiceException;
import com.ruoyi.system.domain.AppGoodsEducationExt;
import com.ruoyi.system.mapper.AppGoodsEducationExtMapper;
import com.ruoyi.system.mapper.AppGoodsMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.*;

class EducationSignupChangeTest {
    private static final long GOODS_ID = 19L;
    private final AppGoodsMapper goodsMapper = mock(AppGoodsMapper.class);
    private final AppGoodsEducationExtMapper extMapper = mock(AppGoodsEducationExtMapper.class);
    private final AppGoodsServiceImpl service = new AppGoodsServiceImpl();

    @BeforeEach void wireMappers() {
        ReflectionTestUtils.setField(service, "appGoodsMapper", goodsMapper);
        ReflectionTestUtils.setField(service, "appGoodsEducationExtMapper", extMapper);
        when(goodsMapper.selectEducationGoodsIdForUpdate(GOODS_ID)).thenReturn(GOODS_ID);
    }

    @Test void repeatedEndMustNotBeRecordedAsAChange() {
        AppGoodsEducationExt ext = new AppGoodsEducationExt();
        ext.setSignupClosed(true);
        when(extMapper.selectAppGoodsEducationExtByGoodsId(GOODS_ID)).thenReturn(ext);

        assertThrows(ServiceException.class, () -> service.changeEducationSignup(GOODS_ID, true));
        verify(extMapper, never()).changeUndatedCourseSignup(GOODS_ID, true);
    }

    @Test void reopeningBeforeTheSignupStartReportsTheActualPhase() {
        AppGoodsEducationExt closed = new AppGoodsEducationExt();
        closed.setSignupClosed(true);
        AppGoodsEducationExt reopened = new AppGoodsEducationExt();
        reopened.setSignupClosed(false);
        reopened.setSignupStart("9999-01-01");
        when(extMapper.selectAppGoodsEducationExtByGoodsId(GOODS_ID)).thenReturn(closed, reopened);

        assertEquals("not_start", service.changeEducationSignup(GOODS_ID, false));
        verify(extMapper).changeUndatedCourseSignup(GOODS_ID, false);
    }

    @Test void aLegacyCourseWithoutExtensionCanBeEnded() {
        AppGoodsEducationExt saved = new AppGoodsEducationExt();
        saved.setSignupClosed(true);
        when(extMapper.selectAppGoodsEducationExtByGoodsId(GOODS_ID)).thenReturn(null, saved);

        assertEquals("closed", service.changeEducationSignup(GOODS_ID, true));
        verify(extMapper).changeUndatedCourseSignup(GOODS_ID, true);
    }
}
