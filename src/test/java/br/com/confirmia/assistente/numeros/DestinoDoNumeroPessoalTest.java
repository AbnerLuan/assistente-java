package br.com.confirmia.assistente.numeros;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Map;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/** CA02.6 no PESSOAL: os tipos de destino são AGENTE e SERVICO (validar_destino, rotas.py:1345-1368). */
class DestinoDoNumeroPessoalTest extends NumerosComEvolution {

	private static String destino(Object... pares) {
		return corpoJson(pares);
	}

	private void cadastrarComDestino(String destinoJson, int statusEsperado, String detail) {
		var r = post("/api/numeros", "{\"instancia\":\"b\",\"apelido\":\"B\",\"destino_padrao\":" + destinoJson + "}");
		if (detail == null) {
			assertThat(status(r)).as(texto(r)).isEqualTo(statusEsperado);
		}
		else {
			espera(r, statusEsperado, detail);
			assertThat(linha("b")).as("nada gravado").isNull();
			assertThat(evo.pedidos()).as("nem a Evolution chamada").isEmpty();
		}
	}

	@Test
	void ca02_6_cadastrar_com_agente_ativo_grava_as_3_colunas_e_devolve_o_destino() {
		long agente = semearAgente(1);
		var r = post("/api/numeros", "{\"instancia\":\"b\",\"apelido\":\"B\",\"destino_padrao\":"
				+ destino("tipo", "AGENTE", "id", agente) + "}");
		assertThat(status(r)).as(texto(r)).isEqualTo(201);
		var d = corpo(r).get("destino_padrao");
		assertThat(d.propertyNames()).containsExactlyInAnyOrder("tipo", "id", "modulo");
		assertThat(d.get("tipo").asString()).isEqualTo("AGENTE");
		assertThat(d.get("id").asLong()).isEqualTo(agente);
		assertThat(d.get("modulo").isNull()).isTrue();
		var linha = linha("b");
		assertThat(linha).containsEntry("destino_padrao_tipo", "AGENTE");
		assertThat(((Number) linha.get("destino_padrao_id")).longValue()).isEqualTo(agente);
		assertThat(linha.get("destino_padrao_modulo")).isNull();
		// port: test_post_numero_destino_padrao
	}

	@Test
	void ca02_6_cadastrar_com_servico_ativo_grava() {
		long servico = semearServico(1);
		cadastrarComDestino(destino("tipo", "SERVICO", "id", servico), 201, null);
		assertThat(linha("b")).containsEntry("destino_padrao_tipo", "SERVICO");
	}

	@ParameterizedTest
	@ValueSource(strings = {"XPTO", "agente", "Agente", "", "MODULO", "servico"})
	void ca02_6_tipo_desconhecido_da_422_com_a_lista_de_tipos_do_perfil(String tipo) {
		cadastrarComDestino(destino("tipo", tipo, "id", 1), 422,
				"Tipo de destino desconhecido: " + tipo + ". Existem: ['AGENTE', 'SERVICO']");
		// port: test_post_numero_destino_padrao_invalido
	}

	@Test
	void ca02_6_destino_com_id_que_nao_existe_da_422() {
		cadastrarComDestino(destino("tipo", "AGENTE", "id", 987654), 422, "AGENTE 987654 não existe");
		cadastrarComDestino(destino("tipo", "SERVICO", "id", 987654), 422, "SERVICO 987654 não existe");
		cadastrarComDestino(destino("tipo", "AGENTE", "id", MAIOR_INTEGER), 422,
				"AGENTE " + MAIOR_INTEGER + " não existe");
	}

	@Test
	void ca02_6_destino_sem_id_ou_com_modulo_indevido_da_422() {
		cadastrarComDestino(destino("tipo", "AGENTE"), 422, "O destino AGENTE precisa do id");
		long agente = semearAgente(1);
		cadastrarComDestino(destino("tipo", "AGENTE", "id", agente, "modulo", "atendimento"), 422,
				"O destino AGENTE não leva módulo");
		cadastrarComDestino(destino("tipo", "SERVICO", "modulo", "x"), 422, "O destino SERVICO não leva módulo");
	}

