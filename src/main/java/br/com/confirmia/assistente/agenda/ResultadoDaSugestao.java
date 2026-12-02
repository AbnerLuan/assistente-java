package br.com.confirmia.assistente.agenda;

import java.util.List;

import org.jspecify.annotations.Nullable;

/** Os nomes de serviço sugeridos a partir da base da IA; {@code motivo} é {@code sem_servicos_na_base} quando a base não tem a seção "Serviços e preços" (nada foi sugerido). */
public record ResultadoDaSugestao(List<String> nomes, @Nullable String motivo) {

	public static final String SEM_SERVICOS_NA_BASE = "sem_servicos_na_base";
}
