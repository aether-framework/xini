return request -> request.path().equals(XiniPath.of("server", "port"))
        ? XiniWriteDecision.refuse("the host owns the server port")
        : XiniWriteDecision.proceed();
