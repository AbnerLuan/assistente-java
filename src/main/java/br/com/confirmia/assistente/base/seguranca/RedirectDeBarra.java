package br.com.confirmia.assistente.base.seguranca;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * O redirect 307 de barra final do FastAPI (redirect_slashes), que vem antes de qualquer dependência. Só ele pode ser
 * {@link SemSessao} com caminho terminado em "/" fora do catálogo; o {@code ValidadorDoCatalogo} recusa qualquer outra rota assim.
 */
@Documented
@Retention(RetentionPolicy.RUNTIME)
@Target(ElementType.METHOD)
public @interface RedirectDeBarra {
}
