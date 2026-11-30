package br.com.confirmia.assistente.atendimento.painel;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * CAG3.3, CAG3.5 e CAG3.7 (spec G, G3): as rotas dos números que a IA não responde e da configuração da conversa. O número inválido ou repetido dá 422 no campo e nada é gravado; a configuração
 * da conversa ("IA responde" e apelido) grava na mesma lista; "Devolver para a IA" (o estado da conversa) volta de humano para ia. O isolamento entre clientes está em
 * {@code ContatosIgnoradosEntreClientesTest}; a classificação de cada rota, em {@code rotas-entre-clientes.json}.
 */
class IgnoradosDaIaRotasTest extends BaseDoPainelDoAtendimento {

	private Resp incluir(long numero, String corpo) {
		return post("/numeros/" + numero + "/ignorados", corpo);
	}

	private List<String> contatos(long numero) {
		var r = get("/numeros/" + numero + "/ignorados");
		assertThat(r.status()).isEqualTo(200);
		var saida = new ArrayList<String>();
		r.json().forEach(i -> saida.add(i.get("contato").asString()));
		return saida;
	}

	private String campoDoErro(Resp r) {
		return r.json().get("detail").get(0).get("loc").get(1).asString();
	}

	// CAG3.3
	@ParameterizedTest
	@ValueSource(strings = {"", "   ", "abc", "99999-8888", "(42) 9999", "(10) 99999-8888", "(42) 89999-8888", "5542999", "+123", "42999998888888888888"})
	void cag3_3_numero_invalido_da_422_no_campo_contato_e_nada_e_gravado(String contato) {
		var r = incluir(numA, "{\"contato\":\"" + contato + "\"}");
		assertThat(r.status()).as(contato).isEqualTo(422);
		assertThat(campoDoErro(r)).isEqualTo("contato");
		assertThat(contar("contato_ignorado", "")).isZero();
	}

	@Test
	void cag3_3_sem_o_campo_ou_com_tipo_errado_e_422_e_o_apelido_grande_e_do_campo_apelido() {
		assertThat(incluir(numA, "{}").status()).isEqualTo(422);
		assertThat(incluir(numA, "{\"contato\":5542999998888}").status()).isEqualTo(422);
		assertThat(incluir(numA, "{\"contato\":\"(42) 99999-8888\",\"extra\":1}").status()).isEqualTo(422);
		var longo = incluir(numA, "{\"contato\":\"(42) 99999-8888\",\"apelido\":\"" + "a".repeat(61) + "\"}");
		assertThat(longo.status()).isEqualTo(422);
		assertThat(campoDoErro(longo)).isEqualTo("apelido");
		assertThat(contar("contato_ignorado", "")).as("nada gravado").isZero();
	}

	@Test
	void cag3_3_valido_grava_normalizado_com_o_brasil_por_padrao_e_aceita_outro_pais_com_mais() {
		var r = incluir(numA, "{\"contato\":\"(42) 99999-0001\",\"apelido\":\"  Mãe   do  Zé \"}");
		assertThat(r.status()).as(r.corpo()).isEqualTo(201);
		assertThat(chaves(r.json())).containsExactly("numero_id", "contato", "apelido", "criado_em");
		assertThat(r.json().get("contato").asString()).isEqualTo("5542999990001");
		assertThat(r.json().get("apelido").asString()).isEqualTo("Mãe do Zé");
		assertThat(incluir(numA, "{\"contato\":\"+1 415 555 1234\"}").status()).isEqualTo(201);
		assertThat(incluir(numA, "{\"contato\":\"554233334444\"}").status()).as("fixo, já com o código do país").isEqualTo(201);
		assertThat(contatos(numA)).containsExactlyInAnyOrder("5542999990001", "14155551234", "554233334444");
		assertThat(incluir(numA, "{\"contato\":\"(42) 99999-0002\",\"apelido\":\"   \"}").json().get("apelido").isNull()).as("apelido em branco vira nulo")
				.isTrue();
	}

