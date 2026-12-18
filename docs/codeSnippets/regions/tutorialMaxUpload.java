public static long maxUpload(@NotNull final Path configDir) {
    final XiniConfig config = Xini.load(configDir.resolve("server.xini"));
    return config.getSize("server.max_upload");
}
