final XiniLoadResult result = Xini.loader()
        .checkDocumentation(true)
        .lint("broken-doc-link", XiniLintLevel.DENY)   // or by its code: "XINI0120"
        .tryLoad(file);
return result.hasErrors();                          // true: a broken link fails the load
