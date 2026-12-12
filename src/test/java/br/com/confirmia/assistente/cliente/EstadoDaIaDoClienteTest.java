package br.com.confirmia.assistente.cliente;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.LinkedHashMap;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.context.TestPropertySource;

import br.com.confirmia.assistente.base.teste.PostgresDeTeste;
import tools.jackson.databind.JsonNode;

/**
 * Spec X lote 3, o que o cliente lê: o término do acompanhado e a retomada em leitura (CAX11.2, CAX11.3, CAX11.5, CAX11.6), a passagem que é só da IA ou do sistema (CAX12.1 a CAX12.3) e os
 * indicadores com retomada e avaliações (CAX13.2, CAX13.3). Hoje é quinta 15/10/2026 14:30; o período de 7 dias é 09/10 a 15/10. Nenhum dado real.
 */
@TestPropertySource(properties = {"assistente.painel-cliente.ativo=true", "assistente.relatorios.ativo=true", "assistente.retomada.ativo=true",
		"assistente.proximo-passo.ativo=true"})
class EstadoDaIaDoClienteTest extends BaseDoPainelDoCliente {

	private static final long NUMERO = 201;
	private static final String JID = "55429999911%02d@s.whatsapp.net";

	private String token;

	@BeforeEach
	void cenario() {
		var funcoes = new LinkedHashMap<>(funcoesDoCliente());
		funcoes.put("cliente_config", "editar");
		funcoes.put("cliente_relatorio", "ver");
		token = usuarioDoCliente(2, USUARIO_DE_B, "bia.b", funcoes);
		numeroDoCliente(2, NUMERO, "atend-b1", "conectado");
	}

	// --- ajudantes ---

	private static void sql(String... comandos) {
		PostgresDeTeste.compartilhado().semearComoDono(2, comandos);
	}

	private static void conversa(long id, int indice) {
		String jid = String.format(JID, indice);
		sql("INSERT INTO conversa (id, numero_id, jid, apelido, tipo_jid, criada_em) VALUES (" + id + ", " + NUMERO + ", '" + jid + "', 'Contato " + id
				+ "', 'individual', '2026-10-14T20:00:00')",
				"INSERT INTO atendimento_conversa (conversa_id, estado, atualizado_em) VALUES (" + id + ", 'humano', now())",
				"INSERT INTO mensagem (conversa_id, jid, papel, conteudo, criado_em) VALUES (" + id + ", '" + jid + "', 'user', 'oi', '2026-10-14T20:00:00')",
				"INSERT INTO mensagem (conversa_id, jid, papel, conteudo, criado_em) VALUES (" + id + ", '" + jid
						+ "', 'assistant', 'ola', '2026-10-14T20:01:00')");
	}

	private static void passagem(long conversa, String origem, String dados) {
		sql("INSERT INTO atendimento_evento (conversa_id, tipo, de, para, origem, dados_json, criado_em) VALUES (" + conversa
				+ ", 'estado_alterado', 'ia', 'humano', '" + origem + "', '" + dados + "'::jsonb, '2026-10-14T21:00:00')");
	}

	private static void configDoNumero(String modo, String atualizadoEm) {
		sql("UPDATE atendimento_config SET modo = '" + modo + "', atualizado_em = '" + atualizadoEm + "' WHERE numero_id = " + NUMERO);
	}

	private JsonNode json(String url) {
		var r = obterFora(url, token);
		assertThat(status(r)).as(url + " " + texto(r)).isEqualTo(200);
		return corpo(r);
	}

	private JsonNode inicio() {
		return json("/api/cliente/inicio?dias=7");
	}

	private JsonNode indicadores() {
		return json("/api/cliente/indicadores?desde=2026-10-09&ate=2026-10-15");
	}

	/** 20 conversas respondidas pela equipe pelo WhatsApp e 3 assumidas pelo painel, com o número pausado desde antes do período. */
	private void numeroPausadoComEquipeRespondendo() {
		configDoNumero("desligado", "2026-10-01T00:00:00");
		for (int i = 0; i < 23; i++) {
			conversa(500 + i, i);
			passagem(500 + i, i < 20 ? "atendente_mensagem" : "painel", "{}");
		}
	}

	// --- CAX12 ---

