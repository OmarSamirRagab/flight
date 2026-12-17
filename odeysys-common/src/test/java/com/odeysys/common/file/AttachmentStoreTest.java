package com.odeysys.common.file;

import com.odeysys.common.error.legacy.LegacyApiException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class AttachmentStoreTest {

    private static final String FIRST = "00000000-0000-0000-0000-000000000001";
    private static final String SECOND = "00000000-0000-0000-0000-000000000002";

    @TempDir
    private Path temp;

    private final FileMetadataRepository metadata = mock(FileMetadataRepository.class);
    private AttachmentStore store;
    private String directory;

    @BeforeEach
    void createStore() {
        FileLocations locations = new FileLocations(temp.resolve("root").toString(), temp.resolve("uploads").toString(), "/fstore/org/");
        store = new AttachmentStore(locations, metadata, new FileStore(locations, metadata));
        LocalDate today = LocalDate.now();
        directory = "/fstore/org/receipts/%d/%02d/7/".formatted(today.getYear(), today.getMonthValue());
    }

    private void upload(String uuid, String name, String content) throws IOException {
        when(metadata.findOriginalFileName(uuid)).thenReturn(name);
        Files.createDirectories(temp.resolve("uploads"));
        Files.writeString(temp.resolve("uploads").resolve(uuid + name.substring(name.lastIndexOf('.'))), content);
    }

    private String read(String path) throws IOException {
        return Files.readString(temp.resolve("root").resolve(path.substring(1)));
    }

    @Test
    void keepsAnotherFileWithTheSameName() throws IOException {
        upload(FIRST, "receipt.jpg", "first");
        upload(SECOND, "receipt.jpg", "second");
        String first = store.store(FIRST, "receipts", "7");
        String second = store.store(SECOND, "receipts", "7");

        assertThat(first).isEqualTo(directory + "receipt.jpg");
        assertThat(second).matches(directory + "receipt-[0-9a-f]{8}\\.jpg");
        assertThat(read(first)).isEqualTo("first");
        assertThat(read(second)).isEqualTo("second");
        // a form that sends back what it loaded keeps the file as it is
        assertThat(store.store(first, "receipts", "7")).isEqualTo(first);
        assertThat(read(first)).isEqualTo("first");
    }

    @Test
    void refusesUnknownFilesAndPathsOutsideTheStore() throws IOException {
        upload(FIRST, "page.html", "x");
        upload(SECOND, "a.pdf", "x");
        Files.createDirectories(temp.resolve("root"));
        Files.writeString(temp.resolve("root/secret.txt"), "x");
        assertThatThrownBy(() -> store.store(FIRST, "receipts", "7")).isInstanceOf(LegacyApiException.class);
        assertThatThrownBy(() -> store.store("/fstore/../secret.txt", "receipts", "7")).isInstanceOf(LegacyApiException.class);
        assertThatThrownBy(() -> store.store("00000000-0000-0000-0000-000000000003", "receipts", "7"))
                .isInstanceOf(LegacyApiException.class);
        assertThatThrownBy(() -> store.store(SECOND, "../../../../..", "7")).isInstanceOf(LegacyApiException.class);
    }
}
