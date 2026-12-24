package com.lxq.monomer.local;

import com.lxq.cloud.module.im.attachment.ImAttachmentService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.core.io.FileSystemResource;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import static org.junit.jupiter.api.Assertions.*;

class ChatFilePreviewTest
{
    @TempDir Path directory;

    @Test void archiveTextOnlyAndNeverWritesEntries() throws Exception
    {
        Path file = directory.resolve("data");
        try (var zip = new ZipOutputStream(Files.newOutputStream(file)))
        {
            zip.putNextEntry(new ZipEntry("src/Main.java"));
            zip.write("class Hello {}".getBytes());
            zip.putNextEntry(new ZipEntry("bad.exe"));
            zip.write("binary content".getBytes());
            zip.putNextEntry(new ZipEntry("nested.zip"));
            zip.write("inner data".getBytes());
        }
        var body = ChatArchiveReader.read(file, "demo.zip");
        assertTrue(body.contains("class Hello"));
        assertTrue(body.contains("bad.exe"));
        assertFalse(body.contains("binary content"));
        assertFalse(body.contains("inner data"));
        assertFalse(Files.exists(directory.resolve("src")));
    }

    @Test void sevenZipPreviewReadsPlainText() throws Exception
    {
        Path source = Files.writeString(directory.resolve("demo.json"), "{\"enabled\":true}");
        Path archive = directory.resolve("sample.7z");
        try (var zip = new org.apache.commons.compress.archivers.sevenz.SevenZOutputFile(archive.toFile()))
        {
            zip.putArchiveEntry(zip.createArchiveEntry(source.toFile(), "demo.json"));
            zip.write(Files.readAllBytes(source));
            zip.closeArchiveEntry();
        }
        assertTrue(ChatArchiveReader.read(archive, "sample.7z").contains("enabled"));
    }

    @Test void archiveHasAnExpandedSizeBudget() throws Exception
    {
        Path file = directory.resolve("data");
        try (var zip = new ZipOutputStream(Files.newOutputStream(file)))
        {
            zip.putNextEntry(new ZipEntry("binary.bin"));
            zip.write(new byte[9 * 1024 * 1024]);
            zip.putNextEntry(new ZipEntry("skip.txt"));
            zip.write("beyond limit".getBytes());
        }
        String body = ChatArchiveReader.read(file,"data.zip");
        assertTrue(body.contains("达到预览限制"));
        assertFalse(body.contains("beyond limit"));
    }

    @Test void sourceIsDataAndProgramsAreNotRead() throws Exception
    {
        Path file = directory.resolve("blob");
        Files.writeString(file, "<script>alert('data')</script>");
        var resource = new FileSystemResource(file);
        var html = new ImAttachmentService.Download("a.html", Files.size(file),resource,"application/octet-stream");
        assertEquals(Files.readString(file),ChatFilePreview.extract(html,null));
        for (String name : new String[]{"test.exe","test.jar","data.db","test.apk","secret.env"})
            assertTrue(ChatFilePreview.extract(new ImAttachmentService.Download(name, Files.size(file), resource,
                    "application/octet-stream"),null).isEmpty());
    }
}
