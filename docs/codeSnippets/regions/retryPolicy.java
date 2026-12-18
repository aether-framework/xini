final AtomicFileWriter writer = AtomicFileWriter.of(XiniFileStore.disk())
        .withRetries(8)
        .withInPlaceFallback(true);
return List.of(writer.retries(), writer.inPlaceFallback());
