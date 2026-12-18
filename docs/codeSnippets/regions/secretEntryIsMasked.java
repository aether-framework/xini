final XiniValue secret = XiniValue.secret(XiniValue.of("value"));
return secret.text().equals(XiniValue.MASK);
