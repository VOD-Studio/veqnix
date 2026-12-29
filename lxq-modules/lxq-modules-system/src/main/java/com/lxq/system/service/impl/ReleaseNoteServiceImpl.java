package com.lxq.system.service.impl;

import java.io.IOException;
import java.io.InputStream;
import java.math.BigInteger;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.regex.Pattern;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.PathResource;
import org.springframework.core.io.Resource;
import org.springframework.stereotype.Service;

import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.lxq.common.core.exception.ServiceException;
import com.lxq.system.domain.release.ReleaseNote;
import com.lxq.system.domain.release.ReleaseNotePayload;
import com.lxq.system.domain.release.ReleaseNotePayload.VersionInfo;
import com.lxq.system.mapper.SysReleaseNoteReadMapper;
import com.lxq.system.service.IReleaseNoteService;

/** 后端自带基线日志。独立前端发布原子切换当前后端快照内的只读日志目录。 */
@Service
public class ReleaseNoteServiceImpl implements IReleaseNoteService
{
    private static final Logger log = LoggerFactory.getLogger(ReleaseNoteServiceImpl.class);
    private static final Pattern VERSION = Pattern.compile("[0-9]+\\.[0-9]+\\.[0-9]+");
    private static final int MAX_VERSION_LENGTH = 32;

    private final SysReleaseNoteReadMapper readMapper;
    private final ObjectMapper mapper;
    private final Snapshot bundled;
    private final Path directory;
    private volatile Snapshot cached;

    public ReleaseNoteServiceImpl(ObjectMapper objectMapper, SysReleaseNoteReadMapper readMapper,
            @Value("classpath:release/changelog.json") Resource changelogResource,
            @Value("${lxq.release.directory:}") String directory)
    {
        this.readMapper = readMapper;
        this.mapper = objectMapper;
        this.directory = directory.isBlank() ? null : Path.of(directory);
        bundled = snapshot(loadChangelog(mapper, changelogResource));
        cached = bundled;
    }

    private record Snapshot(VersionInfo info, List<ReleaseNote> releases, List<String> versions) {}

    private static Snapshot snapshot(Changelog changelog)
    {
        var releases = changelog.releases();
        var info = releases.stream()
                .filter(note -> note.version().equals(changelog.currentVersion()))
                .findFirst()
                .map(note -> new VersionInfo(note.version(), note.releasedAt()))
                .orElseGet(() -> new VersionInfo("unknown", ""));
        return new Snapshot(info, releases, releases.stream().map(ReleaseNote::version).toList());
    }

    private Snapshot current()
    {
        if (directory == null || !Files.exists(directory)) return bundled;
        try
        {
            // 固定本次请求读取的目录，避免切换过程中混用两版数据。
            Path active = directory.toRealPath();
            String version = Files.readString(active.resolve("version")).trim();
            Snapshot value = cached;
            if (version.equals(value.info().version())) return value;
            Snapshot next = snapshot(loadChangelog(mapper, new PathResource(active.resolve("changelog.json"))));
            if (isValidVersion(version) && version.equals(next.info().version())
                    && next.versions().get(0).equals(version))
            {
                cached = next;
                return next;
            }
            log.error("站点版本与更新日志不一致：{}", active);
        }
        catch (IOException ex)
        {
            log.error("读取站点版本失败：{}", directory, ex);
        }
        return cached;
    }

    @Override
    public VersionInfo getVersion()
    {
        return current().info();
    }

    @Override
    public ReleaseNotePayload listNotes(Long userId)
    {
        Snapshot site = current();
        if (site.releases().isEmpty())
        {
            return new ReleaseNotePayload("", "", 0, List.of());
        }

        Set<String> readVersions = new HashSet<>(readMapper.selectReadVersions(userId));
        List<ReleaseNote> notes = site.releases().stream()
                .map(note -> new ReleaseNote(note.version(), note.releasedAt(), note.title(), note.summary(),
                        readVersions.contains(note.version()), note.sections()))
                .toList();
        int unreadCount = (int) notes.stream().filter(note -> !note.read()).count();
        return new ReleaseNotePayload(site.info().version(), site.versions().get(0), unreadCount, notes);
    }

    @Override
    public int acknowledge(Long userId, String version)
    {
        List<String> versions = current().versions();
        int position = versions.indexOf(version);
        if (position < 0)
        {
            throw new ServiceException("未知版本");
        }

        readMapper.insertIgnoreBatch(userId, versions.subList(position, versions.size()));
        Set<String> readVersions = new HashSet<>(readMapper.selectReadVersions(userId));
        return (int) versions.stream().filter(item -> !readVersions.contains(item)).count();
    }

    private static Changelog loadChangelog(ObjectMapper mapper, Resource resource)
    {
        try (InputStream input = resource.getInputStream())
        {
            Changelog changelog = mapper.readerFor(Changelog.class)
                    .with(DeserializationFeature.FAIL_ON_TRAILING_TOKENS)
                    .readValue(input);
            if (changelog == null || changelog.releases() == null)
            {
                log.error("版本公告缺少 releases 列表：{}", resource);
                return new Changelog(null, List.of());
            }

            Set<String> uniqueVersions = new HashSet<>();
            List<ReleaseNote> sorted = changelog.releases().stream()
                    .filter(Objects::nonNull)
                    .filter(note -> isValidVersion(note.version()))
                    .filter(note -> uniqueVersions.add(note.version()))
                    .sorted(Comparator.comparing(ReleaseNote::version, ReleaseNoteServiceImpl::compareVersions).reversed())
                    .toList();
            if (sorted.size() < changelog.releases().size())
            {
                log.error("版本公告包含非法或重复版本，已跳过：{}", resource);
            }

            String current = changelog.currentVersion();
            if (!uniqueVersions.contains(current) && !sorted.isEmpty())
            {
                current = sorted.get(0).version();
                log.warn("版本公告 currentVersion 无效或缺失，使用最新版本 {}", current);
            }
            return new Changelog(current, sorted);
        }
        catch (IOException e)
        {
            log.error("加载版本公告失败：{}", resource, e);
            return new Changelog(null, List.of());
        }
    }

    private static boolean isValidVersion(String version)
    {
        return version != null && version.length() <= MAX_VERSION_LENGTH && VERSION.matcher(version).matches();
    }

    private static int compareVersions(String leftVersion, String rightVersion)
    {
        String[] leftParts = leftVersion.split("\\.");
        String[] rightParts = rightVersion.split("\\.");
        for (int i = 0; i < leftParts.length; i++)
        {
            int comparison = new BigInteger(leftParts[i]).compareTo(new BigInteger(rightParts[i]));
            if (comparison != 0)
            {
                return comparison;
            }
        }
        return 0;
    }

    private record Changelog(String currentVersion, List<ReleaseNote> releases) {}
}
