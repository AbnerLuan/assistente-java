package br.com.confirmia.assistente.base.seguranca;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/** Rota que dispensa token e permissão (ex.: o redirect de barra final, que no FastAPI vem antes das dependências). */
@Documented
@Retention(RetentionPolicy.RUNTIME)
@Target(ElementType.METHOD)
public @interface SemSessao {
}
