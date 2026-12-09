package com.ruoyi.common.utils.file;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Objects;
import org.springframework.web.multipart.MultipartFile;
import com.ruoyi.common.config.RuoYiConfig;
import com.ruoyi.common.exception.file.FileNameLengthLimitExceededException;
import com.ruoyi.common.exception.file.FileSizeLimitExceededException;
import com.ruoyi.common.exception.file.InvalidExtensionException;

/** QC material is stored outside the web resource directory and read only after a task access check. */
public final class QcPrivateFiles
{
    private static final String PRIVATE_PREFIX = "qc-private:";
    private static final String HISTORICAL_PREFIX = "/profile/qc/";

    private QcPrivateFiles() { }

    public static String upload(MultipartFile file, String[] allowedExtensions)
            throws IOException, FileNameLengthLimitExceededException, FileSizeLimitExceededException, InvalidExtensionException
    {
        if (Objects.requireNonNull(file.getOriginalFilename()).length() > FileUploadUtils.DEFAULT_FILE_NAME_LENGTH)
            throw new FileNameLengthLimitExceededException(FileUploadUtils.DEFAULT_FILE_NAME_LENGTH);
        FileUploadUtils.assertAllowed(file, allowedExtensions);
        String name = FileUploadUtils.uuidFilename(file);
        Path destination = Path.of(resolve(PRIVATE_PREFIX + name));
        Files.createDirectories(destination.getParent());
        file.transferTo(destination);
        return PRIVATE_PREFIX + name;
    }

    public static String resolve(String stored)
    {
        Path profile = Path.of(RuoYiConfig.getProfile()).toAbsolutePath().normalize();
        if (stored != null && stored.startsWith(PRIVATE_PREFIX))
            return within(profile.resolveSibling(profile.getFileName() + "-qc-private"), stored.substring(PRIVATE_PREFIX.length())).toString();
        if (stored != null && stored.startsWith(HISTORICAL_PREFIX))
            return within(profile.resolve("qc"), stored.substring(HISTORICAL_PREFIX.length())).toString();
        throw new IllegalArgumentException("质控证明文件位置无效");
    }

    private static Path within(Path root, String relative)
    {
        Path target = root.resolve(relative).normalize();
        if (target.equals(root) || !target.startsWith(root)) throw new IllegalArgumentException("质控证明文件位置无效");
        return target;
    }
}
