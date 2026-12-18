@Test
@DisplayName("the configured port is used")
void usesConfiguredPort() {
    final XiniConfig config = Xini.parse("""
            [server]
            port = 9000
            """);

    assertEquals(9000, new Server(config).port());
}

@Test
@DisplayName("a remembered port is saved without touching the comment")
void savesRememberedPort() {
    final XiniMemoryFiles files = XiniMemoryFiles.of(Map.of("server.xini", """
            [server]
            port = 9000   ; default
            """));
    final XiniConfig config = Xini.load(XiniSource.memory(files, "server.xini"));

    new Server(config).rememberPort(9001);

    assertEquals("""
            [server]
            port = 9001   ; default
            """, files.text("server.xini"));
}

@Test
@DisplayName("an edit of the file is seen after a reload and reported to listeners")
void reloadsEditedFile() {
    final XiniMemoryFiles files = XiniMemoryFiles.of(Map.of("server.xini", "[server]\nport = 1\n"));
    final XiniConfig config = Xini.load(XiniSource.memory(files, "server.xini"));
    final List<Integer> seen = new ArrayList<>();
    config.onChange("server.port", change -> seen.add(change.current().getInt("server.port")));

    files.put("server.xini", "[server]\nport = 2\n");
    config.reload();

    assertEquals(List.of(2), seen);
}

@Test
@DisplayName("a wrong type is reported with its position")
void reportsWrongType() {
    final XiniLoadResult result = Xini.loader()
            .schema(XiniSchema.of(XiniKey.ofInt("server.port")))
            .tryLoad(XiniSource.text("server.xini", "#xini 1\n[server]\nport = \"x\"\n"));

    assertTrue(result.hasErrors());
    assertEquals(List.of("XINI5061"), result.codes());      // codes are API, wording is not
    assertEquals(3, result.diagnostics().getFirst().line());
    assertEquals(8, result.diagnostics().getFirst().column());   // the value, after "port = "
}
