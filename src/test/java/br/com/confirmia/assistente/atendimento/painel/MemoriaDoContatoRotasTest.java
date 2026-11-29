package br.com.confirmia.assistente.atendimento.painel;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.context.TestPropertySource;

/**
 * CAM2.1, CAM2.2 e CAM2.3 pelas rotas (spec M, M2) com a chave ligada: ver, adicionar, corrigir e apagar fato, corrigir o nome, o sobre e o resumo, apagar tudo e ligar ou desligar
 * "Lembrar dos contatos" no número. Texto sensível dá 422 no campo; o 16º fato dá 409; conversa ou fato inexistente dá 404. O que a chave desligada faz está em
 * {@link MemoriaDoContatoChaveDesligadaRotasTest}; o isolamento entre clientes, em {@code MemoriaDoContatoEntreClientesTest}.
 */
@TestPropertySource(properties = "assistente.memoria-do-contato.ativo=true")
class MemoriaDoContatoRotasTest extends BaseDoPainelDoAtendimento {

	private long conversa;

	@BeforeEach
	void cenario() {
		conversa = conversaDoAtendimento(numA, CLI, "ia", "Ana");
	}

	private String base() {
		return "/conversas/" + conversa + "/memoria";
	}

	private String campo(Resp r) {
		return r.json().get("detail").get(0).get("loc").get(1).asString();
	}

	@Test
	void cam2_1_a_conversa_nova_nao_tem_memoria_e_mostra_a_chave_e_a_opcao_do_numero() {
		var r = get(base());
		assertThat(r.status()).isEqualTo(200);
		assertThat(chaves(r.json())).containsExactly("chave_ativa", "lembrar", "nome_preferido", "sobre", "resumo", "atualizado_em", "fatos");
		assertThat(r.json().get("chave_ativa").asBoolean()).isTrue();
		assertThat(r.json().get("lembrar").asBoolean()).isFalse();
		assertThat(r.json().get("fatos")).isEmpty();
		assertThat(r.json().get("sobre").asString()).isEmpty();
	}

	@Test
	void cam2_1_adicionar_corrigir_e_apagar_fato() {
		var criado = post(base() + "/fatos", "{\"texto\":\"  Prefere   terça  \"}");
		assertThat(criado.status()).as(criado.corpo()).isEqualTo(201);
		assertThat(chaves(criado.json())).containsExactly("id", "texto", "origem", "criado_em", "atualizado_em");
		assertThat(criado.json().get("texto").asString()).isEqualTo("Prefere terça");
		assertThat(criado.json().get("origem").asString()).isEqualTo("manual");
		long id = criado.json().get("id").asLong();
		var corrigido = put(base() + "/fatos/" + id, "{\"texto\":\"Prefere quarta\"}");
		assertThat(corrigido.status()).isEqualTo(200);
		assertThat(get(base()).json().get("fatos").get(0).get("texto").asString()).isEqualTo("Prefere quarta");
		assertThat(delete(base() + "/fatos/" + id).status()).isEqualTo(200);
		assertThat(get(base()).json().get("fatos")).isEmpty();
		assertThat(delete(base() + "/fatos/" + id).status()).as("já apagado").isEqualTo(404);
		assertThat(put(base() + "/fatos/" + id, "{\"texto\":\"x\"}").status()).isEqualTo(404);
	}

	@Test
	void cam1_2_texto_sensivel_vazio_ou_grande_da_422_no_campo_e_nada_e_gravado() {
		for (String ruim : new String[]{"Tem rosácea", "CPF 529.982.247-26", "É evangélica", "A filha tem 10 anos"}) {
			var r = post(base() + "/fatos", "{\"texto\":\"" + ruim + "\"}");
			assertThat(r.status()).as(ruim).isEqualTo(422);
			assertThat(campo(r)).isEqualTo("texto");
		}
		assertThat(post(base() + "/fatos", "{\"texto\":\"   \"}").status()).isEqualTo(422);
		assertThat(post(base() + "/fatos", "{\"texto\":\"" + "a".repeat(201) + "\"}").status()).isEqualTo(422);
		assertThat(post(base() + "/fatos", "{}").status()).isEqualTo(422);
		assertThat(post(base() + "/fatos", "{\"texto\":\"ok\",\"extra\":1}").status()).isEqualTo(422);
		assertThat(contar("memoria_fato", "")).isZero();
		var sobre = put(base(), "{\"sobre\":\"Está grávida\"}");
		assertThat(sobre.status()).isEqualTo(422);
		assertThat(campo(sobre)).isEqualTo("sobre");
		assertThat(campo(put(base(), "{\"resumo\":\"Tem diabetes\"}"))).isEqualTo("resumo");
		assertThat(campo(put(base(), "{\"nome_preferido\":\"Ana 2\"}"))).isEqualTo("nome_preferido");
		assertThat(put(base(), "{}").status()).isEqualTo(422);
	}

