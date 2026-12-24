package com.lxq.monomer.local;

import java.io.IOException;
import java.io.RandomAccessFile;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;

/** 只查看未加密的 MOBI 原文或 PalmDOC 文本记录。 */
final class ChatMobiReader
{
    static String read(Path path) throws IOException
    {
        try (var file = new RandomAccessFile(path.toFile(), "r"))
        {
            file.seek(60);
            if (file.readLong() != 0x424f4f4b4d4f4249L) return ""; // BOOKMOBI
            file.seek(76);
            int count = file.readUnsignedShort();
            if (count < 2) return "";
            int header = file.readInt();
            file.seek(header);
            int format = file.readUnsignedShort();
            if (format != 1 && format != 2) return "";
            file.seek(header + 8L);
            int records = Math.min(Math.min(count - 1, file.readUnsignedShort()), 32);
            file.seek(header + 12L);
            if (file.readUnsignedShort() != 0) return "";
            file.seek(header + 28L);
            Charset encoding = file.readInt() == 1252 ? Charset.forName("windows-1252") : StandardCharsets.UTF_8;
            var output = new byte[96 * 1024];
            int n = 0;
            for (int i = 1; i <= records && n < output.length; i++)
            {
                file.seek(78L + 8L * i);
                long start = file.readInt();
                file.seek(78L + 8L * (i + 1));
                long end = i + 1 == count ? file.length() : file.readInt();
                if (start < header || end <= start || end - start > 65536 || end > file.length()) return "";
                file.seek(start);
                int base = n;
                while (file.getFilePointer() < end && n < output.length - 10)
                {
                    int c = file.readUnsignedByte();
                    if (format == 1 || c == 0 || (c >= 9 && c < 128)) output[n++] = (byte)c;
                    else if (c <= 8)
                    {
                        if (file.getFilePointer() + c > end) break;
                        file.readFully(output, n, c);
                        n += c;
                    }
                    else if (c >= 192) { output[n++] = 32; output[n++] = (byte)(c ^ 128); }
                    else
                    {
                        if (file.getFilePointer() >= end) break;
                        int pair = ((c & 63) << 8) | file.readUnsignedByte();
                        int offset = pair >> 3;
                        if (offset == 0 || offset > n - base) break;
                        for (int j = 0; j < (pair & 7) + 3; j++) { output[n] = output[n - offset]; n++; }
                    }
                }
            }
            String text = ChatArchiveReader.plain(new String(output, 0, n, encoding));
            return text.substring(0, Math.min(24000, text.length()));
        }
    }
}
