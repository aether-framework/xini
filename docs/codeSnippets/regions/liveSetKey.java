final XiniKey<Integer> port = XiniKey.ofInt("server.port")
        .check(value -> value >= 1 && value <= 65_535, "be between 1 and 65535");
final XiniConfig config = Xini.parse("#xini 1\n[server]\nport = 8080\n");
config.set(port, 9090);
String refusal = "";
try {
    config.set(port, 70_000);
} catch (final XiniTypeException failure) {
    refusal = failure.code();
}
return List.of(config.get(port), refusal);
