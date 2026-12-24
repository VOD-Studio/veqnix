package com.lxq.cloud.module.im.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.lxq.cloud.module.im.dto.ImAppearanceUpdateRequest;
import com.lxq.cloud.module.im.entity.ImUserAppearance;
import com.lxq.cloud.module.im.entity.ImUserTitle;
import com.lxq.cloud.module.im.event.ImAppearanceChangedEvent;
import com.lxq.cloud.module.im.mapper.ImTitleMapper;
import com.lxq.cloud.module.im.mapper.ImUserAppearanceMapper;
import com.lxq.cloud.module.im.vo.ImAppearancePublicVO;
import com.lxq.cloud.module.im.vo.ImAppearanceVO;
import com.lxq.cloud.module.im.vo.ImTitleVO;
import com.lxq.common.core.exception.ServiceException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.Spy;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.context.ApplicationEventPublisher;

import java.util.List;
import java.util.Set;
import java.util.stream.LongStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class ImChatAppearanceServiceTest
{
    private static final long ALICE = 7L;
    private static final long BOB = 8L;

    @Mock
    private ImUserAppearanceMapper appearanceMapper;

    @Mock
    private ImTitleMapper titleMapper;

    @Mock
    private ApplicationEventPublisher eventPublisher;

    @Spy
    private ObjectMapper objectMapper = new ObjectMapper();

    @InjectMocks
    private ImChatAppearanceService service;

    @Test
    void rejectsUnsupportedFrameAndBubble()
    {
        assertSaveFails(new ImAppearanceUpdateRequest("https://example.com/frame", "ink", List.of(), 0L), 400);
        assertSaveFails(new ImAppearanceUpdateRequest("flame", "style(ink)", List.of(), 0L), 400);
        verifyNoInteractions(appearanceMapper, titleMapper);
    }

    @ParameterizedTest
    @ValueSource(strings = {"cat", "dog"})
    void savesPetFrameAndBubbleTogether(String theme)
    {
        when(appearanceMapper.updateIfRevisionMatches(any())).thenReturn(1);

        var result = service.saveMine(ALICE, new ImAppearanceUpdateRequest(theme, theme, List.of(), 2L));

        assertThat(result.avatarFrameId()).isEqualTo(theme);
        assertThat(result.bubbleThemeId()).isEqualTo(theme);
        assertThat(result.revision()).isEqualTo(3);
    }

    @Test
    void rejectsMoreThanThreeDistinctTitles()
    {
        assertSaveFails(request(0, "founder", "mentor", "core", "helper"), 400);
        verifyNoInteractions(appearanceMapper, titleMapper);
    }

    @Test
    void rejectsSavingUnownedTitles()
    {
        when(titleMapper.selectActiveGrantsForUpdate(ALICE, List.of("founder", "mentor")))
                .thenReturn(List.of(grant(ALICE, "founder")));
        assertSaveFails(request(0, "founder", "mentor"), 400);
        verifyNoInteractions(appearanceMapper);
    }

    @Test
    void insertsFirstSaveAtRevisionOneAndKeepsDistinctTitlesInSelectionOrder()
    {
        when(titleMapper.selectActiveGrantsForUpdate(ALICE, List.of("mentor", "founder")))
                .thenReturn(List.of(grant(ALICE, "founder"), grant(ALICE, "mentor")));
        when(appearanceMapper.selectCurrentByUserId(ALICE)).thenReturn(row(ALICE, "[\"mentor\",\"founder\"]", 1));

        var result = service.saveMine(ALICE, request(0, "mentor", "founder", "mentor"));

        assertThat(result.revision()).isEqualTo(1);
        assertThat(result.titleCodes()).containsExactly("mentor", "founder");
        assertThat(result.titles()).extracting(ImTitleVO::getTitleCode).containsExactly("mentor", "founder");
        ArgumentCaptor<ImUserAppearance> insert = ArgumentCaptor.forClass(ImUserAppearance.class);
        verify(appearanceMapper).insertInitial(insert.capture());
        assertThat(insert.getValue().getTitleCodes()).isEqualTo("[\"mentor\",\"founder\"]");
        verify(appearanceMapper, never()).updateIfRevisionMatches(any());
        verify(eventPublisher).publishEvent(ImAppearanceChangedEvent.forUser(ALICE));
    }

    @Test
    void rejectsStaleRevisionWhenTheWinningSelectionDiffers()
    {
        ImUserAppearance current = row(ALICE, "[]", 5);
        current.setBubbleThemeId("washi");
        when(appearanceMapper.selectCurrentByUserId(ALICE)).thenReturn(current);
        assertSaveFails(request(4), 409);
        verifyNoInteractions(eventPublisher);
    }

    @Test
    void rejectsIdenticalSelectionWhenRevisionIsOlderThanThePreviousSave()
    {
        when(appearanceMapper.selectCurrentByUserId(ALICE)).thenReturn(row(ALICE, "[]", 6));
        assertSaveFails(request(4), 409);
    }

    @Test
    void acceptsReplayWhenExactlyOneRevisionAheadAndSelectionMatches()
    {
        when(appearanceMapper.selectCurrentByUserId(ALICE)).thenReturn(row(ALICE, "[]", 5));
        assertThat(service.saveMine(ALICE, request(4)))
                .isEqualTo(new ImAppearanceVO("cyberpunk", "ink", List.of(), List.of(), 5));
    }

    @Test
    void checksPersistedTitleOrderWhenDistinguishingReplayFromConflict()
    {
        List<String> codes = List.of("mentor", "founder");
        when(titleMapper.selectActiveGrantsForUpdate(ALICE, codes))
                .thenReturn(List.of(grant(ALICE, "mentor"), grant(ALICE, "founder")));
        when(appearanceMapper.selectCurrentByUserId(ALICE)).thenReturn(row(ALICE, "[\"founder\",\"mentor\"]", 5));
        assertSaveFails(request(4, "mentor", "founder"), 409);
    }

    @Test
    void appliesAnUpdateAgainstTheCurrentRevision()
    {
        when(appearanceMapper.updateIfRevisionMatches(any())).thenReturn(1);
        assertThat(service.saveMine(ALICE, request(2)).revision()).isEqualTo(3);
        verify(appearanceMapper, never()).selectCurrentByUserId(ALICE);
        verify(eventPublisher).publishEvent(ImAppearanceChangedEvent.forUser(ALICE));
    }

    @Test
    void omitsRevokedTitlesFromBothPrivateAndPublicReads()
    {
        ImUserAppearance saved = row(ALICE, "[\"founder\",\"mentor\",\"core\"]", 3);
        when(appearanceMapper.selectByUserId(ALICE)).thenReturn(saved);
        when(appearanceMapper.selectByUserIds(Set.of(ALICE))).thenReturn(List.of(saved));
        when(titleMapper.selectActiveGrants(List.of(ALICE)))
                .thenReturn(List.of(grant(ALICE, "core"), grant(ALICE, "founder")));

        var mine = service.getMine(ALICE);
        var publicAppearance = service.listPublicAppearances(List.of(ALICE)).get(ALICE);

        assertThat(mine.titleCodes()).containsExactly("founder", "core");
        assertThat(mine.titles()).extracting(ImTitleVO::getTitleCode).containsExactly("founder", "core");
        assertThat(publicAppearance.titles()).extracting(ImTitleVO::getTitleCode).containsExactly("founder", "core");
    }

    @Test
    void readsInvalidStoredJsonAsAnEmptySelection()
    {
        when(appearanceMapper.selectByUserId(ALICE)).thenReturn(row(ALICE, "[broken", 3));
        assertThat(service.getMine(ALICE).titleCodes()).isEmpty();
        verifyNoInteractions(titleMapper);
    }

    @Test
    void rejectsInvalidBatchSizesAndUserIds()
    {
        var tooMany = LongStream.rangeClosed(1, 51).boxed().toList();
        assertThatThrownBy(() -> service.listPublicAppearances(tooMany))
                .isInstanceOfSatisfying(ServiceException.class, e -> assertThat(e.getCode()).isEqualTo(400));
        assertThatThrownBy(() -> service.listPublicAppearances(List.of(0L)))
                .isInstanceOfSatisfying(ServiceException.class, e -> assertThat(e.getCode()).isEqualTo(400));
        verifyNoInteractions(appearanceMapper, titleMapper);
    }

    @Test
    void deDuplicatesPublicLookupAndReturnsDefaultsForMissingUser()
    {
        when(appearanceMapper.selectByUserIds(Set.of(ALICE, BOB)))
                .thenReturn(List.of(row(ALICE, "[]", 5)));

        var results = service.listPublicAppearances(List.of(BOB, ALICE, BOB));

        assertThat(results.keySet()).containsExactly(BOB, ALICE);
        assertThat(results.get(BOB)).isEqualTo(new ImAppearancePublicVO("", "", List.of()));
        assertThat(results.get(ALICE)).isEqualTo(new ImAppearancePublicVO("cyberpunk", "ink", List.of()));
    }

    @Test
    void defaultsUnsavedPrivateAppearanceToRevisionZero()
    {
        assertThat(service.getMine(ALICE)).isEqualTo(new ImAppearanceVO("", "", List.of(), List.of(), 0));
        verifyNoInteractions(titleMapper);
    }

    private void assertSaveFails(ImAppearanceUpdateRequest request, int status)
    {
        assertThatThrownBy(() -> service.saveMine(ALICE, request))
                .isInstanceOfSatisfying(ServiceException.class, e -> assertThat(e.getCode()).isEqualTo(status));
    }

    private static ImAppearanceUpdateRequest request(long revision, String... codes)
    {
        return new ImAppearanceUpdateRequest("cyberpunk", "ink", List.of(codes), revision);
    }

    private static ImUserAppearance row(long userId, String titleCodes, long revision)
    {
        ImUserAppearance row = new ImUserAppearance();
        row.setUserId(userId);
        row.setAvatarFrameId("cyberpunk");
        row.setBubbleThemeId("ink");
        row.setTitleCodes(titleCodes);
        row.setRevision(revision);
        return row;
    }

    private static ImUserTitle grant(long userId, String titleCode)
    {
        ImUserTitle grant = new ImUserTitle();
        grant.setUserId(userId);
        grant.setTitleCode(titleCode);
        grant.setTitleName(titleCode);
        grant.setColorKey("gold");
        grant.setIconKey("star");
        return grant;
    }
}
