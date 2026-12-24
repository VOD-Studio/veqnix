package com.lxq.cloud.module.im.attachment;

import com.lxq.common.core.exception.ServiceException;
import org.apache.poi.poifs.filesystem.DirectoryEntry;
import org.apache.poi.poifs.filesystem.DocumentEntry;
import org.apache.poi.poifs.filesystem.DocumentInputStream;
import org.apache.poi.poifs.filesystem.POIFSFileSystem;

import javax.xml.stream.XMLInputFactory;
import javax.xml.stream.XMLStreamConstants;
import javax.xml.stream.XMLStreamException;
import java.io.BufferedReader;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.channels.SeekableByteChannel;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/** 按扩展名选择文件格式，再校验实际内容。浏览器上报的 MIME 不参与判定。 */
enum ImAttachmentFormat
{
    DOC("application/msword", "doc"),
    XLS("application/vnd.ms-excel", "xls"),
    PPT("application/vnd.ms-powerpoint", "ppt"),
    DOCX("application/vnd.openxmlformats-officedocument.wordprocessingml.document", "docx"),
    XLSX("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet", "xlsx"),
    PPTX("application/vnd.openxmlformats-officedocument.presentationml.presentation", "pptx"),
    PDF("application/pdf", "pdf"),
    PNG("image/png", "png"),
    JPEG("image/jpeg", "jpg", "jpeg"),
    GIF("image/gif", "gif"),
    WEBP("image/webp", "webp"),
    BMP("image/bmp", "bmp"),
    TIFF("image/tiff", "tif", "tiff"),
    AVIF("image/avif", "avif"),
    HEIC("image/heic", "heic"),
    HEIF("image/heif", "heif"),
    TEXT("text/plain", "txt"),
    MARKDOWN("text/markdown", "md", "markdown"),
    CSV("text/csv", "csv"),
    TSV("text/tab-separated-values", "tsv"),
    BINARY("application/octet-stream");

    private static final int MAX_ZIP_ENTRIES = 10_000;
    private static final long MAX_EXPANDED_OFFICE_SIZE = 512L * 1024 * 1024;
    private static final int MAX_CONTENT_TYPES_SIZE = 1024 * 1024;
    private static final String CONTENT_TYPES_NAMESPACE = "http://schemas.openxmlformats.org/package/2006/content-types";
    private static final Pattern ACTIVE_TEXT_PREFIX = Pattern.compile(
            "^(?:#!|<!doctype\\s+(?:html|svg)\\b|<(?:html|head|body|script|svg|iframe)(?:\\s|>))",
            Pattern.CASE_INSENSITIVE);
    private static final Set<String> HEVC_IMAGE_BRANDS = Set.of("heic", "heix", "hevc", "hevx", "heim", "heis");
    private static final Set<String> AV1_IMAGE_BRANDS = Set.of("avif", "avis");
    private static final Set<String> LEGACY_ACTIVE_ENTRIES = Set.of(
            "vba", "macros", "_vba_project", "_vba_project_cur", "project", "projectwm", "objectpool",
            "package", "encryptedpackage", "encryptioninfo", "\u0001ole10native", "vba project");

    private final String mediaType;
    private final List<String> extensions;

    ImAttachmentFormat(String mediaType, String... extensions)
    {
        this.mediaType = mediaType;
        this.extensions = List.of(extensions);
    }

    String mediaType()
    {
        return mediaType;
    }

    static ImAttachmentFormat fromName(String name)
    {
        int dot = name.lastIndexOf('.');
        if (dot > 0)
        {
            String extension = name.substring(dot + 1).toLowerCase(Locale.ROOT);
            for (ImAttachmentFormat format : values())
            {
                if (format.extensions.contains(extension))
                {
                    return format;
                }
            }
        }
        return BINARY;
    }

