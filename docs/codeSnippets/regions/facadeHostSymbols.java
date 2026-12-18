final XiniConfig config = Xini.loader()
        .define("ENV", "production")
        .define("WORKERS", 8)
        .load(XiniSource.text("""
                #xini 1
                #if ENV == "production" && WORKERS >= 8
                size = 64
                #else
                size = 1
                #endif
                """));
return config.getInt("size");
