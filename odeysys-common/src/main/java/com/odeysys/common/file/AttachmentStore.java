package com.odeysys.common.file;

import com.odeysys.common.error.legacy.LegacyApiException;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.time.LocalDate;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;

/**
 * Turns a file reference from the frontend into a stored attachment. The reference is either the uuid returned by
 * {@code POST /v2/file/upload} or the path of an already stored file (forms send back what they loaded). Port of
 * legacy {@code FileService.getMultipartFile} + {@code CommonUtil.uploadProductCommonNew}: the file is copied to
 * {@code <root><storePath><kind>/<yyyy>/<MM>/<ownerId>/<original name>} and that path (without root) is returned for
 * the database, so files stored by legacy and by this app stay interchangeable. A different file that already has the
 * name is kept: the new one gets a suffix (legacy replaced it).
 */
@Service
@RequiredArgsConstructor
public class AttachmentStore {

    private static final Pattern UUID_PATTERN =
            Pattern.compile("^[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}$");
    private static final Set<String> BLOCKED_EXTENSIONS = Set.of("html", "htm", "xhtml", "shtml", "svg", "svgz",
            "js", "mjs", "jsp", "jspx", "php", "asp", "aspx", "xml", "xsl", "exe", "bat", "cmd", "sh", "ps1", "jar",
            "war", "class", "dll", "msi", "hta", "vbs", "swf");

    private final FileLocations locations;
    private final FileMetadataRepository fileMetadata;
    private final FileStore fileStore;

    /** Stores the referenced file for {@code kind}/{@code ownerId} and returns its database path. */
    public String store(String uuidOrPath, String kind, String ownerId) {
        Source source = locate(uuidOrPath);
        String extension = extensionOf(source.originalName());
        if (BLOCKED_EXTENSIONS.contains(extension.toLowerCase(Locale.ROOT))) {
            throw LegacyApiException.badRequest("File type is not allowed");
        }
        LocalDate today = LocalDate.now();
        String resourceDir = locations.storePath() + kind + "/" + today.getYear() + "/"
                + String.format("%02d", today.getMonthValue()) + "/" + ownerId + "/";
        try {
            Path root = Paths.get(locations.root()).toAbsolutePath().normalize();
            Path dir = root.resolve(stripLeadingSlash(resourceDir)).normalize();
            if (!dir.startsWith(root)) {
                throw LegacyApiException.badRequest("File not found at path: " + uuidOrPath);
            }
            Files.createDirectories(dir);
            Path target = dir.resolve(source.originalName()).normalize();
            if (!Files.exists(target) || !Files.isSameFile(target, source.file())) {
                target = Files.exists(target) ? dir.resolve(withSuffix(source.originalName())) : target;
                Files.copy(source.file(), target);
            }
            return resourceDir + target.getFileName();
        } catch (IOException e) {
            throw LegacyApiException.serverError("Failed to store file");
        }
    }

    /** Whether the reference has the form of an upload's uuid, rather than a path. */
    public static boolean isUpload(String uuidOrPath) {
        return uuidOrPath != null && UUID_PATTERN.matcher(uuidOrPath).matches();
    }

    /** Name the referenced file was uploaded with. */
    public String originalName(String uuidOrPath) {
        return locate(uuidOrPath).originalName();
    }

    private static String withSuffix(String name) {
        String suffix = "-" + UUID.randomUUID().toString().substring(0, 8);
        int dot = name.lastIndexOf('.');
        return dot < 0 ? name + suffix : name.substring(0, dot) + suffix + name.substring(dot);
    }

    private record Source(Path file, String originalName) {
    }

    private Source locate(String uuidOrPath) {
        if (isUpload(uuidOrPath)) {
            String originalName = fileMetadata.findOriginalFileName(uuidOrPath);
            if (originalName == null || originalName.isBlank()) {
                throw LegacyApiException.badRequest("Original file name not found for UUID: " + uuidOrPath);
            }
            String extension = extensionOf(originalName);
            if (extension.isBlank()) {
                throw LegacyApiException.badRequest("File does not have a valid extension.");
            }
            Path file = Paths.get(locations.uploadDir()).resolve(uuidOrPath + "." + extension);
            if (!Files.isRegularFile(file)) {
                throw LegacyApiException.badRequest("File not found for UUID: " + uuidOrPath);
            }
            return new Source(file, Paths.get(originalName).getFileName().toString());
        }
        return fileStore.find(uuidOrPath)
                .map(found -> new Source(found.path(), found.path().getFileName().toString()))
                .orElseThrow(() -> LegacyApiException.badRequest("File not found at path: " + uuidOrPath));
    }

    private static String extensionOf(String name) {
        int dot = name.lastIndexOf('.');
        return dot >= 0 ? name.substring(dot + 1) : "";
    }

    private static String stripLeadingSlash(String path) {
        return path.startsWith("/") ? path.substring(1) : path;
    }
}
