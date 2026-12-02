package com.odeysys.portal.file;

import com.odeysys.common.error.legacy.LegacyApiException;
import com.odeysys.portal.config.PortalProperties;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.MediaType;
import org.springframework.http.MediaTypeFactory;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardCopyOption;
import java.sql.Timestamp;
import java.time.LocalDateTime;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * Stored files ({@code <root>/fstore/...}) and uploads. Port of legacy {@code StoreFileResolver},
 * {@code PortalFileDownloadController}, {@code FileDownloadControllerPortal}, {@code CMSFileUtil} and
 * {@code FileService}. Paths are confined to their directory after resolving symbolic links, and active content
 * (HTML, SVG, scripts) cannot be uploaded: legacy accepted any file and served it back inline, which allowed
 * stored cross-site scripting.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class FileStore {

    static final String FILE_EMPTY = "File is empty";
    static final String FILE_TYPE_NOT_ALLOWED = "File type is not allowed";
    static final String UPLOAD_FAILED = "Failed to upload file";

    /** Extensions a browser could execute or render as a page. */
    private static final Set<String> BLOCKED_EXTENSIONS = Set.of("html", "htm", "xhtml", "shtml", "svg", "svgz",
            "js", "mjs", "jsp", "jspx", "php", "asp", "aspx", "xml", "xsl", "exe", "bat", "cmd", "sh", "ps1", "jar",
            "war", "class", "dll", "msi", "hta", "vbs", "swf");

    private static final Set<String> IMAGE_TYPES = Set.of("image/jpeg", "image/png", "image/gif", "image/webp",
            "image/bmp", "image/x-icon", "image/vnd.microsoft.icon");

    private final PortalProperties properties;
    private final JdbcClient jdbc;

    /** A file to send back. */
    public record StoredFile(Path path, MediaType mediaType) {

        public boolean isImage() {
            return IMAGE_TYPES.contains(mediaType.getType() + "/" + mediaType.getSubtype());
        }

        /** HTML or SVG must never be rendered inline from our origin. */
        public boolean isActiveContent() {
            String subtype = mediaType.getSubtype();
            return subtype.contains("html") || subtype.contains("svg") || subtype.contains("javascript")
                    || subtype.contains("xml");
        }
    }

    /** {@code url} like {@code /fstore/airline/images/MS.jpg}, confined to {@code <root>/fstore}. */
    public Optional<StoredFile> find(String url) {
        return resolve(url, "fstore");
    }

    /** CMS images, confined to {@code <root>/fstore/cms}. */
    public Optional<StoredFile> findCms(String url) {
        return resolve(url, "fstore", "cms");
    }

    /** Legacy fallback image ({@code /fstore/default.jpg}, {@code /fstore/not-found.jpg}, ...); may be missing too. */
    public Optional<StoredFile> fallback(String url) {
        return resolve(url, "fstore");
    }

    private Optional<StoredFile> resolve(String url, String... allowedDir) {
        if (url == null || url.isBlank()) {
            return Optional.empty();
        }
        try {
            Path root = Paths.get(properties.files().root()).toAbsolutePath().normalize();
            Path allowed = root.resolve(Paths.get("", allowedDir)).normalize();
            String relative = url.startsWith("/") ? url.substring(1) : url;
            Path file = root.resolve(relative).normalize();
            if (!file.startsWith(allowed) || !Files.isRegularFile(file)) {
                return Optional.empty();
            }
            // Follow symbolic links before the final check so a link cannot point outside the directory.
            Path real = file.toRealPath();
            if (Files.exists(allowed) && !real.startsWith(allowed.toRealPath())) {
                return Optional.empty();
            }
            MediaType type = MediaTypeFactory.getMediaType(real.getFileName().toString())
                    .orElse(MediaType.APPLICATION_OCTET_STREAM);
            return Optional.of(new StoredFile(real, type));
        } catch (IOException | RuntimeException e) {
            log.warn("[FileStore][resolve] cannot serve {}: {}", url, e.getMessage());
            return Optional.empty();
        }
    }

    /**
     * {@code POST /v2/file/upload}: stores the file as {@code <uuid>.<ext>} in the upload directory, records it in
     * {@code file_metadata} and returns the uuid that later requests refer to.
     */
    public String upload(MultipartFile file) {
        if (file == null || file.isEmpty()) {
            throw LegacyApiException.badRequest(FILE_EMPTY);
        }
        String originalName = file.getOriginalFilename() == null ? "" : Paths.get(file.getOriginalFilename())
                .getFileName().toString();
        int dot = originalName.lastIndexOf('.');
        String extension = dot >= 0 ? originalName.substring(dot + 1) : "";
        if (BLOCKED_EXTENSIONS.contains(extension.toLowerCase(Locale.ROOT))) {
            throw LegacyApiException.badRequest(FILE_TYPE_NOT_ALLOWED);
        }
        String uuid = UUID.randomUUID().toString();
        try {
            Path dir = Paths.get(properties.files().uploadDir());
            Files.createDirectories(dir);
            try (InputStream in = file.getInputStream()) {
                Files.copy(in, dir.resolve(uuid + "." + extension), StandardCopyOption.REPLACE_EXISTING);
            }
        } catch (IOException e) {
            log.error("[FileStore][upload] {}", originalName, e);
            throw LegacyApiException.serverError(UPLOAD_FAILED);
        }
        jdbc.sql("INSERT INTO file_metadata (uuid, original_file_name, file_extension, upload_time) VALUES (?, ?, ?, ?)")
                .params(uuid, originalName, extension, Timestamp.valueOf(LocalDateTime.now()))
                .update();
        return uuid;
    }
}
