package br.com.confirmia.assistente.base.teste;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/** O cliente em que o teste roda (spec F2a, {@link ClienteDoTeste}); sem a anotação, o cliente 1 (o da instalação). Vale na classe ou no método. */
@Documented
@Retention(RetentionPolicy.RUNTIME)
@Target({ElementType.TYPE, ElementType.METHOD})
public @interface ComoCliente {

	long value();
}
