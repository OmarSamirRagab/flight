package com.odeysys.admin.file.controller;

import com.odeysys.common.file.FileResponses;
import com.odeysys.common.file.FileStore;
import lombok.RequiredArgsConstructor;
import org.springframework.core.io.Resource;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import java.util.Map;

/** Files of the admin forms; same paths as legacy. Only for logged-in users. */
@RestController
@RequiredArgsConstructor
public class FileController {

    private final FileStore files;

    /** The answer is the uuid a form sends back when it is saved. */
    @PostMapping("/file/upload")
    public Map<String, String> upload(@RequestParam("file") MultipartFile file) {
        return Map.of("uuid", files.upload(file));
    }

    @GetMapping("/download")
    public ResponseEntity<Resource> download(@RequestParam(required = false) String url) {
        return FileResponses.serve(files.find(url).or(() -> files.fallback("/fstore/not-found.jpg")), true);
    }
}
