final XiniConfig config = Xini.parse("""
        #xini 1
        unit Ticks: long { t = 1, sec = 20t }
        respawn = 3sec
        """);
try {
    return List.of(String.valueOf(config.getQuantity("respawn").count()));
} catch (final XiniTypeException exception) {
    return List.of(exception.code(), exception.getMessage());
}
