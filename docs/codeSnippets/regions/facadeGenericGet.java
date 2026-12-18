final XiniConfig config = Xini.parse("#xini 1\nretry = 5\nstarted = 2026-01-02T03:04:05Z\n");
return List.of(config.get("retry", Short.class), config.get("started", java.time.Instant.class));