	/** CAX12.1: a equipe escrever ou assumir não é passagem; vai para o contador à parte, nos três lugares. */
	@Test
	void cax12_1_assumir_ou_escrever_nao_e_passagem_nos_tres_lugares() {
		numeroPausadoComEquipeRespondendo();
		var inicio = inicio();
		assertThat(inicio.get("passadas_para_a_equipe").asLong()).isZero();
		assertThat(inicio.get("passadas_em_conversas").asLong()).isZero();
		var cliente = indicadores().get("transferencias");
		assertThat(cliente.get("total").asLong()).isZero();
		assertThat(cliente.get("conversas").asLong()).isZero();
		assertThat(cliente.get("assumidas_pela_equipe").get("total").asLong()).isEqualTo(23);
		assertThat(cliente.get("assumidas_pela_equipe").get("conversas").asLong()).isEqualTo(23);
		assertThat(cliente.get("por_motivo")).isEmpty();
		var equipe = json("/api/atendimento/indicadores?desde=2026-10-09&ate=2026-10-15").get("transferencias");
		assertThat(equipe.get("total").asLong()).isZero();
		assertThat(equipe.get("assumidas_pela_equipe").get("total").asLong()).isEqualTo(23);
		for (JsonNode motivo : equipe.get("por_motivo")) {
			assertThat(motivo.get("motivo").asString()).isNotIn("atendente", "painel");
		}
	}

	/** CAX12.2: o número pausado desde antes do período mostra a pausa; com a configuração mudada dentro do período, o servidor não afirma. */
	@Test
	void cax12_2_ia_pausada_no_periodo_so_com_prova() {
		numeroPausadoComEquipeRespondendo();
		assertThat(inicio().get("ia_pausada_no_periodo").asBoolean()).isTrue();
		assertThat(json("/api/cliente/inicio?dias=7&numero_id=" + NUMERO).get("ia_pausada_no_periodo").asBoolean()).isTrue();
		configDoNumero("desligado", "2026-10-12T09:00:00");
		assertThat(inicio().get("ia_pausada_no_periodo").asBoolean()).as("a config mudou dentro do período").isFalse();
		configDoNumero("ia_primeiro", "2026-10-01T00:00:00");
		assertThat(inicio().get("ia_pausada_no_periodo").asBoolean()).as("com IA ligada").isFalse();
		configDoNumero("sombra", "2026-10-01T00:00:00");
		assertThat(inicio().get("ia_pausada_no_periodo").asBoolean()).as("acompanhado não é pausa").isFalse();
	}

	/** CAX12.3: 2 passagens pela IA e 1 do sistema são 3 em 3 conversas, no Início, nos Indicadores, no relatório e no CSV. */
	@Test
	void cax12_3_so_a_ia_e_o_sistema_passam_e_todos_os_lugares_contam_o_mesmo() {
		for (int i = 0; i < 3; i++) {
			conversa(600 + i, i);
		}
		passagem(600, "ia", "{}");
		passagem(601, "ia", "{}");
		passagem(602, "sistema", "{\"motivo\":\"limite_hora\"}");
		// e uma que a equipe assumiu, que não conta
		conversa(603, 3);
		passagem(603, "atendente_mensagem", "{}");

		var inicio = inicio();
		assertThat(inicio.get("passadas_para_a_equipe").asLong()).isEqualTo(3);
		assertThat(inicio.get("passadas_em_conversas").asLong()).isEqualTo(3);
		var cliente = indicadores().get("transferencias");
		assertThat(cliente.get("total").asLong()).isEqualTo(3);
		assertThat(cliente.get("conversas").asLong()).isEqualTo(3);
		assertThat(cliente.get("assumidas_pela_equipe").get("total").asLong()).isEqualTo(1);
		var equipe = json("/api/atendimento/indicadores?desde=2026-10-09&ate=2026-10-15").get("transferencias");
		assertThat(equipe.get("total").asLong()).isEqualTo(3);
		var previa = json("/api/cliente/relatorios/previa?desde=2026-10-09&ate=2026-10-15");
		assertThat(previa.get("conteudo").get("numeros").get("passadas_para_a_equipe").asLong()).isEqualTo(3);
		var r = obterFora("/api/cliente/indicadores.csv?desde=2026-10-09&ate=2026-10-15", token);
		assertThat(status(r)).isEqualTo(200);
		long somaDoCsv = 0;
		var linhas = texto(r).split("\r?\n");
		int coluna = java.util.Arrays.asList(linhas[0].replace("﻿", "").split(";")).indexOf("passadas_para_a_equipe");
		assertThat(coluna).isGreaterThanOrEqualTo(0);
		for (int i = 1; i < linhas.length && !linhas[i].isBlank(); i++) {
			somaDoCsv += Long.parseLong(linhas[i].split(";")[coluna]);
		}
		assertThat(somaDoCsv).isEqualTo(3);
	}

