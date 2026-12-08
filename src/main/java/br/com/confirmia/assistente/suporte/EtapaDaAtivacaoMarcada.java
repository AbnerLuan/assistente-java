package br.com.confirmia.assistente.suporte;

import java.time.OffsetDateTime;
import java.time.format.DateTimeParseException;
import java.util.List;
import java.util.Set;

import org.jspecify.annotations.Nullable;

import br.com.confirmia.assistente.base.equipe.provisionamento.EtapasDaAtivacao;
import br.com.confirmia.assistente.base.erro.Erros;
import br.com.confirmia.assistente.base.erro.Pydantic;
import tools.jackson.databind.JsonNode;

/**
 * O corpo de {@code PUT /api/equipe/clientes/{id}/ativacao/etapas/{etapa}} (spec X, lote 2, DXL2.2): {@code estado} (falta, andamento ou feito) e, só na conversa de ativação,
 * {@code marcada_para} (data e hora com fuso, ou nulo). Campo extra é proibido (422, no padrão da ADR-005).
 */
record EtapaDaAtivacaoMarcada(String estado, @Nullable OffsetDateTime marcadaPara) {

	private static final Set<String> CAMPOS = Set.of("estado", "marcada_para");

	static @Nullable EtapaDaAtivacaoMarcada ler(JsonNode corpo, Erros erros, String etapa) {
		var base = Pydantic.loc("body");
		JsonNode objeto = Pydantic.objeto(erros, base, corpo);
		if (objeto == null) {
			return null;
		}
		int antes = erros.tamanho();
		String estado = null;
		if (objeto.has("estado")) {
			estado = Pydantic.literal(erros, Pydantic.loc(base, "estado"), objeto.get("estado"), EtapasDaAtivacao.ESTADOS);
		}
		else {
			Pydantic.faltando(erros, Pydantic.loc(base, "estado"));
		}
		OffsetDateTime marcada = null;
		JsonNode no = objeto.get("marcada_para");
		if (no != null && !no.isNull()) {
			List<Object> loc = Pydantic.loc(base, "marcada_para");
			if (!EtapasDaAtivacao.CONVERSA.equals(etapa)) {
				erros.adicionar(loc, "Value error, a data só vale na conversa de ativação");
			}
			else if (!no.isString()) {
				erros.adicionar(loc, "Input should be a valid datetime");
			}
			else {
				try {
					marcada = OffsetDateTime.parse(no.asString().strip());
				}
				catch (DateTimeParseException ilegivel) {
					erros.adicionar(loc, "Input should be a valid datetime with offset (AAAA-MM-DDTHH:MM:SS-03:00)");
				}
			}
		}
		Pydantic.extraProibido(erros, base, objeto, CAMPOS);
		if (erros.tamanho() > antes || estado == null) {
			return null;
		}
		// "falta" desfaz a marcação: a data combinada não sobra
		return new EtapaDaAtivacaoMarcada(estado, EtapasDaAtivacao.FALTA.equals(estado) ? null : marcada);
	}
}
