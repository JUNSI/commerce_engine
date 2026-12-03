package com.deepcommerce.apps.commerce.ownership;

import java.io.IOException;
import java.io.InputStream;
import java.io.Writer;
import java.util.Objects;
import java.util.UUID;

/** Storage bound by deployment for both Commerce roles. A successful close seals the immutable UTF-8 artifact. */
public interface OrderExportArtifacts {
    Writer create(UUID attempt) throws IOException;

    /** Open a sealed object's stream and exact byte count from the same immutable version. */
    Download open(UUID attempt) throws IOException;

    void discard(UUID attempt) throws IOException;

    record Download(long bytes, InputStream contents) implements AutoCloseable {
        public Download {
            Objects.requireNonNull(contents, "contents");
            if (bytes < 0) {
                throw new IllegalArgumentException("Sealed artifact size is required");
            }
        }

        @Override
        public void close() throws IOException {
            contents.close();
        }
    }
}