    void verify(Path path) throws IOException
    {
        byte[] header;
        try (InputStream input = Files.newInputStream(path))
        {
            header = input.readNBytes(4096);
        }
        long size = Files.size(path);
        boolean valid = switch (this)
        {
            case BINARY -> size > 0;
            case PNG -> starts(header, 0x89, 'P', 'N', 'G', 0x0d, 0x0a, 0x1a, 0x0a)
                    && header.length >= 33 && unsigned(header, 8, ByteOrder.BIG_ENDIAN) == 13
                    && asciiAt(header, 12, "IHDR")
                    && unsigned(header, 16, ByteOrder.BIG_ENDIAN) > 0
                    && unsigned(header, 20, ByteOrder.BIG_ENDIAN) > 0;
            case JPEG -> starts(header, 0xff, 0xd8, 0xff) && size >= 10;
            case GIF -> (asciiAt(header, 0, "GIF87a") || asciiAt(header, 0, "GIF89a")) && size >= 14;
            case WEBP -> header.length >= 20 && asciiAt(header, 0, "RIFF") && asciiAt(header, 8, "WEBP")
                    && unsigned(header, 4, ByteOrder.LITTLE_ENDIAN) + 8 == size
                    && (asciiAt(header, 12, "VP8 ") || asciiAt(header, 12, "VP8L") || asciiAt(header, 12, "VP8X"));
            case BMP -> header.length >= 26 && asciiAt(header, 0, "BM")
                    && unsigned(header, 2, ByteOrder.LITTLE_ENDIAN) == size
                    && unsigned(header, 10, ByteOrder.LITTLE_ENDIAN) < size
                    && unsigned(header, 14, ByteOrder.LITTLE_ENDIAN) >= 12;
            case TIFF -> isTiff(header, size);
            case AVIF -> hasImageBrand(header, AV1_IMAGE_BRANDS);
            case HEIC, HEIF -> hasImageBrand(header, HEVC_IMAGE_BRANDS) && !hasImageBrand(header, AV1_IMAGE_BRANDS);
            case PDF -> header.length >= 8 && asciiAt(header, 0, "%PDF-") && hasPdfEndMarker(path, size);
            case DOCX -> verifyOfficeZip(path, "/word/document.xml",
                    "application/vnd.openxmlformats-officedocument.wordprocessingml.document.main+xml");
            case XLSX -> verifyOfficeZip(path, "/xl/workbook.xml",
                    "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet.main+xml");
            case PPTX -> verifyOfficeZip(path, "/ppt/presentation.xml",
                    "application/vnd.openxmlformats-officedocument.presentationml.presentation.main+xml");
            case DOC, XLS, PPT -> starts(header, 0xd0, 0xcf, 0x11, 0xe0, 0xa1, 0xb1, 0x1a, 0xe1)
                    && verifyLegacyOffice(path);
            case TEXT, MARKDOWN, CSV, TSV -> verifyText(path, header);
        };
        if (!valid)
        {
            throw new ServiceException("文件内容与扩展名不符，或包含宏、加密等不支持的内容");
        }
    }

    private static boolean verifyOfficeZip(Path path, String mainPart, String mainType) throws IOException
    {
        try (ZipFile zip = new ZipFile(path.toFile()))
        {
            if (zip.size() > MAX_ZIP_ENTRIES)
            {
                return false;
            }
            Set<String> names = new HashSet<>();
            long expandedSize = 0;
            var entries = zip.entries();
            while (entries.hasMoreElements())
            {
                ZipEntry entry = entries.nextElement();
                String name = entry.getName().toLowerCase(Locale.ROOT);
                long entrySize = entry.getSize();
                if (!safePartName(name) || !names.add(name) || entrySize < 0
                        || entrySize > MAX_EXPANDED_OFFICE_SIZE - expandedSize || activeOfficePart(name))
                {
                    return false;
                }
                expandedSize += entrySize;
            }

            ZipEntry types = zip.getEntry("[Content_Types].xml");
            ZipEntry document = zip.getEntry(mainPart.substring(1));
            if (types == null || types.getSize() > MAX_CONTENT_TYPES_SIZE
                    || document == null || document.isDirectory() || document.getSize() == 0)
            {
                return false;
            }
            try (InputStream input = zip.getInputStream(types))
            {
                byte[] manifest = input.readNBytes(MAX_CONTENT_TYPES_SIZE + 1);
                return manifest.length <= MAX_CONTENT_TYPES_SIZE && verifyOfficeManifest(manifest, mainPart, mainType);
            }
        }
    }

