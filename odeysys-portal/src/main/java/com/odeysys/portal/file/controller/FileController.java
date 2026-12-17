package com.odeysys.portal.file.controller;

import com.odeysys.portal.auth.model.PortalSessionUser;
import com.odeysys.common.file.FileResponses;
import com.odeysys.common.file.FileStore;
import com.odeysys.common.file.FileStore.StoredFile;
import lombok.RequiredArgsConstructor;
import org.springframework.core.io.Resource;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import java.util.Map;
import java.util.Optional;

/**
 * File endpoints the frontend uses as image sources and download links; same paths and fallbacks as legacy.
 * <ul>
 *   <li>{@code GET /downloadPortalFile?url=} — public for images (login-page promotions, airline logos); other files
 *       need a logged-in agent (legacy served every file publicly).</li>
 *   <li>{@code GET /download?url=} — logged-in agents only, as legacy.</li>
 *   <li>{@code GET /v2/cms/file?url=} — public CMS images.</li>
 *   <li>{@code POST /v2/file/upload} — logged-in agents.</li>
 * </ul>
 */
@RestController
@RequiredArgsConstructor
public class FileController {

    private final FileStore fileStore;

    @GetMapping("/downloadPortalFile")
    public ResponseEntity<Resource> downloadPortalFile(@RequestParam(required = false) String url,
                                                       @AuthenticationPrincipal PortalSessionUser agent) {
        Optional<StoredFile> file = fileStore.find(url).or(() -> fileStore.fallback("/fstore/default.jpg"));
        if (file.isPresent() && agent == null && !file.get().isImage()) {
            return ResponseEntity.status(HttpStatus.FORBIDDEN).build();
        }
        return FileResponses.serve(file, false);
    }

    @GetMapping("/download")
    public ResponseEntity<Resource> download(@RequestParam(required = false) String url) {
        return FileResponses.serve(fileStore.find(url).or(() -> fileStore.fallback("/fstore/not-found.jpg")), true);
    }

    @GetMapping("/v2/cms/file")
    public ResponseEntity<?> cmsFile(@RequestParam(required = false) String url) {
        if (url == null || url.isBlank() || !url.replace('\\', '/').startsWith("/fstore/cms/")) {
            return ResponseEntity.status(HttpStatus.FORBIDDEN).body("Invalid file path");
        }
        return FileResponses.serve(fileStore.findCms(url).or(() -> fileStore.fallback("/fstore/cms/not_found.webp")), true);
    }

    @PostMapping("/v2/file/upload")
    public Map<String, String> upload(@RequestParam("file") MultipartFile file) {
        return Map.of("uuid", fileStore.upload(file));
    }
}
