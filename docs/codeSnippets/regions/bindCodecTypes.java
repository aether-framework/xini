public record PortRange(int first, int last) {
}

public record RangeServer(@NotNull PortRange range) {
}
