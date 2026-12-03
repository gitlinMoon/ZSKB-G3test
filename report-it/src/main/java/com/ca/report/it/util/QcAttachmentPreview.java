package com.ca.report.it.util;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;
import javax.imageio.ImageIO;
import javax.imageio.ImageReader;
import javax.imageio.stream.ImageInputStream;
import com.ruoyi.common.exception.ServiceException;

/** Only locally validated image/PDF formats can be served inline. */
public final class QcAttachmentPreview
{
    private QcAttachmentPreview() { }

    public static boolean supportsName(String name)
    {
        return java.util.Set.of("png", "jpg", "jpeg", "gif", "bmp", "pdf").contains(extension(name));
    }

    /** Returns a server-selected media type; the upload client's MIME value is never trusted. */
    public static String contentType(String storedPath, String originalName)
    {
        if (!supportsName(originalName))
        { throw new ServiceException("该格式暂不支持在线预览，请下载查看；目前支持图片和PDF"); }
        Path file;
        try { file = Path.of(storedPath); }
        catch (RuntimeException e) { throw new ServiceException("附件文件不可用，请联系管理员核对"); }
        if (!Files.isRegularFile(file) || !Files.isReadable(file))
        { throw new ServiceException("附件文件不存在或不可读取，请联系管理员核对"); }

        byte[] header;
        try (var input = Files.newInputStream(file)) { header = input.readNBytes(16); }
        catch (IOException e) { throw new ServiceException("附件文件读取失败，请稍后重试或联系管理员"); }
        String ext = extension(originalName);
        if ("pdf".equals(ext))
        {
            if (header.length >= 8 && header[0] == '%' && header[1] == 'P' && header[2] == 'D'
                    && header[3] == 'F' && header[4] == '-' && (header[5] == '1' || header[5] == '2')
                    && header[6] == '.' && header[7] >= '0' && header[7] <= '9')
            { return "application/pdf"; }
        }
        else
        {
            boolean signature = switch (ext)
            {
                case "png" -> startsWith(header, 0x89, 0x50, 0x4e, 0x47, 0x0d, 0x0a, 0x1a, 0x0a);
                case "jpg", "jpeg" -> startsWith(header, 0xff, 0xd8, 0xff);
                case "gif" -> startsWith(header, 0x47, 0x49, 0x46, 0x38, 0x37, 0x61)
                        || startsWith(header, 0x47, 0x49, 0x46, 0x38, 0x39, 0x61);
                case "bmp" -> startsWith(header, 0x42, 0x4d);
                default -> false;
            };
            String format = "jpg".equals(ext) ? "jpeg" : ext;
            if (signature && readableImage(file, format)) { return "image/" + format; }
        }
        throw new ServiceException("附件内容与文件格式不符或文件已损坏，无法在线预览，请下载核对");
    }

    private static boolean readableImage(Path file, String expectedFormat)
    {
        ImageReader reader = null;
        try (ImageInputStream stream = ImageIO.createImageInputStream(file.toFile()))
        {
            if (stream == null) { return false; }
            var readers = ImageIO.getImageReaders(stream);
            if (!readers.hasNext()) { return false; }
            reader = readers.next();
            if (!expectedFormat.equalsIgnoreCase(reader.getFormatName())) { return false; }
            reader.setInput(stream, true, true);
            return reader.getWidth(0) > 0 && reader.getHeight(0) > 0;
        }
        catch (IOException | RuntimeException e) { return false; }
        finally { if (reader != null) { reader.dispose(); } }
    }

    private static boolean startsWith(byte[] actual, int... expected)
    {
        if (actual.length < expected.length) { return false; }
        for (int i = 0; i < expected.length; i++)
        { if ((actual[i] & 0xff) != expected[i]) { return false; } }
        return true;
    }

    private static String extension(String name)
    { return name == null ? "" : name.substring(name.lastIndexOf('.') + 1).toLowerCase(Locale.ROOT); }
}
