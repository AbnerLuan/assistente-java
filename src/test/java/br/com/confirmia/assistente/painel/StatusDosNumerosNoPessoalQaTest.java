package br.com.confirmia.assistente.painel;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

/** QA do lote 4 (CAX14.4): no PESSOAL o status segue só com as duas chaves de sempre em "numeros". */
class StatusDosNumerosNoPessoalQaTest extends BaseDePainel {

	@Test
	void cax14_4_qa_pessoal_nao_ganha_a_chave_desativados() {
		numero("pessoal-a", "A", 1, 1, "conectado");
		numero("pessoal-b", "B", 0, 0, "conectado");
		var n = corpo(obter("/api/status", tokenDoDono())).get("numeros");
		assertThat(chaves(n)).containsExactlyInAnyOrder("conectados", "ativos");
		assertThat(n.get("desativados")).isNull();
	}
}
