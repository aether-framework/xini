final XiniLoader loader = Xini.loader()
        .scripts(ScriptMode.DENY)
        .scriptsForModule("app.main", ScriptMode.TEXT)
        .build();
return loader.toString().contains("scripts=DENY")
        && loader.toString().contains("scriptsForModule=1");