    private static boolean safePartName(String name)
    {
        return !name.isEmpty() && !name.startsWith("/") && name.indexOf('\\') < 0 && name.indexOf(':') < 0
                && !Arrays.asList(name.split("/")).contains("..");
    }

    private static boolean activeOfficePart(String name)
    {
        return name.contains("vbaproject") || name.contains("vbadata") || name.contains("/activex/")
                || name.contains("/embeddings/") || name.contains("/macrosheets/")
                || name.contains("/intlmacrosheets/") || name.endsWith(".exe") || name.endsWith(".dll");
    }

    private static boolean verifyOfficeManifest(byte[] manifest, String mainPart, String mainType)
    {
        XMLInputFactory factory = XMLInputFactory.newFactory();
        factory.setProperty(XMLInputFactory.SUPPORT_DTD, false);
        factory.setProperty(XMLInputFactory.IS_SUPPORTING_EXTERNAL_ENTITIES, false);
        try
        {
            var reader = factory.createXMLStreamReader(new ByteArrayInputStream(manifest));
            try
            {
                boolean expectedPart = false;
                boolean rootSeen = false;
                while (reader.hasNext())
                {
                    int event = reader.next();
                    if (event == XMLStreamConstants.DTD)
                    {
                        return false;
                    }
                    if (event != XMLStreamConstants.START_ELEMENT)
                    {
                        continue;
                    }
                    if (!rootSeen)
                    {
                        if (!"Types".equals(reader.getLocalName())
                                || !CONTENT_TYPES_NAMESPACE.equals(reader.getNamespaceURI()))
                        {
                            return false;
                        }
                        rootSeen = true;
                    }
                    String type = reader.getAttributeValue(null, "ContentType");
                    if (type == null)
                    {
                        continue;
                    }
                    String lowered = type.toLowerCase(Locale.ROOT);
                    if (lowered.contains("macroenabled") || lowered.contains("vba")
                            || lowered.contains("activex") || lowered.contains("oleobject")
                            || lowered.contains("macrosheet"))
                    {
                        return false;
                    }
                    if (CONTENT_TYPES_NAMESPACE.equals(reader.getNamespaceURI())
                            && "Override".equals(reader.getLocalName()) && mainType.equals(type)
                            && mainPart.equals(reader.getAttributeValue(null, "PartName")))
                    {
                        expectedPart = true;
                    }
                }
                return expectedPart;
            }
            finally
            {
                reader.close();
            }
        }
        catch (XMLStreamException e)
        {
            return false;
        }
    }

    private boolean verifyLegacyOffice(Path path) throws IOException
    {
        try (POIFSFileSystem file = new POIFSFileSystem(path.toFile(), true))
        {
            var root = file.getRoot();
            if (hasActiveLegacyEntries(root))
            {
                return false;
            }
            return switch (this)
            {
                case DOC -> root.hasEntry("WordDocument") && verifyLegacyWord(root);
                case XLS -> root.hasEntry("Workbook") && verifyLegacyWorkbook(root);
                case PPT -> root.hasEntry("PowerPoint Document") && root.hasEntry("Current User")
                        && verifyLegacyPresentation(root);
                default -> false;
            };
        }
        catch (IllegalArgumentException | IllegalStateException e)
        {
            return false;
        }
    }

    private static boolean hasActiveLegacyEntries(DirectoryEntry root)
    {
        var pending = new ArrayDeque<DirectoryEntry>();
        pending.add(root);
        int entries = 0;
        while (!pending.isEmpty())
        {
            for (var entry : pending.removeFirst())
            {
                String name = entry.getName().toLowerCase(Locale.ROOT);
                if (++entries > MAX_ZIP_ENTRIES || LEGACY_ACTIVE_ENTRIES.contains(name) || name.startsWith("__srp_"))
                {
                    return true;
                }
                if (entry instanceof DirectoryEntry directory)
                {
                    pending.addLast(directory);
                }
            }
        }
        return false;
    }

