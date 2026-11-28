package br.com.confirmia.assistente.base.seguranca;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * Rota do "Entrar com Google" que só existe com {@code assistente.conta.google.ativo} ligada (spec C, C4, D16, CAC.24): desligada, responde 404 "Not Found" antes de ler o corpo.
 * Ligada sem o client id e o segredo do Google, o controller também responde 404 (a função não existe sem credencial).
 */
@Documented
@Retention(RetentionPolicy.RUNTIME)
@Target(ElementType.METHOD)
public @interface SoComGoogleAtivo {
}
