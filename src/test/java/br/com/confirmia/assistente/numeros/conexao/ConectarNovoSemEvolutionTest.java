package br.com.confirmia.assistente.numeros.conexao;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

import br.com.confirmia.assistente.numeros.NumerosSemEvolution;

/** CA07.5 com a porta da Evolution fechada de verdade (conexao recusada): 502, nada gravado, nada em memoria. */
class ConectarNovoSemEvolutionTest extends NumerosSemEvolution {

	@Test
	void ca07_5_conexao_recusada_no_conectar_novo_da_502_e_nao_grava() {
		var r = post("/api/numeros/conectar-novo", corpoJson("instancia", "joao-vendas", "apelido", "J"));
		espera502(r, "evolution_indisponivel");
		assertThat(linha("joao-vendas")).isNull();
		assertThat(contarNumeros()).isEqualTo(1);
		assertThat(estadoDasConexoes.emCriacao("joao-vendas")).isFalse();
	}

	@Test
	void ca07_5_conexao_recusada_em_qr_e_reconectar_da_502_e_nao_muda_o_status() {
		long id = semearNumero("b");
		espera502(get("/api/numeros/" + id + "/qr"), "evolution_indisponivel");
		espera502(post("/api/numeros/" + id + "/reconectar", null), "evolution_indisponivel");
		assertThat(linha(id).get("status")).isEqualTo("desconhecido");
	}
}
