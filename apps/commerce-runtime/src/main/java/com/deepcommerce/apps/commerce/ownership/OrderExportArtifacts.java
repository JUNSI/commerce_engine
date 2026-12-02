package com.deepcommerce.apps.commerce.ownership;

import java.io.IOException;
import java.io.InputStream;
import java.io.Writer;
import java.util.UUID;

/** Storage bound by deployment for both Commerce roles. A successful close seals the immutable UTF-8 artifact. */
public interface OrderExportArtifacts {
    Writer create(UUID attempt) throws IOException;

    InputStream open(UUID attempt) throws IOException;

    void discard(UUID attempt) throws IOException;
}
