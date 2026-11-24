package br.com.confirmia.assistente.base.config;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

import org.springframework.context.annotation.Conditional;

/**
 * O bean só existe no perfil ATENDIMENTO (spec 12a, D9): no PESSOAL o módulo do atendimento nem é importado no Python
 * (modulos/__init__.py:24-27), então nenhum bean de {@code atendimento/} sobe lá. Lê {@code assistente.perfil} como o {@link Perfil}
 * (com o strip do Python: {@code PERFIL=" ATENDIMENTO "} vale ATENDIMENTO), pela {@link SoNoPerfil.Atendimento}; um
 * {@code @ConditionalOnProperty(havingValue = "ATENDIMENTO")} compararia o texto cru e perderia o valor com espaços.
 */
@Documented
@Retention(RetentionPolicy.RUNTIME)
@Target({ElementType.TYPE, ElementType.METHOD})
@Conditional(SoNoPerfil.Atendimento.class)
public @interface NoPerfilAtendimento {
}