	@Test
	void cag3_3_repetido_da_422_no_campo_mesmo_com_ou_sem_o_nono_digito_e_nada_e_gravado() {
		assertThat(incluir(numA, "{\"contato\":\"(42) 99999-0001\"}").status()).isEqualTo(201);
		for (String igual : new String[]{"(42) 99999-0001", "5542999990001", "+55 42 99999 0001", "42 9999-0001", "554299990001"}) {
			var r = incluir(numA, "{\"contato\":\"" + igual + "\"}");
			assertThat(r.status()).as(igual).isEqualTo(422);
			assertThat(campoDoErro(r)).isEqualTo("contato");
		}
		assertThat(contatos(numA)).containsExactly("5542999990001");
		assertThat(incluir(numB, "{\"contato\":\"(42) 99999-0001\"}").status()).as("em outro número do mesmo cliente é outra lista").isEqualTo(201);
	}

	@Test
	void cag3_3_o_limite_e_de_200_por_numero_e_a_201a_da_422() {
		var sql = new StringBuilder("INSERT INTO contato_ignorado (numero_id, contato, criado_em, criado_por) SELECT " + numA
				+ ", '55429' || lpad(g::text, 8, '0'), now(), 't' FROM generate_series(1, 200) g");
		jdbc.sql(sql.toString()).update();
		var r = incluir(numA, "{\"contato\":\"(11) 98888-7777\"}");
		assertThat(r.status()).isEqualTo(422);
		assertThat(campoDoErro(r)).isEqualTo("contato");
		assertThat(r.corpo()).contains("200");
		assertThat(contar("contato_ignorado", "numero_id = ?", numA)).isEqualTo(200);
		assertThat(incluir(numB, "{\"contato\":\"(11) 98888-7777\"}").status()).isEqualTo(201);
	}

	@Test
	void numero_inexistente_404_sem_gravar_e_remover_quem_nao_esta_404() {
		assertThat(incluir(9999, "{\"contato\":\"(42) 99999-0001\"}").status()).isEqualTo(404);
		assertThat(get("/numeros/9999/ignorados").status()).isEqualTo(404);
		assertThat(delete("/numeros/9999/ignorados/5542999990001").status()).isEqualTo(404);
		assertThat(contar("contato_ignorado", "")).isZero();
		assertThat(delete("/numeros/" + numA + "/ignorados/5542999990001").status()).isEqualTo(404);
		assertThat(delete("/numeros/" + numA + "/ignorados/lixo").status()).isEqualTo(404);
	}

	@Test
	void remover_tira_da_lista_pela_forma_da_lista_ou_pela_equivalente_sem_o_nono_digito() {
		incluir(numA, "{\"contato\":\"(42) 99999-0001\"}");
		incluir(numA, "{\"contato\":\"(42) 99999-0002\"}");
		var r = delete("/numeros/" + numA + "/ignorados/5542999990001");
		assertThat(r.status()).isEqualTo(200);
		assertThat(r.corpo()).isEqualTo("{\"ok\":true}");
		assertThat(delete("/numeros/" + numA + "/ignorados/554299990002").status()).isEqualTo(200);
		assertThat(contatos(numA)).isEmpty();
	}

	@Test
	void remover_numero_de_outro_pais_pela_forma_guardada() {
		incluir(numA, "{\"contato\":\"+1 415 555 1234\"}");
		incluir(numA, "{\"contato\":\"+49 30 123456\"}");
		assertThat(contatos(numA)).containsExactlyInAnyOrder("14155551234", "4930123456");
		assertThat(delete("/numeros/" + numA + "/ignorados/14155551234").status()).isEqualTo(200);
		assertThat(delete("/numeros/" + numA + "/ignorados/4930123456").status()).isEqualTo(200);
		assertThat(contatos(numA)).isEmpty();
	}

	@Test
	void a_lista_vem_do_mais_novo_para_o_mais_antigo_so_do_numero_pedido() {
		jdbc.sql(
				"INSERT INTO contato_ignorado (numero_id, contato, apelido, criado_em, criado_por) VALUES (?, '5542999990001', 'a', '2026-10-01T00:00:00', 't'), "
						+ "(?, '5542999990002', NULL, '2026-10-03T00:00:00', 't'), (?, '5542999990003', 'outro numero', '2026-10-05T00:00:00', 't')")
				.params(numA, numA, numB).update();
		assertThat(contatos(numA)).containsExactly("5542999990002", "5542999990001");
		assertThat(get("/numeros/" + numA + "/ignorados").corpo()).doesNotContain("outro numero");
	}

