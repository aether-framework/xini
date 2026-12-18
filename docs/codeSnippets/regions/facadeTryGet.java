final XiniResult<Integer> workers = config.tryGet("server.workers", Integer.class);
return workers.hasErrors() ? 4 : workers.valueOrThrow();
