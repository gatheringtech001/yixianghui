package com.ruoyi.system.service.impl;

import com.ruoyi.common.exception.ServiceException;
import com.ruoyi.system.domain.AppCard;
import com.ruoyi.system.mapper.AppCardMapper;
import java.util.Collections;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.test.util.ReflectionTestUtils;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class AppCardCopyTest {
    private final AppCardMapper mapper = mock(AppCardMapper.class);
    private final AppCardServiceImpl service = new AppCardServiceImpl();

    AppCardCopyTest() {
        ReflectionTestUtils.setField(service, "appCardMapper", mapper);
    }

    @Test void refusesBlankAndExistingCardKeysOnCreate() {
        AppCard copy = new AppCard();
        copy.setCardKey("  ");
        assertThrows(ServiceException.class, () -> service.insertAppCard(copy));

        copy.setCardKey(" vip1 ");
        when(mapper.selectAppCardList(argThat(candidate -> "vip1".equals(candidate.getCardKey()))))
                .thenReturn(Collections.singletonList(new AppCard()));
        assertThrows(ServiceException.class, () -> service.insertAppCard(copy));
        verify(mapper, never()).insertAppCard(any());
    }

    @Test void acceptsNewKeyAndPreservesSelectedStatusAndImage() {
        AppCard copy = new AppCard();
        copy.setCardId(7L);
        copy.setCardKey(" vip-test ");
        copy.setStatus("1");
        copy.setCardImage("/profile/shared.jpg");
        when(mapper.insertAppCard(any())).thenReturn(1);
        assertEquals(1, service.insertAppCard(copy));

        ArgumentCaptor<AppCard> inserted = ArgumentCaptor.forClass(AppCard.class);
        verify(mapper).insertAppCard(inserted.capture());
        assertEquals("vip-test", inserted.getValue().getCardKey());
        assertEquals("1", inserted.getValue().getStatus());
        assertEquals("/profile/shared.jpg", inserted.getValue().getCardImage());
        assertNull(inserted.getValue().getCardId());
        verify(mapper, never()).updateAppCard(any());
    }
}
