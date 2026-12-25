package com.lxq.cloud.module.resume.controller;

import com.lxq.cloud.module.resume.entity.JobPosition;
import com.lxq.cloud.module.resume.repository.JobPositionRepository;
import org.junit.jupiter.api.Test;

import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class PositionControllerTest {

    private final JobPositionRepository positions = mock(JobPositionRepository.class);
    private final PositionController controller = new PositionController(positions);

    @Test
    void patchKeepsMissingCompanyFieldsAndClearsBlankOnes() {
        JobPosition stored = new JobPosition();
        stored.setCompany("云杉科技");
        stored.setCity("杭州");
        stored.setWorkMode("REMOTE");
        when(positions.findById(1L)).thenReturn(Optional.of(stored));
        when(positions.save(any())).thenAnswer(call -> call.getArgument(0));

        JobPosition patch = new JobPosition();
        patch.setCity(" ");
        patch.setWorkMode("HYBRID");
        patch.setCompanySize(" 100-499 人 ");
        JobPosition saved = controller.update(1L, patch);

        assertEquals("云杉科技", saved.getCompany());
        assertNull(saved.getCity());
        assertEquals("HYBRID", saved.getWorkMode());
        assertEquals("100-499 人", saved.getCompanySize());
    }

    @Test
    void rejectsUnknownWorkModeAndLongText() {
        JobPosition position = new JobPosition();
        position.setName("Java 开发");
        position.setWorkMode("HOME");
        assertThrows(IllegalArgumentException.class, () -> controller.create(position));
        position.setWorkMode(null);
        position.setCity("城".repeat(33));
        assertThrows(IllegalArgumentException.class, () -> controller.create(position));
        verify(positions, never()).save(any());
    }

    @Test
    void onlyOpenPositionsCanBeFavorited() {
        when(positions.findByIdAndEnabledTrue(2L)).thenReturn(Optional.empty());
        assertThrows(IllegalArgumentException.class, () -> controller.addFavorite(2L));
        verify(positions, never()).addFavorite(any(), anyLong());
    }
}
