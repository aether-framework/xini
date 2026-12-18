try {
    return List.of(String.valueOf(config.getInt("limit")));
} catch (final XiniScriptFailedException exception) {
    return List.of(exception.code(), exception.path().toString());
}
