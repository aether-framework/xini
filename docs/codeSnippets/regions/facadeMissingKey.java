try {
    config.getString("server.prot");
    return List.of("present");
} catch (final XiniMissingKeyException exception) {
    return List.of(exception.code(), exception.suggestion() == null ? "" : exception.suggestion());
}
