package br.com.confirmia.assistente.cliente;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.charset.StandardCharsets;
import java.util.Map;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.context.TestPropertySource;

import br.com.confirmia.assistente.base.teste.PostgresDeTeste;
import tools.jackson.databind.JsonNode;

/**
 * Spec O, O4 (CAO4.2, CAO.T): os indicadores do painel do cliente (mapa por dia e hora, conversas por dia, quanto a IA resolveu sozinha, motivos de transferência na língua do dono e espera
 * depois da transferência) são só do cliente da sessão, sem a saúde do sistema, o p90, a falha ou o custo; o "por atendente" é só do responsável. Hoje é quinta 15/10/2026 (14/10 foi quarta).
 */
@TestPropertySource(properties = "assistente.painel-cliente.ativo=true")
class IndicadoresDoClienteTest extends BaseDoPainelDoCliente {

	private static final String PERIODO = "?desde=2026-10-09&ate=2026-10-15";

	private String tokenDoResponsavel;
	private String tokenDeQuemSoVe;

	@BeforeEach
	void cenario() {
		tokenDoResponsavel = usuarioDoCliente(2, USUARIO_DE_B, "bia.b", funcoesDoCliente());
		tokenDeQuemSoVe = usuarioDoCliente(2, 291, "joao.b", Map.of("atendimento_indicadores", "ver"));
		usuarioDoCliente(1, USUARIO_DE_A, "ana.a", funcoesDoCliente());
		numeroDoCliente(2, 201, "atend-b1", "conectado");
		// B. 211 (quarta 20h) e 212 (quarta 9h): a IA responde; 212 ainda tem a Ana escrevendo às 9h30
		conversaComResposta(2, 211, 201, "5542999990011@s.whatsapp.net", "2026-10-14T20:00:00", 1);
		conversaComResposta(2, 212, 201, "5542999990012@s.whatsapp.net", "2026-10-14T09:00:00", 5);
		atendente(212, "5542999990012@s.whatsapp.net", "Ana Atendente", "2026-10-14T09:30:00");
		// 213 (quinta 13h): a IA passa para a equipe às 13h02 e a Ana responde às 13h12 (e escreve de novo às 13h15)
		conversaComResposta(2, 213, 201, "5542999990013@s.whatsapp.net", "2026-10-15T13:00:00", 2);
		evento(213, "ia", "{}", "2026-10-15T13:02:00");
		atendente(213, "5542999990013@s.whatsapp.net", "Ana Atendente", "2026-10-15T13:12:00");
		atendente(213, "5542999990013@s.whatsapp.net", "Ana Atendente", "2026-10-15T13:15:00");
		// 214 (quinta 10h): o sistema passa por limite de respostas às 10h01 e o Bruno responde às 10h31
		PostgresDeTeste.compartilhado().semearComoDono(2,
				"INSERT INTO conversa (id, numero_id, jid, apelido, tipo_jid, criada_em) VALUES (214, 201, '5542999990014@s.whatsapp.net', 'Contato 214', 'individual', '2026-10-15T10:00:00')",
				"INSERT INTO atendimento_conversa (conversa_id, estado, atualizado_em) VALUES (214, 'humano', now())",
				"INSERT INTO mensagem (conversa_id, jid, papel, conteudo, criado_em) VALUES (214, '5542999990014@s.whatsapp.net', 'user', 'oi', '2026-10-15T10:00:00')");
		evento(214, "sistema", "{\"motivo\":\"limite_hora\"}", "2026-10-15T10:01:00");
		atendente(214, "5542999990014@s.whatsapp.net", "Bruno Atendente", "2026-10-15T10:31:00");
		// 216 (quinta 8h): a IA resolve sozinha
		conversaComResposta(2, 216, 201, "5542999990016@s.whatsapp.net", "2026-10-15T08:00:00", 1);
		// 215 (quinta 11h): contato que a IA não responde (G3): fica fora de tudo
		conversaComResposta(2, 215, 201, "5542999990015@s.whatsapp.net", "2026-10-15T11:00:00", 1);
		PostgresDeTeste.compartilhado().semearComoDono(2,
				"INSERT INTO contato_ignorado (numero_id, contato, apelido, criado_em, criado_por) VALUES (201, '5542999990015', 'Ignorada', now(), 'teste')");
		// A: muito mais movimento, para aparecer se vazasse
		numeroDoCliente(1, 101, "atend-a1", "conectado");
		for (int i = 0; i < 6; i++) {
			conversaComResposta(1, 111 + i, 101, "554299999002" + i + "@s.whatsapp.net", "2026-10-14T20:3" + i + ":00", 1);
		}
		atendente(111, "5542999999020@s.whatsapp.net", "Pessoa da A", "2026-10-14T21:00:00");
	}