    private static byte[] readLegacyPrefix(DirectoryEntry root, String stream, int length) throws IOException
    {
        try (var input = openLegacyStream(root, stream))
        {
            return input.readNBytes(length);
        }
    }

    private static DocumentInputStream openLegacyStream(DirectoryEntry root, String name) throws IOException
    {
        if (root.getEntry(name) instanceof DocumentEntry entry)
        {
            return new DocumentInputStream(entry);
        }
        throw new IOException("无效的 Office 文件流");
    }

    private static boolean verifyLegacyWord(DirectoryEntry root) throws IOException
    {
        byte[] fib = readLegacyPrefix(root, "WordDocument", 12);
        // FibBase.flags 中的 fEncrypted 与 fObfuscated。
        return fib.length == 12 && starts(fib, 0xec, 0xa5) && (little16(fib, 10) & 0x8100) == 0;
    }

    private static boolean verifyLegacyWorkbook(DirectoryEntry root) throws IOException
    {
        try (var input = openLegacyStream(root, "Workbook"))
        {
            boolean first = true;
            byte[] header;
            while ((header = input.readNBytes(4)).length == 4)
            {
                int type = little16(header, 0);
                int length = little16(header, 2);
                if ((first && type != 0x0809) || type == 0x002f || length > input.available())
                {
                    // BIFF8 才能以相同的记录结构排除宏表；FilePass 表示工作簿加密。
                    return false;
                }
                first = false;
                if (type == 0x0809 || type == 0x0085)
                {
                    int required = type == 0x0809 ? 4 : 6;
                    if (length < required)
                    {
                        return false;
                    }
                    byte[] record = input.readNBytes(required);
                    if (type == 0x0809 ? little16(record, 2) == 0x0040 : record[5] == 0x01)
                    {
                        return false;
                    }
                    length -= required;
                }
                input.skipNBytes(length);
            }
            return !first && header.length == 0;
        }
    }

    private static boolean verifyLegacyPresentation(DirectoryEntry root) throws IOException
    {
        byte[] userAtom = readLegacyPrefix(root, "Current User", 16);
        if (userAtom.length != 16 || !starts(userAtom, 0, 0, 0xf6, 0x0f)
                || unsigned(userAtom, 12, ByteOrder.LITTLE_ENDIAN) != 0xe391c05fL)
        {
            return false;
        }
        try (var input = openLegacyStream(root, "PowerPoint Document"))
        {
            int position = 0;
            int streamLength = input.available();
            var parentEnds = new ArrayDeque<Integer>();
            while (position < streamLength)
            {
                while (!parentEnds.isEmpty() && position == parentEnds.peek())
                {
                    parentEnds.pop();
                }
                int parentEnd = parentEnds.isEmpty() ? streamLength : parentEnds.peek();
                if (parentEnd - position < 8 || parentEnds.size() > 64)
                {
                    return false;
                }
                byte[] header = input.readNBytes(8);
                position += 8;
                int type = little16(header, 2);
                long length = unsigned(header, 4, ByteOrder.LITTLE_ENDIAN);
                // Office 二进制记录 0x1011 是嵌入 OLE／宏／控件存储。
                if (type == 0x1011 || type == 0x0fee || type == 0x0ffb || length > parentEnd - position)
                {
                    return false;
                }
                if (type == 0x0400)
                {
                    // 无宏的演示文档也可能保留 VBAInfoAtom，fHasMacros 必须为零。
                    if (length != 12 || unsigned(input.readNBytes(12), 4, ByteOrder.LITTLE_ENDIAN) != 0)
                    {
                        return false;
                    }
                    position += 12;
                    continue;
                }
                if ((header[0] & 0x0f) == 0x0f && length > 0)
                {
                    parentEnds.push(position + (int) length);
                }
                else
                {
                    input.skipNBytes(length);
                    position += (int) length;
                }
            }
            return streamLength > 8;
        }
    }

