final XiniLoader loader = Xini.loader().resources(LoadExamples.class).build();
final XiniConfig config = loader.load(XiniSource.text("root.xini",
        "#xini 1\n#include 'defaults.xini'\n"));
return config.getString("server.host");
