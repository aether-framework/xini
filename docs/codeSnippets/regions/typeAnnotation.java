final TypeRef annotation = TypeRef.mapOf(TypeRef.named("string"),
        TypeRef.qualified("app.base", "Ticks").optional());
return annotation.toString();