	// --- CAX11.2 e CAX11.3 ---

	@Test
	void cax11_2_o_cliente_ve_o_termino_previsto_so_no_acompanhado() {
		sql("UPDATE atendimento_config SET modo = 'sombra', acompanhado_ate = '2026-10-20T10:00:00' WHERE numero_id = " + NUMERO);
		var acompanhado = json("/api/cliente/atendimento/" + NUMERO);
		assertThat(acompanhado.get("como_responde").asString()).isEqualTo("acompanhado");
		assertThat(acompanhado.get("acompanhado_ate").asString()).startsWith("2026-10-20T10:00:00");
		configDoNumero("ia_primeiro", "2026-10-01T00:00:00");
		assertThat(json("/api/cliente/atendimento/" + NUMERO).has("acompanhado_ate")).isFalse();
	}

	@Test
	void cax11_3_data_vencida_o_modo_segue_acompanhado() {
		sql("UPDATE atendimento_config SET modo = 'sombra', acompanhado_ate = '2026-10-01T10:00:00' WHERE numero_id = " + NUMERO);
		var acompanhado = json("/api/cliente/atendimento/" + NUMERO);
		assertThat(acompanhado.get("como_responde").asString()).isEqualTo("acompanhado");
		assertThat(acompanhado.get("acompanhado_ate").asString()).startsWith("2026-10-01T10:00:00");
		assertThat(comoSuperusuario("SELECT modo FROM atendimento_config WHERE numero_id = " + NUMERO)).isEqualTo("sombra");
	}

	// --- CAX11.5 e CAX11.6 ---

	private static void retomada(boolean ligada, String pausadaPor) {
		sql("INSERT INTO retomada_config (numero_id, ligada, tentativas_json, pausada_por, atualizado_em) VALUES (" + NUMERO + ", " + ligada
				+ ", '[{\"apos_dias\":1,\"texto\":\"a\"},{\"apos_dias\":3,\"texto\":\"b\"},{\"apos_dias\":7,\"texto\":\"c\"}]'::jsonb, "
				+ (pausadaPor == null ? "NULL" : "'" + pausadaPor + "'") + ", '2026-10-01T00:00:00')");
	}

	private static void quatroRetomadasDuasResponderam() {
		for (int i = 0; i < 4; i++) {
			conversa(700 + i, i);
			sql("INSERT INTO retomada_envio (conversa_id, inicio_da_sequencia, tentativa, estado, reservada_em, enviada_em) VALUES (" + (700 + i)
					+ ", '2026-10-05T10:00:00', 1, 'enviada', '2026-10-10T10:00:00', '2026-10-10T10:00:05')");
			if (i < 2) {
				sql("INSERT INTO atendimento_evento (conversa_id, tipo, origem, criado_em) VALUES (" + (700 + i)
						+ ", 'retomada_respondida', 'sistema', '2026-10-10T12:00:00')");
			}
		}
	}

	@Test
	void cax11_5_retomada_ligada_so_leitura_com_as_tentativas_e_as_contagens() {
		retomada(true, null);
		quatroRetomadasDuasResponderam();
		var retomada = json("/api/cliente/atendimento/" + NUMERO).get("retomada");
		assertThat(retomada.get("estado").asString()).isEqualTo("ligada");
		assertThat(retomada.get("tentativas_dias")).hasSize(3);
		assertThat(retomada.get("tentativas_dias").get(0).asInt()).isEqualTo(1);
		assertThat(retomada.get("tentativas_dias").get(2).asInt()).isEqualTo(7);
		assertThat(retomada.get("enviadas_30_dias").asLong()).isEqualTo(4);
		assertThat(retomada.get("responderam_30_dias").asLong()).isEqualTo(2);
		// nunca o texto das mensagens
		assertThat(retomada.toString()).doesNotContain("\"texto\"");
	}

