final XiniLoader loader = Xini.loader().build();
return List.of(loader.load(XiniSource.text("a.ini", "k = one\n")).getString("k"),
        loader.load(XiniSource.text("b.ini", "k = two\n")).getString("k"));
