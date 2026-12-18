public record Tls(boolean enabled, @NotNull String cert) {
}

public record Server(@NotNull String host,
                     int port,
                     int maxPlayers,
                     @NotNull Tls tls,
                     @NotNull Optional<String> motd) {
}
