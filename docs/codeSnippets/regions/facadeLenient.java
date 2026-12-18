final XiniLenient values = Xini.load(XiniSource.text("app.ini",
        "zip = 007\nport = \"8080\"\nflag = On\ntimeout = 30S\n")).lenient();
return List.of(values.getInt("zip"), values.getInt("port"), values.getBoolean("flag"),
        values.getDuration("timeout"));
