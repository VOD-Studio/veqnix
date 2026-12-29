package com.lxq.system.service.impl;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.core.io.PathResource;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.lxq.common.core.exception.ServiceException;
import com.lxq.system.domain.release.ReleaseNote;
import com.lxq.system.mapper.SysReleaseNoteReadMapper;

class ReleaseNoteServiceImplTest
{
    private final SysReleaseNoteReadMapper reads = mock(SysReleaseNoteReadMapper.class);

    @Test
    void returnsUniqueValidReleasesInNumericVersionOrder()
    {
        var service = createService("""
                {
                  "currentVersion": "3.10.0",
                  "releases": [
                    {"version": "3.9.0", "title": "九"},
                    {"version": "3.10.0", "title": "十", "releasedAt": "2026-12-09"},
                    {"version": "3.10.0", "title": "重复"},
                    {"version": "v3.11.0", "title": "无效"},
                    {"version": "3.8.5", "title": "八"}
                  ]
                }
                """);

        var notes = service.listNotes(42L);
        assertEquals("3.10.0", notes.currentVersion());
        assertEquals("3.10.0", notes.latestVersion());
        assertEquals(List.of("3.10.0", "3.9.0", "3.8.5"),
                notes.notes().stream().map(ReleaseNote::version).toList());
        assertEquals("十", notes.notes().get(0).title());
        assertEquals(3, notes.unreadCount());
        assertEquals("2026-12-09", service.getVersion().releasedAt());
    }

    @Test
    void acknowledgesSelectedAndOlderVersionsOnlyForTheCurrentUser()
    {
        Set<String> readVersions = new HashSet<>();
        when(reads.selectReadVersions(42L)).thenAnswer(invocation -> List.copyOf(readVersions));
        when(reads.insertIgnoreBatch(eq(42L), anyList())).thenAnswer(invocation -> {
            List<String> versions = invocation.getArgument(1);
            int previousCount = readVersions.size();
            readVersions.addAll(versions);
            return readVersions.size() - previousCount;
        });
        var service = createService("""
                {
                  "currentVersion": "3.10.0",
                  "releases": [{"version": "3.9.0"}, {"version": "3.8.5"}, {"version": "3.10.0"}]
                }
                """);

        assertEquals(1, service.acknowledge(42L, "3.9.0"));
        assertEquals(1, service.acknowledge(42L, "3.9.0"));
        assertEquals(List.of(false, true, true), service.listNotes(42L).notes().stream().map(ReleaseNote::read).toList());
        assertEquals(3, service.listNotes(43L).unreadCount());
        assertEquals(0, service.acknowledge(42L, "3.10.0"));
    }

    @Test
    void rejectsAnUnknownVersionBeforeWritingAnyReadRecords()
    {
        var service = createService("""
                {"currentVersion": "1.0.0", "releases": [{"version": "1.0.0"}]}
                """);

        ServiceException error = assertThrows(ServiceException.class, () -> service.acknowledge(42L, "0.9.0"));
        assertEquals("未知版本", error.getMessage());
        verifyNoInteractions(reads);
    }

    @Test
    void answersUnknownAndEmptyNotesWhenTheResourceIsMissing(@TempDir Path temp)
    {
        var service = new ReleaseNoteServiceImpl(new ObjectMapper(), reads, new PathResource(temp.resolve("missing.json")), "");

        assertEquals("unknown", service.getVersion().version());
        assertTrue(service.listNotes(42L).notes().isEmpty());
        assertEquals(0, service.listNotes(42L).unreadCount());
        verifyNoInteractions(reads);
    }

    @Test
    void usesTheLatestReleaseWhenTheConfiguredVersionIsUnknown()
    {
        var service = createService("""
                {
                   "currentVersion": "3.6.8",
                   "releases": [{"version": "3.9.0"}, {"version": "3.10.0", "releasedAt": "2026-12-09"}]
                }
                """);

        assertEquals("3.10.0", service.getVersion().version());
        assertEquals("2026-12-09", service.getVersion().releasedAt());
        assertEquals("3.10.0", service.listNotes(42L).currentVersion());
    }

    @Test
    void frontendReleaseUpdatesVersionHistoryAndAcknowledgementWithoutRestart(@TempDir Path temp) throws Exception
    {
        var dir = temp.resolve("current");
        var service = new ReleaseNoteServiceImpl(new ObjectMapper(), reads,
                new ByteArrayResource("""
                        {"currentVersion":"1.0.0","releases":[{"version":"1.0.0"}]}
                        """.getBytes(StandardCharsets.UTF_8)), dir.toString());
        assertEquals("1.0.0", service.getVersion().version());
        Files.createDirectory(dir);
        Files.writeString(dir.resolve("version"), "1.0.1\n");
        Files.writeString(dir.resolve("changelog.json"), """
                {"currentVersion":"1.0.1","releases":[{"version":"1.0.1"},{"version":"1.0.0"}]}
                """);
        assertEquals("1.0.1", service.getVersion().version());
        assertEquals("1.0.1", service.listNotes(42L).latestVersion());
        assertEquals(2, service.listNotes(42L).unreadCount());
        service.acknowledge(42L, "1.0.1");
        org.mockito.Mockito.verify(reads).insertIgnoreBatch(42L, List.of("1.0.1", "1.0.0"));
        Files.writeString(dir.resolve("version"), "1.0.2");
        assertEquals("1.0.1", service.getVersion().version());
        Files.move(dir, temp.resolve("previous"));
        assertEquals("1.0.0", service.getVersion().version());
    }

    private ReleaseNoteServiceImpl createService(String json)
    {
        return new ReleaseNoteServiceImpl(new ObjectMapper(), reads,
                new ByteArrayResource(json.getBytes(StandardCharsets.UTF_8)), "");
    }
}
