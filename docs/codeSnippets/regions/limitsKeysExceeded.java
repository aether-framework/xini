final XiniLoadResult result = Xini.loader()
        .limits(XiniLimits.defaults().withMaxKeys(2))
        .tryLoad(XiniSource.text("#xini 1\na = 1\nb = 2\nc = 3\n"));
return result.codes();
