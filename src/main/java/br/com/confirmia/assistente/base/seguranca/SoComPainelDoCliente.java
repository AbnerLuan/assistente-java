package br.com.confirmia.assistente.base.seguranca;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/** Rota que só existe com a chave do painel do cliente ligada (spec P, CAP.1): desligada, responde 404 "Not Found" depois do token e antes da permissão. */
@Documented
@Retention(RetentionPolicy.RUNTIME)
@Target(ElementType.METHOD)
public @interface SoComPainelDoCliente {

	/** Também só existe para cliente que não é o da instalação (D3: a operação fica em {@code operacao}): para ele, 404 antes da permissão, qualquer que seja a função dele. */
	boolean foraDaInstalacao() default false;
}
