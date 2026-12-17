package br.com.confirmia.assistente.base.equipe.leads;

import java.time.OffsetDateTime;
import java.util.Map;

import org.jspecify.annotations.Nullable;

/** Um lead do site, como a tela da equipe o lê (spec LD, LD1). */
public record Lead(long id, String nome, String whatsapp, String nicho, @Nullable String volume, String pagina, Map<String, String> campanha, String status,
		@Nullable String motivoPerda, @Nullable String nota, int envios, String politicaVersao, OffsetDateTime criadoEm, OffsetDateTime atualizadoEm,
		OffsetDateTime ultimoEnvioEm,
		@Nullable OffsetDateTime primeiroContatoEm, @Nullable Long atualizadoPor) {

	public static final String NOVO = "novo";
	public static final String EM_CONTATO = "em_contato";
	public static final String VIROU_CLIENTE = "virou_cliente";
	public static final String PERDIDO = "perdido";

	@Override
	public String toString() {
		return "Lead[" + id + "]";
	}
}