	@Test
	void ca02_6_destino_inativo_da_409() {
		long agente = semearAgente(0);
		long servico = semearServico(0);
		cadastrarComDestino(destino("tipo", "AGENTE", "id", agente), 409,
				"AGENTE " + agente + " está inativo: ative-o antes de apontar uma conversa para ele");
		cadastrarComDestino(destino("tipo", "SERVICO", "id", servico), 409,
				"SERVICO " + servico + " está inativo: ative-o antes de apontar uma conversa para ele");
		// port: test_post_numero_destino_padrao_inativo_409
	}

	@Test
	void ca02_6_destino_com_id_como_texto_numerico_da_422_e_com_inteiro_e_aceito() {
		// FI-1, regra 1: o texto não vira inteiro
		long agente = semearAgente(1);
		cadastrarComDestino("{\"tipo\":\"AGENTE\",\"id\":\"" + agente + "\"}", 422, null);
		assertThat(linha("b")).isNull();
		cadastrarComDestino("{\"tipo\":\"AGENTE\",\"id\":" + agente + "}", 201, null);
		assertThat(corpo(get("/api/numeros")).get(1).get("destino_padrao").get("id").asLong()).isEqualTo(agente);
	}

	@Test
	void ca02_6_destino_malformado_da_422_e_nao_grava() {
		for (String d : new String[]{"[]", "\"AGENTE\"", "{\"tipo\":null}", "{\"id\":1}", "{\"tipo\":\"AGENTE\",\"id\":1.5}",
				"{\"tipo\":\"AGENTE\",\"id\":0}", "{\"tipo\":\"AGENTE\",\"id\":-3}"}) {
			cadastrarComDestino(d, 422, null);
			assertThat(linha("b")).as(d).isNull();
		}
		assertThat(evo.pedidos()).isEmpty();
	}

	// --- PATCH ---

	@Test
	void ca02_6_patch_troca_o_destino_e_null_limpa_as_3_colunas() {
		long agente = semearAgente(1);
		long servico = semearServico(1);
		long id = semearNumero("b");
		var r = patch(id, corpoJson("destino_padrao", Map.of("tipo", "AGENTE", "id", agente)));
		assertThat(status(r)).as(texto(r)).isEqualTo(200);
		assertThat(corpo(r).get("destino_padrao").get("tipo").asString()).isEqualTo("AGENTE");
		r = patch(id, corpoJson("destino_padrao", Map.of("tipo", "SERVICO", "id", servico)));
		assertThat(corpo(r).get("destino_padrao").get("tipo").asString()).isEqualTo("SERVICO");
		assertThat(linha(id)).containsEntry("destino_padrao_tipo", "SERVICO");
		// um PATCH sem destino_padrao não mexe nele
		patch(id, corpoJson("apelido", "Outro"));
		assertThat(linha(id)).containsEntry("destino_padrao_tipo", "SERVICO");
		// null limpa
		r = patch(id, "{\"destino_padrao\":null}");
		assertThat(status(r)).isEqualTo(200);
		assertThat(corpo(r).get("destino_padrao").isNull()).isTrue();
		assertThat(corpo(r).get("apelido").asString()).isEqualTo("Outro");
		var linha = linha(id);
		assertThat(linha.get("destino_padrao_tipo")).isNull();
		assertThat(linha.get("destino_padrao_id")).isNull();
		assertThat(linha.get("destino_padrao_modulo")).isNull();
		// port: test_patch_numero_ok
	}

	@Test
	void ca02_6_patch_com_destino_invalido_da_422_ou_409_e_nao_muda_nenhum_campo() {
		long agenteInativo = semearAgente(0);
		long id = semearNumero("b");
		var antes = linha(id);
		var r = patch(id, "{\"apelido\":\"Muda\",\"ativo\":false,\"destino_padrao\":{\"tipo\":\"XPTO\",\"id\":1}}");
		espera(r, 422, "Tipo de destino desconhecido: XPTO. Existem: ['AGENTE', 'SERVICO']");
		r = patch(id, "{\"apelido\":\"Muda\",\"destino_padrao\":{\"tipo\":\"AGENTE\",\"id\":" + agenteInativo + "}}");
		espera(r, 409, "AGENTE " + agenteInativo + " está inativo: ative-o antes de apontar uma conversa para ele");
		assertThat(linha(id)).isEqualTo(antes);
	}

	@Test
	void ca02_6_o_404_do_numero_vem_antes_da_validacao_do_destino() {
		espera(patch(987654, "{\"destino_padrao\":{\"tipo\":\"XPTO\"}}"), 404, "Número não encontrado");
	}
}
