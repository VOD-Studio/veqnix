package com.lxq.monomer.local;

import org.apache.commons.compress.archivers.sevenz.SevenZFile;
import org.apache.commons.compress.archivers.tar.TarArchiveInputStream;

import java.io.*;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;
import java.util.zip.GZIPInputStream;
import java.util.zip.ZipInputStream;

/** 不落盘、不打开嵌套包。限制展开的总字节数，跳过二进制内容也计入预算。 */
final class ChatArchiveReader
{
    private static final int LIMIT = 8 * 1024 * 1024;
    private static final int COUNT = 100;
    private final StringBuilder names = new StringBuilder();
    private final StringBuilder text = new StringBuilder();
    private int remaining = LIMIT;
    private int entries;
    private boolean stopped;

    static String read(Path path, String filename) throws IOException
    {
        var reader = new ChatArchiveReader();
        String ext = ChatFilePreview.extension(filename);
        if (ext.equals("7z"))
        {
            try (var archive = SevenZFile.builder().setPath(path).setMaxMemoryLimitKiB(32768).get())
            {
                while (!reader.stopped)
                {
                    var entry = archive.getNextEntry();
                    if (entry == null) break;
                    if (entry.getSize() > reader.remaining)
                    {
                        reader.names.append(entry.getName()).append('\n');
                        reader.stopped = true;
                        break;
                    }
                    reader.entry(entry.getName(), new InputStream() {
                        public int read() throws IOException { return archive.read(); }
                        public int read(byte[] b, int off, int len) throws IOException { return archive.read(b, off, len); }
                    }, false);
                }
            }
        }
        else try (var source = new BufferedInputStream(Files.newInputStream(path)))
        {
            if (ext.equals("zip") || ext.equals("epub"))
            {
                try (var archive = new ZipInputStream(source))
                {
                    while (!reader.stopped)
                    {
                        var entry = archive.getNextEntry();
                        if (entry == null) break;
                        reader.entry(entry.getName(), archive, ext.equals("epub"));
                    }
                }
            }
            else try (InputStream input = ext.equals("tar") ? source : new GZIPInputStream(source))
            {
                if (ext.equals("gz") && !filename.toLowerCase(Locale.ROOT).endsWith(".tar.gz"))
                    reader.entry(filename.substring(0, filename.length() - 3), input, false);
                else
                {
                    // 归档元数据和扩展头也必须受解压上限约束。
                    byte[] tar = input.readNBytes(LIMIT + 1);
                    if (tar.length > LIMIT) return "归档展开超过 8 MB，请下载后查看";
                    try (var archive = new TarArchiveInputStream(new ByteArrayInputStream(tar)))
                    {
                        while (!reader.stopped)
                        {
                            var entry = archive.getNextEntry();
                            if (entry == null) break;
                            if (entry.isSparse()) break;
                            reader.entry(entry.getName(), archive, false);
                        }
                    }
                }
            }
        }
        return reader.names + (reader.stopped ? "…已达到预览限制\n" : "") + reader.text;
    }

    private void entry(String name, InputStream source, boolean book) throws IOException
    {
        if (name == null) name = "(未命名)";
        String label = name.substring(0, Math.min(160, name.length())).replaceAll("[\\p{Cc}\\p{Cf}]", "_");
        names.append(label).append('\n');
        boolean read = text.length() < 24000 && ChatFilePreview.textFile(name);
        var prefix = new ByteArrayOutputStream();
        byte[] block = new byte[8192];
        while (remaining > 0)
        {
            int n = source.read(block, 0, Math.min(block.length, remaining));
            if (n < 0) break;
            if (n == 0) throw new IOException("归档读取中断");
            remaining -= n;
            if (read) prefix.write(block, 0, Math.min(n, 96000 - prefix.size()));
        }
        stopped = ++entries >= COUNT || remaining == 0;
        if (read)
        {
            String body = ChatFilePreview.readText(new ByteArrayInputStream(prefix.toByteArray()));
            if (book) body = plain(body);
            if (!body.isBlank()) text.append("\n── ").append(label).append(" ──\n")
                    .append(body, 0, Math.min(body.length(), 24000 - Math.min(24000, text.length())));
        }
    }

    static String plain(String markup)
    {
        StringBuilder result = new StringBuilder();
        boolean tag = false;
        for (int i = 0; i < markup.length(); i++)
        {
            char c = markup.charAt(i);
            if (c == '<') tag = true;
            else if (tag && c == '>') { tag = false; result.append(' '); }
            else if (!tag) result.append(c);
        }
        return result.toString().replace("&nbsp;", " ").strip();
    }
}
