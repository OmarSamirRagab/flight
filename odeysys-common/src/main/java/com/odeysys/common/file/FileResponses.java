package com.odeysys.common.file;

import com.odeysys.common.file.FileStore.StoredFile;
import org.springframework.core.io.FileSystemResource;
import org.springframework.core.io.Resource;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;

import java.util.Optional;

/** Sends a stored file to the browser. */
public final class FileResponses {

    private FileResponses() {
    }

    /** Legacy answered a missing file with 200 and an empty body when even the fallback image was missing. */
    public static ResponseEntity<Resource> serve(Optional<StoredFile> found, boolean inline) {
        if (found.isEmpty()) {
            return ResponseEntity.ok().build();
        }
        StoredFile file = found.get();
        String name = file.path().getFileName().toString();
        ContentDisposition disposition = (inline && !file.isActiveContent()
                ? ContentDisposition.inline() : ContentDisposition.attachment()).filename(name).build();
        return ResponseEntity.ok()
                .contentType(file.isActiveContent() ? MediaType.APPLICATION_OCTET_STREAM : file.mediaType())
                .header(HttpHeaders.CONTENT_DISPOSITION, disposition.toString())
                .header("X-Content-Type-Options", "nosniff")
                .body(new FileSystemResource(file.path()));
    }
}
