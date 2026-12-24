package com.lxq.cloud.module.im.service;

import com.lxq.cloud.module.im.dto.ImTitleGrantRequest;
import com.lxq.cloud.module.im.dto.ImTitleSaveRequest;
import com.lxq.cloud.module.im.event.ImAppearanceChangedEvent;
import com.lxq.cloud.module.im.mapper.ImTitleMapper;
import com.lxq.cloud.module.im.mapper.ImUserMapper;
import com.lxq.cloud.module.im.vo.ImTitleVO;
import com.lxq.cloud.module.im.vo.ImUserVO;
import com.lxq.common.core.exception.ServiceException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.dao.DuplicateKeyException;

import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class ImTitleServiceTest
{
    @Mock
    private ImTitleMapper titleMapper;

    @Mock
    private ImUserMapper userMapper;

    @Mock
    private ApplicationEventPublisher eventPublisher;

    @InjectMocks
    private ImTitleService service;

    @Test
    void rejectsCodeAlreadyUsedBySoftDeletedTitle()
    {
        when(titleMapper.insertTitle(any())).thenThrow(new DuplicateKeyException("title_code"));

        ServiceException error = assertThrows(ServiceException.class, () -> service.createTitle(titleRequest()));

        assertThat(error.getCode()).isEqualTo(400);
        verifyNoInteractions(eventPublisher);
    }

    @Test
    void rejectsChangingStableCode()
    {
        ServiceException error = assertThrows(ServiceException.class,
                () -> service.updateTitle("founder", titleRequest()));

        assertThat(error.getCode()).isEqualTo(400);
        verifyNoInteractions(titleMapper);
    }

    @Test
    void rejectsWholeGrantBatchWhenOneTitleIsUnavailable()
    {
        when(userMapper.selectAvailableUserById(2L)).thenReturn(new ImUserVO());
        when(titleMapper.selectEnabledCodesForUpdate(Set.of("core", "helper"))).thenReturn(List.of("core"));

        ServiceException error = assertThrows(ServiceException.class,
                () -> service.grantTitles(2L, 1L, grantRequest("core", "helper")));

        assertThat(error.getCode()).isEqualTo(400);
        verify(titleMapper, never()).insertGrants(anyLong(), any(), anyLong());
        verifyNoInteractions(eventPublisher);
    }

    @Test
    void grantsEachSelectedCodeOnceAndUsesAuthenticatedActor()
    {
        when(userMapper.selectAvailableUserById(2L)).thenReturn(new ImUserVO());
        when(titleMapper.selectEnabledCodesForUpdate(Set.of("core", "helper")))
                .thenReturn(List.of("core", "helper"));
        when(titleMapper.insertGrants(2L, Set.of("core", "helper"), 1L)).thenReturn(2);

        service.grantTitles(2L, 1L, grantRequest("helper", "core", "helper"));

        verify(titleMapper).insertGrants(2L, Set.of("core", "helper"), 1L);
        verify(eventPublisher).publishEvent(ImAppearanceChangedEvent.forUser(2L));
    }

    @Test
    void removesGrantsWhenSoftDeletingTitle()
    {
        when(titleMapper.selectTitleStatusForUpdate("helper")).thenReturn(0);

        service.deleteTitle("helper");

        var order = inOrder(titleMapper, eventPublisher);
        order.verify(titleMapper).selectTitleStatusForUpdate("helper");
        order.verify(titleMapper).softDeleteTitle("helper");
        order.verify(titleMapper).deleteGrantsByTitle("helper");
        order.verify(eventPublisher).publishEvent(ImAppearanceChangedEvent.forCatalog());
    }

    @Test
    void invalidatesThePublicCatalogOnEnabledCreationAndUpdates()
    {
        service.createTitle(titleRequest());
        when(titleMapper.selectTitleStatusForUpdate("helper")).thenReturn(0);
        service.updateTitle("helper", titleRequest());

        verify(eventPublisher, times(2)).publishEvent(ImAppearanceChangedEvent.forCatalog());
    }

    @Test
    void invalidatesThePublicCatalogWhenATitleIsEnabledOrDisabled()
    {
        when(titleMapper.selectTitleStatusForUpdate("helper")).thenReturn(1, 0);
        ImTitleSaveRequest title = titleRequest();
        service.updateTitle("helper", title);

        title.setStatus(1);
        service.updateTitle("helper", title);

        verify(eventPublisher, times(2)).publishEvent(ImAppearanceChangedEvent.forCatalog());
    }

    @Test
    void suppressesEventsForChangesConfinedToDisabledTitles()
    {
        ImTitleSaveRequest title = titleRequest();
        title.setStatus(1);
        when(titleMapper.selectTitleStatusForUpdate("helper")).thenReturn(1);

        service.createTitle(title);
        service.updateTitle("helper", title);
        service.deleteTitle("helper");

        verify(titleMapper).insertTitle(any());
        verify(titleMapper).updateTitle(any());
        verify(titleMapper).deleteGrantsByTitle("helper");
        verifyNoInteractions(eventPublisher);
    }

    @Test
    void notifiesOnceWhenRevokingAnExistingGrant()
    {
        when(titleMapper.deleteGrant(2L, "helper")).thenReturn(1, 0);

        service.revokeTitle(2L, "helper");
        service.revokeTitle(2L, "helper");

        verify(eventPublisher).publishEvent(ImAppearanceChangedEvent.forUser(2L));
    }

    @Test
    void disabledTitleRemainsRevocableInAdminButIsHiddenFromOwner()
    {
        ImTitleVO disabledTitle = new ImTitleVO("helper", "热心助人", "green", "heart", "", 80, 1);
        when(userMapper.selectAvailableUserById(2L)).thenReturn(new ImUserVO());
        when(titleMapper.selectGrantsForAdmin(2L)).thenReturn(List.of(disabledTitle));

        assertThat(service.listUserGrants(2L)).containsExactly(disabledTitle);
        assertThat(service.listActiveGrants(2L)).isEmpty();
        verify(titleMapper).selectActiveGrants(List.of(2L));
    }

    private ImTitleSaveRequest titleRequest()
    {
        ImTitleSaveRequest request = new ImTitleSaveRequest();
        request.setTitleCode("helper");
        request.setTitleName("热心助人");
        request.setColorKey("green");
        request.setIconKey("heart");
        request.setSortNo(80);
        request.setStatus(0);
        return request;
    }

    private ImTitleGrantRequest grantRequest(String... codes)
    {
        ImTitleGrantRequest request = new ImTitleGrantRequest();
        request.setTitleCodes(List.of(codes));
        return request;
    }
}
