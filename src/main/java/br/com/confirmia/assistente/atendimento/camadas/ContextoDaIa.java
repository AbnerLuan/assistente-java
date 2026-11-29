package br.com.confirmia.assistente.atendimento.camadas;

import java.util.List;
import java.util.Map;

import org.jspecify.annotations.Nullable;

import br.com.confirmia.assistente.custos.RegistroDeUso.VersoesDaIa;

/**
 * O contexto fixo que a IA recebe de um número (spec I1): os blocos do {@code system}, exatamente como vão ao provedor, e as versões das camadas de onde saíram (regras
 * fixas e, se o número tem segmento com regras, o segmento e a versão dele).
 */
public record ContextoDaIa(List<Map<String, Object>> system, int regrasFixasVersao, @Nullable String segmento, @Nullable Integer segmentoVersao) {

	public VersoesDaIa versoes() {
		return new VersoesDaIa(regrasFixasVersao, segmento, segmentoVersao);
	}
}
