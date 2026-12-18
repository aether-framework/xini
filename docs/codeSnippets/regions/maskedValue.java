final XiniValue.Secret secret = XiniValue.secret(XiniValue.of("hunter2"));
return List.of(secret.toString(), secret.text(), secret.type().name());