	@Test
	void cax11_6_estados_desligada_pausada_e_o_cliente_nao_grava() {
		assertThat(json("/api/cliente/atendimento/" + NUMERO).get("retomada").get("estado").asString()).as("sem linha").isEqualTo("desligada");
		retomada(false, null);
		assertThat(json("/api/cliente/atendimento/" + NUMERO).get("retomada").get("estado").asString()).isEqualTo("desligada");
		sql("UPDATE retomada_config SET ligada = true, pausada_por = 'falhas' WHERE numero_id = " + NUMERO);
		assertThat(json("/api/cliente/atendimento/" + NUMERO).get("retomada").get("estado").asString()).isEqualTo("pausada");
		// o cliente não tem rota para gravar: o PUT da equipe, com a sessão do cliente, é 403
		var put = pedirFora("PUT", "/api/atendimento/numeros/" + NUMERO + "/retomada", token, "{\"ligada\":false}");
		assertThat(status(put)).isEqualTo(403);
		assertThat(comoSuperusuario("SELECT ligada::text FROM retomada_config WHERE numero_id = " + NUMERO)).isEqualTo("true");
	}

	// --- CAX13.2 e CAX13.3 ---

	private static void proximoPasso(long conversa, int indice, String situacao, String criadoEm) {
		sql("INSERT INTO proximo_passo (conversa_id, numero_id, wa_msg_id, nome, procedimento, preferencia_horario, situacao, criado_em, atualizado_em) VALUES ("
				+ conversa + ", " + NUMERO + ", 'w" + indice + "', 'Nome', 'Avaliacao', 'manha', '" + situacao + "', '" + criadoEm + "', '" + criadoEm + "')");
	}

	@Test
	void cax13_2_indicadores_trazem_retomadas_e_avaliacoes_do_periodo_iguais_ao_relatorio() {
		quatroRetomadasDuasResponderam();
		proximoPasso(700, 1, "marcado", "2026-10-12T10:00:00");
		proximoPasso(701, 2, "marcado", "2026-10-13T10:00:00");
		proximoPasso(702, 3, "pre_agendado", "2026-10-14T10:00:00");
		// fora do período
		proximoPasso(703, 4, "marcado", "2026-09-01T10:00:00");

		var ind = indicadores();
		assertThat(ind.get("retomadas").get("enviadas").asLong()).isEqualTo(4);
		assertThat(ind.get("retomadas").get("responderam").asLong()).isEqualTo(2);
		assertThat(ind.get("avaliacoes").get("marcados").asLong()).isEqualTo(2);
		assertThat(ind.get("avaliacoes").get("pre_agendados").asLong()).isEqualTo(1);
		var previa = json("/api/cliente/relatorios/previa?desde=2026-10-09&ate=2026-10-15").get("conteudo");
		assertThat(previa.get("retomadas").get("enviadas").asLong()).isEqualTo(ind.get("retomadas").get("enviadas").asLong());
		assertThat(previa.get("retomadas").get("responderam").asLong()).isEqualTo(ind.get("retomadas").get("responderam").asLong());
		assertThat(previa.get("proximos_passos").get("marcados").asLong()).isEqualTo(ind.get("avaliacoes").get("marcados").asLong());
		assertThat(previa.get("proximos_passos").get("pre_agendados").asLong()).isEqualTo(ind.get("avaliacoes").get("pre_agendados").asLong());
		// com um número escolhido o bloco não aparece
		var umNumero = json("/api/cliente/indicadores?desde=2026-10-09&ate=2026-10-15&numero_id=" + NUMERO);
		assertThat(umNumero.get("retomadas").isNull()).isTrue();
		assertThat(umNumero.get("avaliacoes").isNull()).isTrue();
	}

	@Test
	void cax13_3_o_inicio_conta_proximos_passos_so_no_periodo() {
		quatroRetomadasDuasResponderam();
		proximoPasso(700, 1, "marcado", "2026-10-12T10:00:00");
		proximoPasso(703, 4, "marcado", "2026-09-01T10:00:00");
		assertThat(inicio().get("proximos_passos").get("marcados").asLong()).as("a avaliação de setembro fica de fora").isEqualTo(1);
	}
}
