package br.com.confirmia.assistente.cliente;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalDateTime;
import java.util.ArrayList;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.context.TestPropertySource;

import br.com.confirmia.assistente.base.teste.PostgresDeTeste;
import tools.jackson.databind.JsonNode;

/**
 * Spec U5, lote 4 (U10 e U12): o caso exato do dono. 23 rodadas fora do horário em 7 conversas e 11 passagens para a equipe em 5 conversas: o destaque do Início conta conversas (7,
 * nunca mais que "Conversas atendidas"), a Visão geral da equipe segue contando rodadas (23), e o cartão de passadas diz as duas contagens. Sem conversa no período anterior, o servidor
 * diz que não há com quem comparar. Hoje é quinta 15/10/2026 14:30 (horário comercial das 8 às 12); o período é 09/10 a 15/10 e o anterior, 02/10 a 08/10.
 */
@TestPropertySource(properties = "assistente.painel-cliente.ativo=true")
class NumerosQueBatemDoClienteTest extends BaseDoPainelDoCliente {

	private static final String JID = "55429999900%02d@s.whatsapp.net";

	private String token;

	@BeforeEach
	void cenario() {
		token = usuarioDoCliente(2, USUARIO_DE_B, "bia.b", funcoesDoCliente());
		usuarioDoCliente(1, USUARIO_DE_A, "ana.a", funcoesDoCliente());
		numeroDoCliente(2, 201, "atend-b1", "conectado");
		// Sete conversas, na quarta à noite (fora do horário): duas com 4 rodadas e cinco com 3, 23 rodadas respondidas pela IA
		for (int i = 0; i < 7; i++) {
			conversaDeVariasRodadas(2, 301 + i, 201, i, i < 2 ? 4 : 3);
		}
		// 11 passagens em 5 conversas: 3 + 2 + 2 + 2 + 2
		int[] passagens = {3, 2, 2, 2, 2};
		for (int i = 0; i < passagens.length; i++) {
			for (int k = 0; k < passagens[i]; k++) {
				PostgresDeTeste.compartilhado().semearComoDono(2,
						"INSERT INTO atendimento_evento (conversa_id, tipo, de, para, origem, dados_json, criado_em) VALUES (" + (301 + i)
								+ ", 'estado_alterado', 'ia', 'humano', 'ia', '{}'::jsonb, '2026-10-14T23:" + (10 + k * 10) + ":00')");
			}
		}
		// A: movimento fora do horário que nunca pode vazar para B
		numeroDoCliente(1, 101, "atend-a1", "conectado");
		for (int i = 0; i < 4; i++) {
			conversaDeVariasRodadas(1, 401 + i, 101, 50 + i, 5);
		}
	}

	private static void conversaDeVariasRodadas(long cliente, long conversa, long numero, int indice, int rodadas) {
		String jid = String.format(JID, indice);
		var comandos = new ArrayList<String>();
		comandos.add(
				"INSERT INTO conversa (id, numero_id, jid, apelido, tipo_jid, criada_em) VALUES (" + conversa + ", " + numero + ", '" + jid + "', 'Contato "
						+ conversa + "', 'individual', '2026-10-14T20:00:00')");
		comandos.add("INSERT INTO atendimento_conversa (conversa_id, estado, atualizado_em) VALUES (" + conversa + ", 'ia', now())");
		LocalDateTime t = LocalDateTime.of(2026, 10, 14, 20, 0, 0);
		for (int r = 0; r < rodadas; r++) {
			comandos.add(
					"INSERT INTO mensagem (conversa_id, jid, papel, conteudo, criado_em) VALUES (" + conversa + ", '" + jid + "', 'user', 'oi', '" + t + "')");
			comandos.add("INSERT INTO mensagem (conversa_id, jid, papel, conteudo, criado_em) VALUES (" + conversa + ", '" + jid + "', 'assistant', 'ola', '"
					+ t.plusMinutes(1) + "')");
			t = t.plusMinutes(20);
		}
		PostgresDeTeste.compartilhado().semearComoDono(cliente, comandos.toArray(String[]::new));
	}

	private JsonNode inicio(String consulta) {
		var r = obterFora("/api/cliente/inicio" + consulta, token);
		assertThat(status(r)).as(texto(r)).isEqualTo(200);
		return corpo(r);
	}

	/** CAU5.10.1: 23 rodadas em 7 conversas. O destaque diz 7 (conversas), a Visão geral da equipe continua com as 23 rodadas e o destaque nunca passa das atendidas. */
	@Test
	void cau5_10_1_23_rodadas_em_7_conversas_o_destaque_conta_conversas() {
		var inicio = inicio("?dias=7");
		var equipe = corpo(obterFora("/api/atendimento/indicadores?desde=2026-10-09&ate=2026-10-15", token));
		assertThat(equipe.get("fora_do_horario").get("respondidas").asLong()).as("a Visão geral da equipe segue contando rodadas").isEqualTo(23);
		assertThat(inicio.get("atendidas").asLong()).isEqualTo(7);
		assertThat(inicio.get("fora_do_horario").asLong()).as("o destaque do Início conta conversas").isEqualTo(7);
		assertThat(inicio.get("fora_do_horario").asLong()).isLessThanOrEqualTo(inicio.get("atendidas").asLong());
	}

