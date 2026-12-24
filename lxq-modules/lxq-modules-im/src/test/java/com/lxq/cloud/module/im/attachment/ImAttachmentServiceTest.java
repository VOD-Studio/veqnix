package com.lxq.cloud.module.im.attachment;

import com.lxq.cloud.module.im.entity.ImMessage;
import com.lxq.cloud.module.im.group.entity.ImGroupMember;
import com.lxq.cloud.module.im.group.entity.ImGroupMessage;
import com.lxq.cloud.module.im.group.mapper.ImGroupMessageMapper;
import com.lxq.cloud.module.im.group.service.ImGroupService;
import com.lxq.cloud.module.im.mapper.ImAttachmentMapper;
import com.lxq.cloud.module.im.mapper.ImMessageMapper;
import com.lxq.common.core.exception.ServiceException;
import org.apache.poi.hssf.usermodel.HSSFWorkbook;
import org.apache.poi.xslf.usermodel.XMLSlideShow;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.apache.poi.xwpf.usermodel.XWPFDocument;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.web.multipart.MultipartFile;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Base64;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import java.util.zip.ZipOutputStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class ImAttachmentServiceTest
{
    private static final byte[] PNG = Base64.getDecoder().decode(
            "iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAQAAAC1HAwCAAAAC0lEQVR42mP8/x8AAwMCAO+kKqwAAAAASUVORK5CYII=");
    private static final byte[] NOTE = "# 项目交接\n待办清单\n".getBytes(StandardCharsets.UTF_8);

    @TempDir
    Path temp;

    private Path publicRoot;
    private ImAttachmentMapper attachments;
    private ImMessageMapper messages;
    private ImGroupMessageMapper groupMessages;
    private ImGroupService groups;
    private ImAttachmentService service;
    private final Map<String, ImAttachment> entries = new HashMap<>();

    @BeforeEach
    void setUp()
    {
        publicRoot = temp.resolve("public-files");
        attachments = mock(ImAttachmentMapper.class);
        messages = mock(ImMessageMapper.class);
        groupMessages = mock(ImGroupMessageMapper.class);
        groups = mock(ImGroupService.class);
        service = new ImAttachmentService(attachments, messages, groupMessages, groups, publicRoot.toString(), "");
        when(attachments.insert(any(ImAttachment.class))).thenAnswer(invocation -> {
            ImAttachment attachment = invocation.getArgument(0);
            entries.put(attachment.getId(), attachment);
            return 1;
        });
        when(attachments.selectById(any(String.class))).thenAnswer(invocation -> entries.get(invocation.getArgument(0)));
    }

    @Test
    void uploadsMarkdownImagePdfAndRealOfficeDocuments() throws Exception
    {
        var markdown = upload("C:\\fakepath\\项目\u202e.md", NOTE);
        assertThat(markdown.name()).isEqualTo("项目_.md");
        assertThat(markdown.mediaType()).isEqualTo("text/markdown");
        assertThat(Files.readAllBytes(privateRoot().resolve(markdown.attachmentId()))).isEqualTo(NOTE);
        assertThat(Files.exists(publicRoot)).isFalse();

        assertThat(upload("图片.PNG", PNG).mediaType()).isEqualTo("image/png");
        assertThat(upload("答复.pdf", "%PDF-1.4\n%%EOF\n".getBytes(StandardCharsets.US_ASCII)).mediaType())
                .isEqualTo("application/pdf");
        try (var out = new ByteArrayOutputStream(); var file = new XWPFDocument())
        {
            file.createParagraph().createRun().setText("聊天附件");
            file.write(out);
            assertThat(upload("说明.docx", out.toByteArray()).name()).isEqualTo("说明.docx");
            assertThatThrownBy(() -> upload("改名.xlsx", out.toByteArray())).isInstanceOf(ServiceException.class);
            assertThatThrownBy(() -> upload("含宏.docx", withMacroPart(out.toByteArray())))
                    .isInstanceOf(ServiceException.class);
        }
        try (var out = new ByteArrayOutputStream(); var file = new XSSFWorkbook())
        {
            file.createSheet().createRow(0).createCell(0).setCellValue("聊天附件");
            file.write(out);
            assertThat(upload("表格.xlsx", out.toByteArray()).name()).isEqualTo("表格.xlsx");
        }
        try (var out = new ByteArrayOutputStream(); var file = new HSSFWorkbook())
        {
            file.createSheet().createRow(0).createCell(0).setCellValue("聊天附件");
            file.write(out);
            assertThat(upload("旧表格.xls", out.toByteArray()).name()).isEqualTo("旧表格.xls");
        }
        try (var out = new ByteArrayOutputStream(); var file = new XMLSlideShow())
        {
            file.createSlide();
            file.write(out);
            assertThat(upload("演示.pptx", out.toByteArray()).name()).isEqualTo("演示.pptx");
        }
    }

    @Test
    void acceptsPrivateBinaryAndResumesOnlyForTheSameUserAndMessage() throws Exception
    {
        for (String name : List.of("app.apk", "bin.exe", "site.html", "code.js", "ui.svg", "logs.zip", "配置.yml",
                "a.py", "a.mp3", "a.sqlite", "a.unknown", "Makefile", ".env"))
            assertThat(upload(name, NOTE).mediaType()).isEqualTo("application/octet-stream");
        var chunks = new ImAttachmentChunks(service);
        String key = "test-msg-123";
        int block = ImAttachmentChunks.CHUNK_SIZE;
        long size = block + NOTE.length;
        var first = new org.springframework.mock.web.MockMultipartFile("file", new byte[block]);
        assertThat(chunks.accept(1L,key,"a.bin",size,0,first).offset()).isEqualTo(block);
        assertThat(chunks.accept(1L,key,"a.bin",size,0,first).offset()).isEqualTo(block);
        assertThat(chunks.accept(2L,key,"a.bin",size,-1,null).offset()).isZero();
        assertThat(chunks.accept(1L,key,"b.bin",size,-1,null).offset()).isZero();
        assertThat(chunks.accept(1L,key,"a.bin",size,-1,null).offset()).isEqualTo(block);
        assertThat(chunks.accept(1L,key,"a.bin",size,size,null).attachment()).isNull();
        assertThatThrownBy(() -> chunks.accept(1L,key,"a.bin",size,block,first)).isInstanceOf(ServiceException.class);
        chunks.accept(1L,key,"a.bin",size,block,new org.springframework.mock.web.MockMultipartFile("file", NOTE));
        var saved = chunks.accept(1L,key,"a.bin",size,size,null).attachment();
        assertThat(Files.readAllBytes(privateRoot().resolve(saved.attachmentId()))).endsWith(NOTE);
        assertThat(chunks.accept(1L,key,"a.bin",size,-1,null).offset()).isZero();
    }

    @Test
    @org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable(named="LXQ_BOT_FED_IT", matches="isolated")
    void storesFullSizeFileWithoutLoadingItIntoMemory() throws Exception
    {
        var chunks = new ImAttachmentChunks(service);
        long size = ImAttachmentService.MAX_BYTES;
        byte[] block = new byte[ImAttachmentChunks.CHUNK_SIZE];
        java.util.Arrays.fill(block,(byte) 47);
        var part = new org.springframework.mock.web.MockMultipartFile("file",block);
        for (long offset = 0; offset < size; offset += block.length)
            assertThat(chunks.accept(1L,"large-file","sample.mp4",size,offset,part).offset()).isEqualTo(offset + block.length);
        var file = chunks.accept(1L,"large-file","sample.mp4",size,size,null).attachment();
        assertThat(file.size()).isEqualTo(size);
        try (var input = Files.newInputStream(privateRoot().resolve(file.attachmentId())))
        {
            assertThat(input.read()).isEqualTo(47);
            input.skipNBytes(size - 2);
            assertThat(input.read()).isEqualTo(47);
            assertThat(input.read()).isEqualTo(-1);
        }
    }

    @Test
    void configuredScannerAllowsOnlyCleanFiles() throws Exception
    {
        try (var socket = new java.net.ServerSocket(0, 2, java.net.InetAddress.getByName("127.0.0.1")))
        {
            var scanner = new ImAttachmentScanner("127.0.0.1",socket.getLocalPort());
            Path file = Files.write(temp.resolve("example.bin"),NOTE);
            var replies = java.util.concurrent.CompletableFuture.runAsync(() -> {
                for (String reply : List.of("stream: OK", "stream: test FOUND"))
                {
                    try (var peer = socket.accept())
                    {
                        var data = new java.io.DataInputStream(peer.getInputStream());
                        assertThat(new String(data.readNBytes(10), StandardCharsets.UTF_8)).isEqualTo("zINSTREAM\0");
                        assertThat(data.readNBytes(data.readInt())).isEqualTo(NOTE);
                        assertThat(data.readInt()).isZero();
                        peer.getOutputStream().write((reply+"\0").getBytes(StandardCharsets.UTF_8));
                    }
                    catch (java.io.IOException ex) { throw new RuntimeException(ex); }
                }
            });
            scanner.scan(file);
            assertThatThrownBy(() -> scanner.scan(file)).isInstanceOf(ServiceException.class);
            replies.get(5,java.util.concurrent.TimeUnit.SECONDS);
        }
    }

    @Test
    void rejectsMisnamedFormatsWithoutStoringThem() throws Exception
    {
        assertThatThrownBy(() -> upload("fake.pdf", NOTE)).isInstanceOf(ServiceException.class);
        assertThatThrownBy(() -> upload("fake.png", NOTE)).isInstanceOf(ServiceException.class);
        assertThatThrownBy(() -> upload("fake.txt", "<html><body>attachment</body></html>".getBytes(StandardCharsets.UTF_8)))
                .isInstanceOf(ServiceException.class);
        assertThatThrownBy(() -> upload("fake.md", new byte[] {'M', 'Z', 0, 0, 1}))
                .isInstanceOf(ServiceException.class);
        assertThat(entries).isEmpty();
        try (var files = Files.list(privateRoot()))
        {
            assertThat(files.count()).isZero();
        }
    }

    @Test
    void limitsDeclaredAndActualUploadSizeWithoutLeavingPartialFiles() throws Exception
    {
        MultipartFile tooLarge = mock(MultipartFile.class);
        when(tooLarge.getSize()).thenReturn(ImAttachmentService.MAX_BYTES + 1);
        assertThatThrownBy(() -> service.upload(1L, tooLarge)).isInstanceOf(ServiceException.class).hasMessageContaining("500 MB");

        MultipartFile actualLengthDiffers = mock(MultipartFile.class);
        when(actualLengthDiffers.getSize()).thenReturn(1L);
        when(actualLengthDiffers.getOriginalFilename()).thenReturn("stream.txt");
        when(actualLengthDiffers.getInputStream()).thenReturn(new InputStream()
        {
            private long left = ImAttachmentService.MAX_BYTES + 1;

            @Override
            public int read()
            {
                return left-- > 0 ? 'x' : -1;
            }

            @Override
            public int read(byte[] bytes, int offset, int length)
            {
                if (left == 0)
                {
                    return -1;
                }
                int count = (int) Math.min(left, length);
                Arrays.fill(bytes, offset, offset + count, (byte) 'x');
                left -= count;
                return count;
            }
        });
        assertThatThrownBy(() -> service.upload(1L, actualLengthDiffers))
                .isInstanceOf(ServiceException.class).hasMessageContaining("500 MB");
        assertThat(entries).isEmpty();
        try (var files = Files.list(privateRoot()))
        {
            assertThat(files.count()).isZero();
        }
    }

    @Test
    void directDownloadRequiresAnAvailableMessageAndParticipant()
    {
        var file = upload("notes.md", NOTE);
        assertThat(service.requireOwned(1L, file.attachmentId())).isEqualTo(file);
        assertThatThrownBy(() -> service.requireOwned(2L, file.attachmentId())).isInstanceOf(ServiceException.class);
        assertThatThrownBy(() -> service.download(1L, file.attachmentId())).isInstanceOf(ServiceException.class);

        var message = new ImMessage();
        message.setId(123L);
        message.setMsgType(9);
        message.setDelFlag("0");
        message.setSenderId(1L);
        message.setReceiverId(2L);
        entries.get(file.attachmentId()).setDirectMessageId(123L);
        when(messages.selectById(123L)).thenReturn(message);
        assertThat(service.download(1L, file.attachmentId()).name()).isEqualTo("notes.md");
        assertThat(service.download(2L, file.attachmentId()).size()).isEqualTo(NOTE.length);
        assertThatThrownBy(() -> service.download(3L, file.attachmentId())).isInstanceOf(ServiceException.class);

        message.setSenderHidden(true);
        assertThatThrownBy(() -> service.download(1L, file.attachmentId())).isInstanceOf(ServiceException.class);
        assertThat(service.download(2L, file.attachmentId()).content().exists()).isTrue();
        message.setSenderHidden(false);
        message.setReceiverHidden(true);
        assertThat(service.download(1L, file.attachmentId()).content().exists()).isTrue();
        assertThatThrownBy(() -> service.download(2L, file.attachmentId())).isInstanceOf(ServiceException.class);
        message.setReceiverHidden(false);
        message.setMsgType(4);
        assertThatThrownBy(() -> service.download(2L, file.attachmentId())).isInstanceOf(ServiceException.class);
    }

    @Test
    void groupDownloadRespectsMembershipAndJoinWatermark()
    {
        var file = upload("notes.md", NOTE);
        var message = new ImGroupMessage();
        message.setId(123L);
        message.setGroupId(44L);
        message.setMsgType(9);
        message.setDelFlag("0");
        message.setSenderId(1L);
        entries.get(file.attachmentId()).setGroupMessageId(123L);
        when(groupMessages.selectById(123L)).thenReturn(message);
        when(groups.requireActiveMember(44L, 1L)).thenReturn(groupMember(1L, 100L));
        when(groups.requireActiveMember(44L, 2L)).thenReturn(groupMember(2L, 120L));
        when(groups.requireActiveMember(44L, 3L)).thenReturn(groupMember(3L, 123L));
        when(groups.requireActiveMember(44L, 4L)).thenThrow(new ServiceException("不在群里"));
        assertThat(service.download(2L, file.attachmentId()).name()).isEqualTo("notes.md");
        assertThatThrownBy(() -> service.download(3L, file.attachmentId())).isInstanceOf(ServiceException.class);
        assertThatThrownBy(() -> service.download(4L, file.attachmentId())).isInstanceOf(ServiceException.class);
        when(groupMessages.isHiddenFromMember(123L, 2L)).thenReturn(true);
        assertThatThrownBy(() -> service.download(2L, file.attachmentId())).isInstanceOf(ServiceException.class);
        assertThat(service.download(1L, file.attachmentId()).name()).isEqualTo("notes.md");
    }

    @Test
    void expirationOnlyRemovesBytesAfterUnboundMetadataIsDeleted()
    {
        var expired = upload("expired.md", NOTE);
        var bound = upload("bound.md", NOTE);
        when(attachments.findExpired(any())).thenReturn(List.of(expired.attachmentId(), bound.attachmentId()));
        when(attachments.deleteExpired(eq(expired.attachmentId()), any())).thenReturn(1);
        service.expireUnsent();
        assertThat(Files.exists(privateRoot().resolve(expired.attachmentId()))).isFalse();
        assertThat(Files.exists(privateRoot().resolve(bound.attachmentId()))).isTrue();
    }

    private ImAttachmentDescriptor upload(String name, byte[] data)
    {
        return service.upload(1L, new MockMultipartFile("file", name, "application/octet-stream", data));
    }

    private Path privateRoot()
    {
        return temp.resolve("im-attachments");
    }

    private static ImGroupMember groupMember(Long userId, Long joinMessageId)
    {
        var member = new ImGroupMember();
        member.setUserId(userId);
        member.setJoinMessageId(joinMessageId);
        member.setStatus("0");
        return member;
    }

    private static byte[] withMacroPart(byte[] document) throws Exception
    {
        var bytes = new ByteArrayOutputStream();
        try (var input = new ZipInputStream(new ByteArrayInputStream(document)); var output = new ZipOutputStream(bytes))
        {
            ZipEntry entry;
            while ((entry = input.getNextEntry()) != null)
            {
                output.putNextEntry(new ZipEntry(entry.getName()));
                input.transferTo(output);
                output.closeEntry();
            }
            output.putNextEntry(new ZipEntry("word/vbaProject.bin"));
            output.write(0);
            output.closeEntry();
        }
        return bytes.toByteArray();
    }
}
