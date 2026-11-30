package br.com.confirmia.assistente.cliente;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.context.TestPropertySource;

import tools.jackson.databind.JsonNode;

/**
 * Spec O, O7 (CAO7.2, CAO7.3, CAO7.4): o cliente com mais de um número. B tem dois (201 e 202) e A (a instalação) um (101), cada um com conversas. O Início e a prévia do relatório somam
 * os números do cliente em "Todos" e mostram só um quando o número é pedido; a lista de conversas filtra por número; cada número tem a sua configuração da IA e "copiar a configuração
 * de outro número" passa a de um para o outro; o cliente nunca vê nem opera número de outro cliente (404, sob o RLS). Hoje é quinta 15/10/2026.
 */
@TestPropertySource(properties = {"assistente.painel-cliente.ativo=true", "assistente.relatorios.ativo=true", "assistente.atendimento.provedor=nuvem",
		"assistente.anthropic-api-key=chave-falsa-curta"})
class NumerosDoClienteSeletorTest extends BaseDoPainelDoCliente {

	private String tokenDeB;
	private String tokenDeA;

	@BeforeEach
	void cenario() {
		tokenDeB = usuarioDoCliente(2, USUARIO_DE_B, "bia.b", todasAsFuncoes());
		tokenDeA = usuarioDoCliente(1, USUARIO_DE_A, "ana.a", todasAsFuncoes());
		numeroDoCliente(2, 201, "atend-c2-1", "conectado");
		numeroDoCliente(2, 202, "atend-c2-2", "conectado");
		numeroDoCliente(1, 101, "atend-a1", "conectado");
		// B: duas conversas no 201 e uma no 202, todas hoje; A: duas no 101
		conversaComResposta(2, 211, 201, "5542999990011@s.whatsapp.net", "2026-10-15T08:00:00", 1);
		conversaComResposta(2, 212, 201, "5542999990012@s.whatsapp.net", "2026-10-15T09:00:00", 1);
		conversaComResposta(2, 221, 202, "5542999990021@s.whatsapp.net", "2026-10-15T10:00:00", 1);
		conversaComResposta(1, 111, 101, "5542999990031@s.whatsapp.net", "2026-10-15T08:30:00", 1);
		conversaComResposta(1, 112, 101, "5542999990032@s.whatsapp.net", "2026-10-15T09:30:00", 1);
	}

	private JsonNode obter200(String url, String token) {
		var r = obterFora(url, token);
		assertThat(status(r)).as(url + " " + texto(r)).isEqualTo(200);
		return corpo(r);
	}

	// --- CAO7.3: somas em "Todos" e filtro por número ---

	@Test
	void cao7_3_o_inicio_soma_todos_os_numeros_e_mostra_so_um_quando_pedido() {
		assertThat(obter200("/api/cliente/inicio?dias=7", tokenDeB).get("atendidas").asInt()).as("Todos: 2 + 1, sem as de A").isEqualTo(3);
		assertThat(obter200("/api/cliente/inicio?dias=7&numero_id=201", tokenDeB).get("atendidas").asInt()).isEqualTo(2);
		assertThat(obter200("/api/cliente/inicio?dias=7&numero_id=202", tokenDeB).get("atendidas").asInt()).isEqualTo(1);
		assertThat(obter200("/api/cliente/inicio?dias=7", tokenDeA).get("atendidas").asInt()).as("A tem as dele").isEqualTo(2);
	}

	@Test
	void cao7_3_o_inicio_de_um_numero_so_conta_a_fila_dele() {
		// 221 espera a equipe no 202; no Todos conta, no 201 não
		var banco = br.com.confirmia.assistente.base.teste.PostgresDeTeste.compartilhado();
		banco.semearComoDono(2, "UPDATE atendimento_conversa SET estado = 'humano', aguardando_humano_desde = now() WHERE conversa_id = 221");
		assertThat(obter200("/api/cliente/inicio?dias=7", tokenDeB).get("esperando_agora").asInt()).isEqualTo(1);
		assertThat(obter200("/api/cliente/inicio?dias=7&numero_id=202", tokenDeB).get("esperando_agora").asInt()).isEqualTo(1);
		assertThat(obter200("/api/cliente/inicio?dias=7&numero_id=201", tokenDeB).get("esperando_agora").asInt()).isZero();
	}

	@Test
	void cao7_3_a_previa_do_relatorio_soma_todos_e_filtra_por_numero() {
		String periodo = "desde=2026-10-09&ate=2026-10-15";
		var todos = obter200("/api/cliente/relatorios/previa?" + periodo, tokenDeB);
		assertThat(todos.get("conteudo").get("numeros").get("atendidas").asInt()).isEqualTo(3);
		assertThat(obter200("/api/cliente/relatorios/previa?" + periodo + "&numero_id=201", tokenDeB).get("conteudo").get("numeros").get("atendidas").asInt())
				.isEqualTo(2);
		assertThat(obter200("/api/cliente/relatorios/previa?" + periodo + "&numero_id=202", tokenDeB).get("conteudo").get("numeros").get("atendidas").asInt())
				.isEqualTo(1);
	}

