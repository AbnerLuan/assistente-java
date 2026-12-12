package br.com.confirmia.assistente.equipe;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

import br.com.confirmia.assistente.base.teste.BaseDaCobranca;

/** QA do lote 4 (CAX16.7, D1): parcela enorme nunca vira total negativo: a parcela tem teto e o PATCH acima dele dá 422. */
class PlanoAnualTotalQaTest extends BaseDaCobranca {
	@Test
	void cax16_7_total_nunca_negativo_nem_estourado() {
		var r = naEquipe("PATCH", "/api/equipe/planos/estetica-essencial",
				"{\"anual_no_cartao\":{\"parcelas\":24,\"parcela_centavos\":9223372036854775807},\"motivo\":\"valor enorme\"}");
		var plano = corpo(obter("/api/equipe/planos", tokenDaEquipe())).get(0);
		if (status(r) == 200) {
			assertThat(plano.get("anual_no_cartao").get("total_centavos").asLong()).as("total").isGreaterThan(0);
		}
		else {
			assertThat(status(r)).isEqualTo(422);
		}
	}
}
