package com.odeysys.portal.file.repository;

import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.sql.Timestamp;
import java.time.LocalDateTime;

/** Uploaded files ({@code file_metadata}), keyed by the uuid returned to the frontend. */
@Repository
@RequiredArgsConstructor
public class FileMetadataRepository {

    private final JdbcClient jdbc;

    /** Original name of an uploaded file, {@code null} when the uuid is unknown. */
    public String findOriginalFileName(String uuid) {
        return jdbc.sql("SELECT original_file_name FROM file_metadata WHERE uuid = ?")
                .param(uuid)
                .query(String.class)
                .optional().orElse(null);
    }

    public void insert(String uuid, String originalName, String extension) {
        jdbc.sql("INSERT INTO file_metadata (uuid, original_file_name, file_extension, upload_time) VALUES (?, ?, ?, ?)")
                .params(uuid, originalName, extension, Timestamp.valueOf(LocalDateTime.now()))
                .update();
    }
}
