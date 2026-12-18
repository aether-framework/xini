final XiniSymbols symbols = XiniSymbols.builder()
        .define("PROFILE", "prod")
        .define("DEBUG")
        .overridable("DEBUG")
        .build();
return ((SymbolValue.Constant) symbols.find("PROFILE")).literal()
        + ":" + symbols.isOverridable("DEBUG");
