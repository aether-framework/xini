final XiniConfig config = Xini.loader().scripts(ScriptMode.TEXT).load(XiniSource.text("app.xini",
        "#xini 1\n#scripts text\nbase: int = 2\nd: int = ${ self.base * 2 }\n"));
return List.of(config.toMap(XiniExport.Computed.OMIT), config.toMap(XiniExport.Computed.SOURCE));