	@Test
	void a_lista_mostra_o_apelido_da_conversa_quando_a_marca_nao_tem_o_dela() {
		conversaDoAtendimento(numA, CLI, "ia", "Contato do WhatsApp");
		incluir(numA, "{\"contato\":\"" + CLI_TEL + "\"}");
		assertThat(get("/numeros/" + numA + "/ignorados").json().get(0).get("apelido").asString()).isEqualTo("Contato do WhatsApp");
	}

	// CAG3.5
	@Test
	void cag3_5_ia_responde_nao_grava_na_hora_aparece_na_lista_e_na_conversa_e_sim_desfaz() {
		long c = conversaDoAtendimento(numA, CLI, "ia", "Maria");
		assertThat(get("/conversas/" + c).json().get("ia_desligada").asBoolean()).isFalse();

		var nao = put("/conversas/" + c + "/configuracao", "{\"ia_responde\":false}");
		assertThat(nao.status()).as(nao.corpo()).isEqualTo(200);
		assertThat(nao.json().get("ia_desligada").asBoolean()).isTrue();
		assertThat(contatos(numA)).as("aparece em Números ignorados").containsExactly(CLI_TEL);
		var lista = get("/conversas?numero_id=" + numA).json();
		assertThat(lista.get(0).get("ia_desligada").asBoolean()).as("a marca na lista de conversas").isTrue();
		assertThat(estadoDe(numA, CLI)).as("o estado da conversa não muda").isEqualTo("ia");

		assertThat(put("/conversas/" + c + "/configuracao", "{\"ia_responde\":false}").status()).as("idempotente").isEqualTo(200);
		assertThat(contatos(numA)).hasSize(1);

		var sim = put("/conversas/" + c + "/configuracao", "{\"ia_responde\":true}");
		assertThat(sim.json().get("ia_desligada").asBoolean()).isFalse();
		assertThat(contatos(numA)).isEmpty();
		assertThat(put("/conversas/" + c + "/configuracao", "{\"ia_responde\":true}").status()).as("idempotente").isEqualTo(200);
	}

	@Test
	void cag3_5_o_apelido_salvo_aparece_na_lista_de_conversas_e_na_lista_de_ignorados() {
		long c = conversaDoAtendimento(numA, CLI, "ia", "Nome do WhatsApp");
		var r = put("/conversas/" + c + "/configuracao", "{\"apelido\":\"  Mãe   do Zé \"}");
		assertThat(r.status()).as(r.corpo()).isEqualTo(200);
		assertThat(r.json().get("nome").asString()).isEqualTo("Mãe do Zé");
		assertThat(get("/conversas?numero_id=" + numA).json().get(0).get("nome").asString()).isEqualTo("Mãe do Zé");

		put("/conversas/" + c + "/configuracao", "{\"ia_responde\":false}");
		assertThat(get("/numeros/" + numA + "/ignorados").json().get(0).get("apelido").asString()).isEqualTo("Mãe do Zé");
		// trocar o apelido com o contato na lista vale nos dois lugares
		put("/conversas/" + c + "/configuracao", "{\"apelido\":\"Outro nome\"}");
		assertThat(get("/numeros/" + numA + "/ignorados").json().get(0).get("apelido").asString()).isEqualTo("Outro nome");
		assertThat(contar("contato_ignorado", "numero_id = ?", numA)).isEqualTo(1);
		// null limpa
		var limpo = put("/conversas/" + c + "/configuracao", "{\"apelido\":null}");
		assertThat(limpo.json().get("nome").isNull()).isTrue();
	}

