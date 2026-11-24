package br.com.confirmia.assistente.base.seguranca;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/** Rota que só existe no perfil ATENDIMENTO: no PESSOAL responde 404 "Not Found" antes do token e da permissão. */
@Documented
@Retention(RetentionPolicy.RUNTIME)
@Target(ElementType.METHOD)
public @interface SoNoAtendimento {
}
