final Path file = directory.resolve("server.ini");
Files.writeString(file, "[server]\nport = 8080\n", StandardCharsets.UTF_8);
final WriteOutcome outcome = AtomicFileWriter.of(XiniFileStore.disk())
        .write(file, "[server]\nport = 9090\n".getBytes(StandardCharsets.UTF_8));
return outcome.status() == WriteOutcome.Status.WRITTEN;
