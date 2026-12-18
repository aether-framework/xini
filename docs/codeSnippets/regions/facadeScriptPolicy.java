final ScriptPolicy policy = ScriptPolicy.allow()
        .function(HostSignature.of("twice", FunctionResultType.of(XiniType.LONG), XiniType.LONG),
                call -> HostResult.of(XiniValue.of(call.getLong(0) * 2L)))
        .build();
final XiniConfig config = Xini.loader().scripts(policy).load(XiniSource.text("""
        #xini 1
        #scripts allow
        script {
          extern fn twice(x: long) -> long;
        }
        base: long = 21
        doubled: long = ${ host::twice(self.base) }
        """));
return config.getLong("doubled");
