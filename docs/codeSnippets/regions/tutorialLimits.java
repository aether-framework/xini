@NotNull
private static List<Object> limits(@NotNull final XiniSection limits) {
    final int chat = limits.getInt("chat_per_minute");
    final Duration idle = limits.getDuration("idle_kick");
    return List.of(chat, idle);
}
