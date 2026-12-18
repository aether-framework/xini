final XiniConfig config = Xini.loader()
        .define("DEBUG", debug)
        .define("ENV", "production")
        .define("WORKERS", workers)
        .defineFromEnvironment("REGION")                  // only this variable, only when it is set
        .load(file);

return List.of(
        config.getString("log.level"),                    // info, unless DEBUG is true
        config.getInt("pool.size", 16),                   // 64 in production with at least 8 workers
        config.getString("app.environment"),              // production: ${ENV} is data, not a script
        config.entry("app.environment").isComputed());    // false
