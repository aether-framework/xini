public record PluginSettings(@NotNull String name, int priority, @NotNull @Unmodifiable List<String> depends) {
}