	@Test
	void cao7_3_a_lista_de_conversas_soma_em_todos_e_filtra_por_numero() {
		assertThat(obter200("/api/atendimento/conversas", tokenDeB).size()).isEqualTo(3);
		var doUm = obter200("/api/atendimento/conversas?numero_id=202", tokenDeB);
		assertThat(doUm.size()).isEqualTo(1);
		assertThat(doUm.get(0).get("conversa_id").asInt()).isEqualTo(221);
		assertThat(obter200("/api/atendimento/conversas?numero_id=201", tokenDeB).size()).isEqualTo(2);
	}

	// --- CAO7.2: a configuração de cada número, e copiar de outro ---

	private void gravar(long numero, String corpo) {
		var r = pedirFora("PUT", "/api/cliente/atendimento/" + numero, tokenDeB, corpo);
		assertThat(status(r)).as(texto(r)).isEqualTo(200);
	}

	@Test
	void cao7_2_cada_numero_tem_a_sua_configuracao_da_ia() {
		gravar(201, "{\"instrucoes\":\"Fale como a Recepção\",\"mensagem_ao_passar\":\"Já chamo a equipe\"}");
		gravar(202, "{\"instrucoes\":\"Fale como a Dra. Ana\",\"avisar_sem_resposta_min\":30}");
		var um = obter200("/api/cliente/atendimento/201", tokenDeB);
		var dois = obter200("/api/cliente/atendimento/202", tokenDeB);
		assertThat(um.get("instrucoes").asString()).isEqualTo("Fale como a Recepção");
		assertThat(dois.get("instrucoes").asString()).isEqualTo("Fale como a Dra. Ana");
		assertThat(um.get("mensagem_ao_passar").asString()).isEqualTo("Já chamo a equipe");
		assertThat(dois.get("mensagem_ao_passar").asString()).isNotEqualTo("Já chamo a equipe");
		assertThat(dois.get("avisar_sem_resposta_min").asInt()).isEqualTo(30);
		assertThat(um.get("avisar_sem_resposta_min").asInt()).isNotEqualTo(30);
	}

	@Test
	void cao7_2_copiar_a_configuracao_de_outro_numero_so_muda_o_destino() {
		gravar(201, "{\"instrucoes\":\"Fale como a Recepção\",\"informacoes\":\"Abrimos de segunda a sexta\",\"mensagem_ao_passar\":\"Já chamo a equipe\","
				+ "\"avisar_sem_resposta_min\":25,\"fuso\":\"America/Manaus\",\"como_responde\":\"humano_primeiro\"}");
		gravar(202, "{\"instrucoes\":\"Outro texto\",\"como_responde\":\"desligado\"}");
		var r = pedirFora("POST", "/api/cliente/atendimento/202/copiar-de/201", tokenDeB, "{}");
		assertThat(status(r)).as(texto(r)).isEqualTo(200);
		var copia = corpo(r);
		assertThat(copia.get("instrucoes").asString()).isEqualTo("Fale como a Recepção");
		assertThat(copia.get("informacoes").asString()).isEqualTo("Abrimos de segunda a sexta");
		assertThat(copia.get("mensagem_ao_passar").asString()).isEqualTo("Já chamo a equipe");
		assertThat(copia.get("avisar_sem_resposta_min").asInt()).isEqualTo(25);
		assertThat(copia.get("fuso").asString()).isEqualTo("America/Manaus");
		assertThat(copia.get("como_responde").asString()).isEqualTo("humano_primeiro");
		assertThat(copia.get("horario").get("seg").size()).as("a grade de horário vai junto").isEqualTo(1);
		// a origem não muda, e o destino lido de novo tem a cópia
		assertThat(obter200("/api/cliente/atendimento/201", tokenDeB).get("instrucoes").asString()).isEqualTo("Fale como a Recepção");
		assertThat(obter200("/api/cliente/atendimento/202", tokenDeB).get("instrucoes").asString()).isEqualTo("Fale como a Recepção");
	}