	private static void atendente(long conversa, String jid, String autor, String quando) {
		long cliente = conversa >= 111 && conversa < 120 ? 1 : 2;
		PostgresDeTeste.compartilhado().semearComoDono(cliente,
				"INSERT INTO mensagem (conversa_id, jid, papel, autor_nome, conteudo, criado_em) VALUES (" + conversa + ", '"
						+ jid + "', 'atendente', '" + autor + "', 'resposta', '" + quando + "')");
	}

	private static void evento(long conversa, String origem, String dados, String quando) {
		PostgresDeTeste.compartilhado().semearComoDono(2,
				"INSERT INTO atendimento_evento (conversa_id, tipo, de, para, origem, dados_json, criado_em) VALUES (" + conversa
						+ ", 'estado_alterado', 'ia', 'humano', '"
						+ origem + "', '" + dados + "'::jsonb, '" + quando + "')");
	}

	private JsonNode indicadores(String consulta, String token) {
		var r = obterFora("/api/cliente/indicadores" + consulta, token);
		assertThat(status(r)).as(texto(r)).isEqualTo(200);
		return corpo(r);
	}

	@Test
	void cao4_2_o_mapa_por_dia_da_semana_e_hora_so_conta_as_mensagens_de_b() {
		var mapa = indicadores(PERIODO, tokenDoResponsavel).get("mapa_hora");
		assertThat(mapa.size()).isEqualTo(7);
		assertThat(mapa.get(0).size()).isEqualTo(24);
		// quarta = 2, quinta = 3
		assertThat(mapa.get(2).get(20).asInt()).isEqualTo(1);
		assertThat(mapa.get(2).get(9).asInt()).isEqualTo(1);
		assertThat(mapa.get(3).get(13).asInt()).isEqualTo(1);
		assertThat(mapa.get(3).get(10).asInt()).isEqualTo(1);
		assertThat(mapa.get(3).get(8).asInt()).isEqualTo(1);
		// o contato ignorado (11h) e a movimentação de A (20h30) ficam de fora
		assertThat(mapa.get(3).get(11).asInt()).isZero();
		assertThat(mapa.get(2).get(20).asInt()).isEqualTo(1);
		int soma = 0;
		for (var linha : mapa) {
			for (var hora : linha) {
				soma += hora.asInt();
			}
		}
		assertThat(soma).isEqualTo(5);
	}

	@Test
	void cao4_2_conversas_por_dia_em_todo_o_periodo() {
		var corpo = indicadores(PERIODO, tokenDoResponsavel);
		assertThat(corpo.get("periodo").get("dias").asInt()).isEqualTo(7);
		var dias = corpo.get("por_dia");
		assertThat(dias.size()).isEqualTo(7);
		assertThat(dias.get(5).get("dia").asString()).isEqualTo("2026-10-14");
		assertThat(dias.get(5).get("conversas").asInt()).isEqualTo(2);
		assertThat(dias.get(6).get("dia").asString()).isEqualTo("2026-10-15");
		assertThat(dias.get(6).get("conversas").asInt()).isEqualTo(3);
		assertThat(dias.get(0).get("conversas").asInt()).isZero();
		assertThat(corpo.get("conversas_atendidas").asInt()).isEqualTo(5);
	}

	@Test
	void cao4_2_quanto_a_ia_resolveu_sozinha() {
		var ia = indicadores(PERIODO, tokenDoResponsavel).get("resolvidas_pela_ia");
		assertThat(ia.get("ligada").asBoolean()).isTrue();
		// hoje: 213 (passou para a equipe), 214 (a equipe respondeu) e 216 (só a IA): resolveu 1 de 3
		assertThat(ia.get("conversas").asInt()).isEqualTo(3);
		assertThat(ia.get("resolvidas").asInt()).isEqualTo(1);
		assertThat(ia.get("taxa").asDouble()).isEqualTo(0.3333);
	}