	@Test
	void cag3_5_apelido_grande_ou_corpo_vazio_ou_conversa_inexistente_e_recusado_sem_gravar() {
		long c = conversaDoAtendimento(numA, CLI, "ia", "Maria");
		var grande = put("/conversas/" + c + "/configuracao", "{\"apelido\":\"" + "a".repeat(61) + "\"}");
		assertThat(grande.status()).isEqualTo(422);
		assertThat(campoDoErro(grande)).isEqualTo("apelido");
		assertThat(put("/conversas/" + c + "/configuracao", "{}").status()).isEqualTo(422);
		assertThat(put("/conversas/" + c + "/configuracao", "{\"ia_responde\":\"nao\"}").status()).isEqualTo(422);
		assertThat(put("/conversas/" + c + "/configuracao", "{\"x\":1}").status()).isEqualTo(422);
		assertThat(put("/conversas/9999/configuracao", "{\"ia_responde\":false}").status()).isEqualTo(404);
		assertThat(contar("contato_ignorado", "")).isZero();
		assertThat(jdbc.sql("SELECT apelido FROM conversa WHERE id = ?").param(c).query(String.class).single()).isEqualTo("Maria");
	}

	// CAG3.7
	@Test
	void cag3_7_devolver_para_a_ia_numa_conversa_com_a_equipe_volta_o_estado_para_ia() {
		long c = conversaDoAtendimento(numA, CLI, "humano", "Maria");
		aguardando(c, "2026-10-12T09:00:00", "limite_hora", 1);
		var r = estadoPelo(c, "ia");
		assertThat(r.status()).as(r.corpo()).isEqualTo(200);
		assertThat(r.json().get("estado").asString()).isEqualTo("ia");
		assertThat(estadoDe(numA, CLI)).isEqualTo("ia");
		assertThat(linhaDe(c).get("aguardando_humano_desde")).as("ninguém mais espera um humano").isNull();
		assertThat(eventos(c)).anyMatch(e -> "estado_alterado".equals(e.get("tipo")) && "ia".equals(e.get("para")) && "painel".equals(e.get("origem")));
	}

	@Test
	void um_contato_na_lista_continua_podendo_ser_devolvido_para_a_ia_a_marca_e_outra_coisa() {
		long c = conversaDoAtendimento(numA, CLI, "humano", "Maria");
		put("/conversas/" + c + "/configuracao", "{\"ia_responde\":false}");
		assertThat(estadoPelo(c, "ia").status()).isEqualTo(200);
		assertThat(get("/conversas/" + c).json().get("ia_desligada").asBoolean()).as("o estado é IA, mas a IA não responde este contato").isTrue();
	}

	// CAO3 (spec O, O3, item b): "IA responde" é a lista "Não é cliente": exige atendimento_bloqueios (editar), não só conversas (editar); o apelido segue sendo da conversa
	@Test
	void cao3_ia_responde_exige_atendimento_bloqueios_editar_e_o_apelido_so_conversas_editar() {
		long c = conversaDoAtendimento(numA, CLI, "ia", "Maria");
		String recepcao = tokenDe("recepcao@example.com", java.util.Map.of("atendimento_conversas", "editar", "atendimento_bloqueios", "ver"));
		String url = API + "/conversas/" + c + "/configuracao";

		var nao = http("PUT", url, recepcao, "{\"ia_responde\":false}");
		assertThat(nao.status()).as(nao.corpo()).isEqualTo(403);
		assertThat(nao.corpo()).contains("atendimento_bloqueios");
		var junto = http("PUT", url, recepcao, "{\"ia_responde\":false,\"apelido\":\"Trocado\"}");
		assertThat(junto.status()).isEqualTo(403);
		assertThat(contar("contato_ignorado", "")).as("nada entrou na lista").isZero();
		assertThat(jdbc.sql("SELECT apelido FROM conversa WHERE id = ?").param(c).query(String.class).single()).as("nem o apelido mudou").isEqualTo("Maria");

		assertThat(http("PUT", url, recepcao, "{\"apelido\":\"Só o apelido\"}").status()).isEqualTo(200);

		String completa = tokenDe("gerente@example.com", java.util.Map.of("atendimento_conversas", "editar", "atendimento_bloqueios", "editar"));
		assertThat(http("PUT", url, completa, "{\"ia_responde\":false}").status()).isEqualTo(200);
		assertThat(contar("contato_ignorado", "")).isEqualTo(1);
		String semConversas = tokenDe("so.lista@example.com", java.util.Map.of("atendimento_bloqueios", "editar"));
		assertThat(http("PUT", url, semConversas, "{\"ia_responde\":true}").status()).as("a função da conversa também continua exigida").isEqualTo(403);
	}
}
