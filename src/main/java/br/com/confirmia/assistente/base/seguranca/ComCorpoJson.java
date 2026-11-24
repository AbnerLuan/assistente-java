package br.com.confirmia.assistente.base.seguranca;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * Rota de escrita com corpo JSON (o parâmetro de corpo do FastAPI). O {@link SessaoInterceptor} lê o corpo e barra o
 * JSON malformado antes do token; o controller valida o modelo com {@code Pydantic.corpoJson(request, erros)}.
 */
@Documented
@Retention(RetentionPolicy.RUNTIME)
@Target(ElementType.METHOD)
public @interface ComCorpoJson {
}
