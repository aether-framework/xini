public enum Speed {
    VERY_FAST,
    SLOW
}

public record Game(@NotNull Speed mode) {
}
