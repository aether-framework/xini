try (XiniIsolation isolation = XiniIsolation.builder()
        .settings(IsolationSettings.defaults().withWorkers(1))
        .build()) {
    final XiniConfig config = Xini.loader()
            .executor(isolation)
            .build()
            .load(XiniSource.text("app.xini", "#xini 1\n#scripts allow\nport: int = 8080\n"
                    + "next: int = ${ self.port + 1 }\n"));
    return config.getInt("next");   // 8081, computed in a worker process
}