	@Test
	void cao7_2_copiar_nunca_copia_nem_tira_a_sombra() throws Exception {
		gravar(201, "{\"instrucoes\":\"Texto do acompanhado\"}");
		gravar(202, "{\"instrucoes\":\"Texto do normal\"}");
		br.com.confirmia.assistente.base.teste.PostgresDeTeste.compartilhado().semearComoDono(2,
				"UPDATE atendimento_config SET modo = 'sombra' WHERE numero_id = 201");
		// de um número acompanhado para um normal: o texto vai, o modo do destino fica
		var r = pedirFora("POST", "/api/cliente/atendimento/202/copiar-de/201", tokenDeB, "{}");
		assertThat(status(r)).as(texto(r)).isEqualTo(200);
		assertThat(corpo(r).get("instrucoes").asString()).isEqualTo("Texto do acompanhado");
		assertThat(corpo(r).get("como_responde").asString()).isEqualTo("ia_primeiro");
		// de um normal para o acompanhado: o texto vai, o destino segue acompanhado
		br.com.confirmia.assistente.base.teste.PostgresDeTeste.compartilhado().semearComoDono(2,
				"UPDATE atendimento_config SET modo = 'ia_primeiro' WHERE numero_id = 202");
		var volta = pedirFora("POST", "/api/cliente/atendimento/201/copiar-de/202", tokenDeB, "{}");
		assertThat(status(volta)).as(texto(volta)).isEqualTo(200);
		assertThat(corpo(volta).get("como_responde").asString()).isEqualTo("acompanhado");
	}

	@Test
	void cao7_2_copiar_para_o_mesmo_numero_e_422() {
		var r = pedirFora("POST", "/api/cliente/atendimento/201/copiar-de/201", tokenDeB, "{}");
		assertThat(status(r)).isEqualTo(422);
	}

	@Test
	void cao7_2_so_quem_edita_a_configuracao_copia() {
		String soVe = usuarioDoCliente(2, 291, "joao.b", java.util.Map.of("cliente_config", "ver"));
		var r = pedirFora("POST", "/api/cliente/atendimento/202/copiar-de/201", soVe, "{}");
		assertThat(status(r)).isEqualTo(403);
	}

	// --- CAO7.4: isolamento ---

	@Test
	void cao7_4_o_cliente_nunca_ve_nem_opera_numero_de_outro_cliente() {
		// a lista de números é só a dele
		var lista = obter200("/api/numeros", tokenDeB);
		assertThat(lista.size()).isEqualTo(2);
		for (JsonNode n : lista) {
			assertThat(n.get("id").asInt()).isIn(201, 202);
		}
		// ler, gravar e copiar com o número de A é 404, nos dois sentidos
		assertThat(status(obterFora("/api/cliente/atendimento/101", tokenDeB))).isEqualTo(404);
		assertThat(status(pedirFora("PUT", "/api/cliente/atendimento/101", tokenDeB, "{\"instrucoes\":\"invasão\"}"))).isEqualTo(404);
		assertThat(status(pedirFora("POST", "/api/cliente/atendimento/201/copiar-de/101", tokenDeB, "{}"))).as("copiar DE número de outro cliente")
				.isEqualTo(404);
		assertThat(status(pedirFora("POST", "/api/cliente/atendimento/101/copiar-de/201", tokenDeB, "{}"))).as("copiar PARA número de outro cliente")
				.isEqualTo(404);
		// os seletores de número do Início e da prévia também
		assertThat(status(obterFora("/api/cliente/inicio?dias=7&numero_id=101", tokenDeB))).isEqualTo(404);
		assertThat(status(obterFora("/api/cliente/relatorios/previa?desde=2026-10-09&ate=2026-10-15&numero_id=101", tokenDeB))).isEqualTo(404);
		// e nada do 101 mudou
		try (var c = br.com.confirmia.assistente.base.teste.PostgresDeTeste.compartilhado().comoSuperusuario().getConnection(); var st = c.createStatement();
				var rs = st.executeQuery("SELECT count(*) FROM atendimento_config WHERE numero_id = 101 AND ia_instrucoes IS NOT NULL")) {
			rs.next();
			assertThat(rs.getLong(1)).isZero();
		}
		catch (java.sql.SQLException erro) {
			throw new IllegalStateException(erro);
		}
	}

	@Test
	void cao7_4_a_lista_de_conversas_de_um_numero_de_outro_cliente_vem_vazia_e_nunca_com_dado_dele() {
		var r = obterFora("/api/atendimento/conversas?numero_id=101", tokenDeB);
		if (status(r) == 200) {
			assertThat(corpo(r).size()).isZero();
		}
		else {
			assertThat(status(r)).isEqualTo(404);
		}
		assertThat(texto(r)).doesNotContain("5542999990031");
	}

	@Test
	void o_painel_diz_o_limite_de_numeros_so_no_modo_cliente() {
		assertThat(obter200("/api/cliente/painel", tokenDeB).get("numeros_limite").asInt()).as("padrão da função: 1").isEqualTo(1);
		var daInstalacao = obter200("/api/cliente/painel", tokenDeA);
		assertThat(daInstalacao.get("modo").asString()).isEqualTo("operacao");
		assertThat(daInstalacao.has("numeros_limite")).isFalse();
	}
}
