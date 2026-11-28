package br.com.confirmia.assistente.base.seguranca;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * Rota pública do cadastro que só existe com {@code assistente.conta.cadastro-aberto} ligada (spec C, C2, D16): desligada, responde 404 "Not Found" antes de ler o corpo, e a produção segue
 * idêntica. {@code GET /api/conta/config} não usa: a tela precisa saber que o cadastro está fechado.
 */
@Documented
@Retention(RetentionPolicy.RUNTIME)
@Target(ElementType.METHOD)
public @interface SoComCadastroAberto {
}