    private static boolean verifyText(Path path, byte[] header) throws IOException
    {
        Charset charset = StandardCharsets.UTF_8;
        if (starts(header, 0xff, 0xfe) || starts(header, 0xfe, 0xff))
        {
            charset = StandardCharsets.UTF_16;
        }
        String prefix = new String(header, charset).replace("\ufeff", "").stripLeading();
        if (ACTIVE_TEXT_PREFIX.matcher(prefix).find())
        {
            return false;
        }
        if (charset.equals(StandardCharsets.UTF_16))
        {
            return decodeText(path, StandardCharsets.UTF_16);
        }
        try
        {
            return decodeText(path, StandardCharsets.UTF_8);
        }
        catch (CharacterCodingException e)
        {
            // 中文版 Excel 等工具还会导出 GB18030 纯文本。
            return decodeText(path, Charset.forName("GB18030"));
        }
    }

    private static boolean decodeText(Path path, Charset charset) throws IOException
    {
        try (BufferedReader reader = Files.newBufferedReader(path, charset))
        {
            char[] text = new char[4096];
            int count;
            while ((count = reader.read(text)) > 0)
            {
                for (int index = 0; index < count; index++)
                {
                    char ch = text[index];
                    if (Character.isISOControl(ch) && ch != '\n' && ch != '\r' && ch != '\t')
                    {
                        return false;
                    }
                }
            }
            return true;
        }
    }

    private static boolean hasPdfEndMarker(Path path, long size) throws IOException
    {
        ByteBuffer tail = ByteBuffer.allocate((int) Math.min(size, 2048));
        try (SeekableByteChannel channel = Files.newByteChannel(path))
        {
            channel.position(size - tail.capacity());
            while (tail.hasRemaining() && channel.read(tail) >= 0)
            {
                // read until the buffer holds the end of the document
            }
        }
        return new String(tail.array(), 0, tail.position(), StandardCharsets.US_ASCII).stripTrailing().endsWith("%%EOF");
    }

    private static boolean isTiff(byte[] header, long size)
    {
        if (header.length < 8)
        {
            return false;
        }
        boolean big = starts(header, 'M', 'M', 0, 42);
        if (!big && !starts(header, 'I', 'I', 42, 0))
        {
            return false;
        }
        long directoryOffset = unsigned(header, 4, big ? ByteOrder.BIG_ENDIAN : ByteOrder.LITTLE_ENDIAN);
        return directoryOffset >= 8 && directoryOffset + 2 < size;
    }

    private static boolean hasImageBrand(byte[] header, Set<String> imageBrands)
    {
        if (header.length < 16 || !asciiAt(header, 4, "ftyp"))
        {
            return false;
        }
        long boxLength = unsigned(header, 0, ByteOrder.BIG_ENDIAN);
        if (boxLength < 16 || boxLength > header.length || boxLength % 4 != 0)
        {
            return false;
        }
        if (imageBrands.contains(new String(header, 8, 4, StandardCharsets.US_ASCII)))
        {
            return true;
        }
        for (int offset = 16; offset < boxLength; offset += 4)
        {
            if (imageBrands.contains(new String(header, offset, 4, StandardCharsets.US_ASCII)))
            {
                return true;
            }
        }
        return false;
    }

    private static int little16(byte[] bytes, int offset)
    {
        return (bytes[offset] & 0xff) | ((bytes[offset + 1] & 0xff) << 8);
    }

    private static long unsigned(byte[] bytes, int offset, ByteOrder order)
    {
        return Integer.toUnsignedLong(ByteBuffer.wrap(bytes, offset, 4).order(order).getInt());
    }

    private static boolean asciiAt(byte[] bytes, int offset, String value)
    {
        return bytes.length >= offset + value.length()
                && new String(bytes, offset, value.length(), StandardCharsets.US_ASCII).equals(value);
    }

    private static boolean starts(byte[] bytes, int... expected)
    {
        if (bytes.length < expected.length)
        {
            return false;
        }
        for (int index = 0; index < expected.length; index++)
        {
            if ((bytes[index] & 0xff) != expected[index])
            {
                return false;
            }
        }
        return true;
    }
}
