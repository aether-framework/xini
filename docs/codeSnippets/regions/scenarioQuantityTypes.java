public record Ticks(long count) {
}

public record Rules(@NotNull Ticks respawn, @NotNull Ticks payday, @NotNull XiniQuantity grace) {
}
