try (XiniIsolation isolation = XiniIsolation.builder()
        .task(PricingTask.class)
        .build()) {
    final XiniConfig config = Xini.loader()
            .executor(isolation)
            .load(XiniSource.text("shop.xini", """
                    #xini 1
                    #scripts allow
                    script {
                      extern fn withTax(cents: long) -> long;
                    }
                    price: long = ${ host::withTax(1000) }
                    """));
    return config.getLong("price");   // 1190, computed in a worker process
}
