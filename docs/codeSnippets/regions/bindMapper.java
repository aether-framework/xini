final XiniConfig config = Xini.parse("#xini 1\n[server.tls]\nenabled = true\ncert = server.pem\n");
return config.section("server.tls").map(section ->
        new Tls(section.getBoolean("enabled"), section.getString("cert")));
