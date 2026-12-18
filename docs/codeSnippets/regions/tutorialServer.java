public record Server(@NotNull String host, int port, int maxPlayers,
                     @NotNull Tls tls) {
}