	@Test
	void cam2_1_o_16o_fato_da_409() {
		for (int i = 0; i < 15; i++) {
			assertThat(post(base() + "/fatos", "{\"texto\":\"Fato " + i + "\"}").status()).isEqualTo(201);
		}
		assertThat(post(base() + "/fatos", "{\"texto\":\"Mais um\"}").status()).isEqualTo(409);
		assertThat(contar("memoria_fato", "")).isEqualTo(15);
	}

	@Test
	void cam2_1_editar_nome_sobre_e_resumo() {
		var r = put(base(), "{\"nome_preferido\":\"Aninha\",\"sobre\":\"  Cliente antiga. \",\"resumo\":\"Veio em outubro.\"}");
		assertThat(r.status()).as(r.corpo()).isEqualTo(200);
		assertThat(r.json().get("nome_preferido").asString()).isEqualTo("Aninha");
		assertThat(r.json().get("sobre").asString()).isEqualTo("Cliente antiga.");
		assertThat(r.json().get("resumo").asString()).isEqualTo("Veio em outubro.");
		assertThat(r.json().get("atualizado_em").isNull()).isFalse();
		var so = put(base(), "{\"sobre\":\"Outra.\"}");
		assertThat(so.json().get("nome_preferido").asString()).as("o que não veio não muda").isEqualTo("Aninha");
		assertThat(put(base(), "{\"nome_preferido\":\"\"}").json().get("nome_preferido").isNull()).as("vazio tira o nome").isTrue();
	}

	@Test
	void cam2_2_apagar_memoria_deste_contato_remove_tudo() {
		post(base() + "/fatos", "{\"texto\":\"Prefere terça\"}");
		put(base(), "{\"nome_preferido\":\"Aninha\",\"sobre\":\"Cliente antiga.\",\"resumo\":\"Veio em outubro.\"}");
		assertThat(delete(base()).status()).isEqualTo(200);
		var r = get(base());
		assertThat(r.json().get("fatos")).isEmpty();
		assertThat(r.json().get("sobre").asString()).isEmpty();
		assertThat(r.json().get("resumo").asString()).isEmpty();
		assertThat(r.json().get("nome_preferido").isNull()).isTrue();
		assertThat(contar("memoria_fato", "")).isZero();
		assertThat(contar("memoria_contato", "sobre <> '' OR resumo <> '' OR nome_preferido IS NOT NULL")).isZero();
	}

	@Test
	void conversa_inexistente_e_404_em_todas_as_rotas_e_id_invalido_e_422() {
		String outra = "/conversas/999999/memoria";
		assertThat(get(outra).status()).isEqualTo(404);
		assertThat(put(outra, "{\"sobre\":\"x\"}").status()).isEqualTo(404);
		assertThat(delete(outra).status()).isEqualTo(404);
		assertThat(post(outra + "/fatos", "{\"texto\":\"x\"}").status()).isEqualTo(404);
		assertThat(put(outra + "/fatos/1", "{\"texto\":\"x\"}").status()).isEqualTo(404);
		assertThat(delete(outra + "/fatos/1").status()).isEqualTo(404);
		assertThat(get("/conversas/abc/memoria").status()).isEqualTo(422);
	}

	@Test
	void cam2_3_a_opcao_do_numero_liga_e_desliga() {
		var inicial = get("/numeros/" + numA + "/memoria");
		assertThat(chaves(inicial.json())).containsExactly("numero_id", "chave_ativa", "lembrar");
		assertThat(inicial.json().get("lembrar").asBoolean()).isFalse();
		assertThat(put("/numeros/" + numA + "/memoria", "{\"lembrar\":true}").json().get("lembrar").asBoolean()).isTrue();
		assertThat(get(base()).json().get("lembrar").asBoolean()).isTrue();
		assertThat(get("/numeros/" + numB + "/memoria").json().get("lembrar").asBoolean()).as("é por número").isFalse();
		assertThat(put("/numeros/" + numA + "/memoria", "{\"lembrar\":false}").json().get("lembrar").asBoolean()).isFalse();
		assertThat(put("/numeros/" + numA + "/memoria", "{}").status()).isEqualTo(422);
		assertThat(put("/numeros/" + numA + "/memoria", "{\"lembrar\":\"sim\"}").status()).isEqualTo(422);
		assertThat(put("/numeros/99999/memoria", "{\"lembrar\":true}").status()).isEqualTo(404);
		assertThat(get("/numeros/99999/memoria").status()).isEqualTo(404);
	}
}