	@Test
	void cao4_2_motivos_de_transferencia_na_lingua_do_dono_e_a_espera_depois_da_transferencia() {
		var corpo = indicadores(PERIODO, tokenDoResponsavel);
		var transferencias = corpo.get("transferencias");
		assertThat(transferencias.get("total").asInt()).isEqualTo(2);
		var motivos = transferencias.get("por_motivo");
		assertThat(motivos.size()).isEqualTo(2);
		assertThat(motivos.get(0).get("texto").asString()).isEqualTo("A IA achou melhor passar para uma pessoa");
		assertThat(motivos.get(1).get("texto").asString()).isEqualTo("Muitas mensagens em pouco tempo");
		// 10 min (213) e 30 min (214): a mediana é 20 min
		var espera = corpo.get("espera_apos_transferencia");
		assertThat(espera.get("mediana_s").asDouble()).isEqualTo(1200.0);
		assertThat(espera.get("amostras").asInt()).isEqualTo(2);
	}

	@Test
	void cao_t_nada_tecnico_nem_de_contato_no_corpo() {
		String corpo = texto(obterFora("/api/cliente/indicadores" + PERIODO, tokenDoResponsavel));
		assertThat(corpo).doesNotContain("saude").doesNotContain("p90").doesNotContain("falha").doesNotContain("custo").doesNotContain("usd")
				.doesNotContain("sem_resposta")
				.doesNotContain("sombra").doesNotContain("jid").doesNotContain("whatsapp.net").doesNotContain("telefone").doesNotContain("Contato")
				.doesNotContain("55429999")
				.doesNotContain("Atendente").doesNotContain("Pessoa da A");
	}

	@Test
	void cao4_2_periodos_hoje_trinta_dias_e_personalizado_e_o_numero_do_outro_cliente_da_404() {
		var hoje = indicadores("?desde=2026-10-15&ate=2026-10-15", tokenDoResponsavel);
		assertThat(hoje.get("periodo").get("dias").asInt()).isEqualTo(1);
		assertThat(hoje.get("conversas_atendidas").asInt()).isEqualTo(3);
		assertThat(indicadores("?desde=2026-09-16&ate=2026-10-15", tokenDoResponsavel).get("periodo").get("dias").asInt()).isEqualTo(30);
		assertThat(indicadores("", tokenDoResponsavel).get("periodo").get("desde").asString()).isEqualTo("2026-10-09");
		assertThat(status(obterFora("/api/cliente/indicadores?numero_id=101", tokenDoResponsavel))).isEqualTo(404);
		assertThat(indicadores("?numero_id=201", tokenDoResponsavel).get("conversas_atendidas").asInt()).isEqualTo(5);
		assertThat(status(obterFora("/api/cliente/indicadores?desde=2026-01-01&ate=2026-10-15", tokenDoResponsavel))).isEqualTo(422);
		assertThat(status(obterFora("/api/cliente/indicadores?desde=ontem", tokenDoResponsavel))).isEqualTo(422);
	}

	@Test
	void cao4_2_o_csv_e_so_do_cliente_e_sem_colunas_tecnicas() {
		var r = obterFora("/api/cliente/indicadores.csv" + PERIODO, tokenDeQuemSoVe);
		assertThat(status(r)).isEqualTo(200);
		String csv = new String(bytes(r), StandardCharsets.UTF_8);
		assertThat(csv).startsWith(
				"\uFEFFdia;numero;conversas;mensagens_recebidas;respondidas_pela_ia;respondidas_pela_equipe;passadas_para_a_equipe;espera_da_equipe_mediana_s\r\n");
		assertThat(csv).contains("2026-10-15;Recepcao 201;3;").doesNotContain("Recepcao 101").doesNotContain("p90").doesNotContain("falha");
		assertThat(csv.split("\r\n")).hasSize(8);
	}

	@Test
	void cao4_2_por_atendente_so_para_o_responsavel_e_so_de_b() {
		var r = obterFora("/api/cliente/indicadores/por-atendente" + PERIODO, tokenDoResponsavel);
		assertThat(status(r)).as(texto(r)).isEqualTo(200);
		var atendentes = corpo(r).get("atendentes");
		assertThat(atendentes.size()).isEqualTo(2);
		// Ana: 212 (esperou 30 min desde a mensagem do contato) e 213 (12 min); a segunda mensagem dela em 213 não é nova espera
		assertThat(atendentes.get(0).get("nome").asString()).isEqualTo("Ana Atendente");
		assertThat(atendentes.get(0).get("conversas").asInt()).isEqualTo(2);
		assertThat(atendentes.get(0).get("respostas").asInt()).isEqualTo(2);
		assertThat(atendentes.get(0).get("tempo_de_resposta_mediana_s").asDouble()).isEqualTo(1260.0);
		assertThat(atendentes.get(1).get("nome").asString()).isEqualTo("Bruno Atendente");
		assertThat(atendentes.get(1).get("tempo_de_resposta_mediana_s").asDouble()).isEqualTo(1860.0);
		assertThat(texto(r)).doesNotContain("Pessoa da A");
	}