	/** CAU5.10.2: o mesmo filtro de número dos cartões. Um número sem horário não tem destaque; o número com horário tem o dele, sem somar o de A. */
	@Test
	void cau5_10_2_o_destaque_segue_o_filtro_de_numero_dos_cartoes() {
		numeroSemHorario();
		conversaDeVariasRodadas(2, 321, 202, 70, 2);
		var todos = inicio("?dias=7");
		// o número sem horário não entra no destaque, mas as conversas dele entram em "atendidas"
		assertThat(todos.get("atendidas").asLong()).isEqualTo(8);
		assertThat(todos.get("fora_do_horario").asLong()).isEqualTo(7);
		assertThat(inicio("?dias=7&numero_id=201").get("fora_do_horario").asLong()).isEqualTo(7);
		var so202 = inicio("?dias=7&numero_id=202");
		assertThat(so202.get("atendidas").asLong()).isEqualTo(1);
		assertThat(so202.get("fora_do_horario").isNull()).as("sem horário no número, o destaque pede para definir o horário").isTrue();
	}

	private static void numeroSemHorario() {
		PostgresDeTeste.compartilhado().semearComoDono(2,
				"INSERT INTO numero (id, instancia, apelido, telefone, status, criado_em) VALUES (202, 'atend-b2', 'Segundo', '550000000202', 'conectado', now())",
				"INSERT INTO atendimento_config (numero_id, modo, horario_json, fuso, atualizado_em) VALUES (202, 'ia_primeiro', '{}', 'America/Sao_Paulo', now())");
	}

	/** CAU5.12.1: 11 passagens em 5 conversas, no Início e nos Indicadores do cliente. */
	@Test
	void cau5_12_1_11_passagens_em_5_conversas() {
		var inicio = inicio("?dias=7");
		assertThat(inicio.get("passadas_para_a_equipe").asLong()).isEqualTo(11);
		assertThat(inicio.get("passadas_em_conversas").asLong()).isEqualTo(5);
		var indicadores = corpo(obterFora("/api/cliente/indicadores?desde=2026-10-09&ate=2026-10-15", token));
		assertThat(indicadores.get("transferencias").get("total").asLong()).isEqualTo(11);
		assertThat(indicadores.get("transferencias").get("conversas").asLong()).isEqualTo(5);
		assertThat(indicadores.get("conversas_atendidas").asLong()).isEqualTo(7);
	}

	/** CAU5.10.3: sem conversa no período anterior, o servidor diz que ele não existe; com conversa, diz que existe. */
	@Test
	void cau5_10_3_sem_periodo_anterior_o_servidor_avisa() {
		assertThat(inicio("?dias=7").get("anterior").get("existe").asBoolean()).isFalse();
		// uma conversa de 5/10 (dentro de 02/10 a 08/10)
		PostgresDeTeste.compartilhado().semearComoDono(2,
				"INSERT INTO conversa (id, numero_id, jid, apelido, tipo_jid, criada_em) VALUES (350, 201, '5542999990099@s.whatsapp.net', 'Contato 350', 'individual', '2026-10-05T10:00:00')",
				"INSERT INTO atendimento_conversa (conversa_id, estado, atualizado_em) VALUES (350, 'ia', now())",
				"INSERT INTO mensagem (conversa_id, jid, papel, conteudo, criado_em) VALUES (350, '5542999990099@s.whatsapp.net', 'user', 'oi', '2026-10-05T10:00:00')",
				"INSERT INTO mensagem (conversa_id, jid, papel, conteudo, criado_em) VALUES (350, '5542999990099@s.whatsapp.net', 'assistant', 'ola', '2026-10-05T10:01:00')");
		var inicio = inicio("?dias=7");
		assertThat(inicio.get("anterior").get("existe").asBoolean()).isTrue();
		assertThat(inicio.get("anterior").get("atendidas").asLong()).isEqualTo(1);
	}

	/** CAU5.12.2: por dia, "respondidas pela IA" é quem a IA respondeu primeiro naquele dia, sem tirar as que depois passaram; "resolvidas sozinha" é outra taxa, com a regra "sem passagem". */
	@Test
	void cau5_12_2_a_taxa_de_resolvidas_e_a_coluna_do_dia_sao_duas_contas_diferentes() {
		// a IA respondeu de verdade na quarta (um pedido real por conversa): só assim o dia entra na base da taxa
		for (int i = 0; i < 7; i++) {
			PostgresDeTeste.compartilhado().semearComoDono(2,
					"INSERT INTO atendimento_pedido (pedido_id, conversa_id, modo, iniciado_em, concluido_em) VALUES ('p-" + i + "', " + (301 + i)
							+ ", 'real', '2026-10-14T20:00:00', '2026-10-14T20:00:05')");
		}
		var indicadores = corpo(obterFora("/api/cliente/indicadores?desde=2026-10-09&ate=2026-10-15", token));
		// 5 das 7 conversas passaram para a equipe: só 2 foram resolvidas pela IA sozinha
		assertThat(indicadores.get("resolvidas_pela_ia").get("resolvidas").asLong()).isEqualTo(2);
		assertThat(indicadores.get("resolvidas_pela_ia").get("conversas").asLong()).isEqualTo(7);
		long ia = 0;
		for (var dia : indicadores.get("por_dia")) {
			ia += dia.get("respondidas_ia").asLong();
		}
		assertThat(ia).as("a coluna do dia conta as 7 conversas que a IA respondeu, passadas ou não: por isso ela se chama 'Respondidas pela IA'").isEqualTo(7);
	}
}
