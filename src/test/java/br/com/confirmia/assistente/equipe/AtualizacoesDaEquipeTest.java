package br.com.confirmia.assistente.equipe;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

import br.com.confirmia.assistente.base.teste.BaseDaConta;

/**
 * Spec H: a rota da equipe devolve as entradas do arquivo da imagem já separadas (CAH.1, CAH.3) e só a equipe a abre (CAH.5).
 */
class AtualizacoesDaEquipeTest extends BaseDaConta {

	private static final String ROTA = "/api/equipe/atualizacoes";

	@Test
	void cah1_a_equipe_recebe_as_entradas_separadas_da_mais_recente_para_a_mais_antiga() {
		var r = obter(ROTA, tokenDaEquipe());
		assertThat(status(r)).as(texto(r)).isEqualTo(200);
		var lista = corpo(r).get("atualizacoes");
		assertThat(lista.size()).isGreaterThan(1);
		var topo = lista.get(0);
		assertThat(topo.propertyNames()).containsExactly("data", "titulo", "para", "linhas", "o_que_fazer", "pr", "numero");
		assertThat(topo.get("data").asString()).matches("[0-9]{4}-[0-9]{2}-[0-9]{2}");
		assertThat(topo.get("titulo").asString()).isNotBlank();
		assertThat(topo.get("para").isArray()).isTrue();
		assertThat(topo.get("linhas").size()).isBetween(1, 4);
		assertThat(topo.get("numero").asInt()).isEqualTo(lista.size());
		assertThat(lista.get(lista.size() - 1).get("numero").asInt()).isEqualTo(1);
		for (int i = 1; i < lista.size(); i++) {
			assertThat(lista.get(i).get("numero").asInt()).isEqualTo(lista.get(i - 1).get("numero").asInt() - 1);
			assertThat(lista.get(i).get("data").asString()).isLessThanOrEqualTo(lista.get(i - 1).get("data").asString());
		}
	}

	@Test
	void cah5_so_a_equipe_abre_a_rota() {
		var ativo = criarCliente("Clínica Ativa", "ativa@exemplo.com.br");
		liberarDaTrocaDeSenha(ativo);
		var acesso = enviar("POST", "/api/equipe/clientes/" + ativo.clienteId() + "/acesso", tokenDaEquipe(),
				json("modo", "ver", "motivo", "suporte do teste"));
		assertThat(status(acesso)).isEqualTo(201);
		for (String token : new String[]{tokenDoUsuarioNoCliente(ativo.usuarioId()), corpo(acesso).get("token").asString()}) {
			assertThat(status(obter(ROTA, token))).isEqualTo(403);
		}
		assertThat(status(obter(ROTA, null))).isEqualTo(401);
	}
}