	@Test
	void cao4_2_por_atendente_da_403_para_quem_nao_e_o_responsavel() {
		var r = obterFora("/api/cliente/indicadores/por-atendente" + PERIODO, tokenDeQuemSoVe);
		assertThat(status(r)).isEqualTo(403);
		assertThat(texto(r)).isEqualTo("{\"detail\":\"responsavel\"}");
		// e a equipe no "ver como" só de ver também não é o responsável
		String acesso = tokenDaResposta(abrirAcesso(tokenDoDonoDaEquipe(), 2, "ver", null));
		assertThat(status(obterFora("/api/cliente/indicadores/por-atendente" + PERIODO, acesso))).isEqualTo(403);
		assertThat(status(obterFora("/api/cliente/indicadores" + PERIODO, acesso))).isEqualTo(200);
	}

	@Test
	void cao_t_sem_a_funcao_dos_indicadores_as_tres_rotas_dao_403() {
		String semFuncao = usuarioDoCliente(2, 292, "sem.indicadores", Map.of("atendimento_conversas", "ver"));
		for (String rota : new String[]{"/api/cliente/indicadores", "/api/cliente/indicadores.csv", "/api/cliente/indicadores/por-atendente"}) {
			var r = obterFora(rota, semFuncao);
			assertThat(status(r)).as(rota).isEqualTo(403);
			assertThat(texto(r)).as(rota).isEqualTo("{\"detail\":\"atendimento_indicadores\"}");
		}
	}

	@Test
	void cao_t_o_cliente_so_ve_o_proprio_a_instalacao_ve_o_dela() {
		String tokenDeA = tokenDoUsuario(USUARIO_DE_A);
		var deA = indicadores(PERIODO, tokenDeA);
		assertThat(deA.get("conversas_atendidas").asInt()).isEqualTo(6);
		assertThat(deA.get("transferencias").get("total").asInt()).isZero();
		var atendentes = corpo(obterFora("/api/cliente/indicadores/por-atendente" + PERIODO, tokenDeA)).get("atendentes");
		assertThat(atendentes.size()).isEqualTo(1);
		assertThat(atendentes.get(0).get("nome").asString()).isEqualTo("Pessoa da A");
	}

	private static byte[] bytes(org.springframework.test.web.servlet.MvcResult r) {
		try {
			return r.getResponse().getContentAsByteArray();
		}
		catch (Exception erro) {
			throw new IllegalStateException(erro);
		}
	}

	@Test
	void cao_t_a_rota_da_equipe_nao_entrega_saude_p90_nem_falha_ao_usuario_do_cliente_mas_entrega_a_equipe() {
		String doCliente = texto(obterFora("/api/atendimento/indicadores" + PERIODO, tokenDoResponsavel));
		assertThat(doCliente).doesNotContain("\"saude\"").doesNotContain("\"sombra\"").doesNotContain("p90").doesNotContain("\"falhas\":")
				.doesNotContain("duracao_ms");
		// o resto da conta segue: a mesma fonte do Início
		var corpo = corpo(obterFora("/api/atendimento/indicadores" + PERIODO, tokenDoResponsavel));
		assertThat(corpo.get("volume").get("conversas_atendidas").asInt()).isEqualTo(5);
		assertThat(corpo.has("anterior")).isTrue();
		assertThat(status(obterFora("/api/atendimento/indicadores" + PERIODO + "&so_saude=true", tokenDoResponsavel))).isEqualTo(403);
		String acesso = tokenDaResposta(abrirAcesso(tokenDoDonoDaEquipe(), 2, "ver", null));
		String daEquipe = texto(obterFora("/api/atendimento/indicadores" + PERIODO, acesso));
		assertThat(daEquipe).contains("\"saude\"").contains("\"sombra\"").contains("p90_s").contains("duracao_ms");
		assertThat(status(obterFora("/api/atendimento/indicadores" + PERIODO + "&so_saude=true", acesso))).isEqualTo(200);
	}
}
