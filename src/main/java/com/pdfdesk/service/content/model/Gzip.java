package com.pdfdesk.service.content.model;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.zip.GZIPInputStream;
import java.util.zip.GZIPOutputStream;

public final class Gzip {
  private Gzip() {}

  public static byte[] compress(byte[] bytes) {
    ByteArrayOutputStream out = new ByteArrayOutputStream();
    try (GZIPOutputStream gzip = new GZIPOutputStream(out)) {
      gzip.write(bytes);
    } catch (IOException ex) {
      throw new UncheckedIOException(ex);
    }
    return out.toByteArray();
  }

  /** Stops at {@code maxBytes}, because a few KB can unpack to gigabytes. */
  public static byte[] decompress(byte[] compressed, int maxBytes) throws IOException {
    try (GZIPInputStream gzip = new GZIPInputStream(new ByteArrayInputStream(compressed))) {
      byte[] bytes = gzip.readNBytes(maxBytes + 1);
      if (bytes.length > maxBytes) {
        throw new IOException("More than " + maxBytes + " bytes uncompressed");
      }
      return bytes;
    }
  }
}
