package br.com.confirmia.assistente.base.seguranca;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * A função e o nível que a rota exige (o catálogo de permissões.py). Rota de /api sem isto é 403. As rotas livres
 * (qualquer sessão) e as só do dono usam {@code funcao = CatalogoDePermissoes.LIVRE} ou {@code MASTER}, sem nível. A
 * subida confere a anotação contra o catálogo ({@link ValidadorDoCatalogo}).
 */
@Documented
@Retention(RetentionPolicy.RUNTIME)
@Target(ElementType.METHOD)
public @interface ExigePermissao {

	String funcao();

	String nivel() default "";
}
