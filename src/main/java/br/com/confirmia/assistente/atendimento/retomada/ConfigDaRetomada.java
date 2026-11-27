package br.com.confirmia.assistente.atendimento.retomada;

import java.util.List;

import org.jspecify.annotations.Nullable;

/**
 * A retomada de um número (D3): o que a clínica configura ({@code ligada}, as tentativas, a janela e os dias da semana) e o que o freio guarda
 * ({@code proximoEnvioEm}, {@code falhasSeguidas}, {@code pausadaPor}). {@code diasDaSemana} usa as chaves do horário comercial (seg a dom).
 */
public record ConfigDaRetomada(boolean ligada, List<TentativaDaRetomada> tentativas, String janelaInicio, String janelaFim,
		List<String> diasDaSemana, @Nullable String proximoEnvioEm, int falhasSeguidas, @Nullable String pausadaPor, @Nullable String pausadaEm,
		@Nullable String ligadaEm, @Nullable String liberadaEm, @Nullable String atualizadoEm) {

	public static final String JANELA_INICIO_PADRAO = "09:00";
	public static final String JANELA_FIM_PADRAO = "19:00";
	public static final List<String> DIAS_PADRAO = List.of("seg", "ter", "qua", "qui", "sex", "sab");

	/** O número sem linha: retomada desligada, com a janela e os dias padrão. */
	public static ConfigDaRetomada padrao() {
		return new ConfigDaRetomada(false, List.of(), JANELA_INICIO_PADRAO, JANELA_FIM_PADRAO, DIAS_PADRAO, null, 0, null, null, null, null, null);
	}
}
