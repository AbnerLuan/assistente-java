package br.com.confirmia.assistente.atendimento;

import static org.assertj.core.api.Assertions.assertThat;

import java.sql.Connection;
import java.sql.SQLException;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import br.com.confirmia.assistente.agentes.PonteDasFalsas;
import br.com.confirmia.assistente.agentes.PonteDasFalsas.Nuvem;
import br.com.confirmia.assistente.base.teste.ForaDoContexto;
import br.com.confirmia.assistente.base.teste.PostgresDeTeste;

/**
 * QA da F3b com dois clientes de verdade no agendador do ATENDIMENTO nuvem: CAF3.19 (a resposta de B sai mesmo com o teto de mensagens por hora atingido) e
 * CAF3.17 (B estourado no custo do mês é transferido sem a IA, e A, sem limite, segue respondendo na mesma volta).
 */
@Timeout(240)
class LimitesDoAgendadorEntreClientesQaTest extends BaseDaNuvem {

	private static final long NUMERO_DE_B = 201;
	private static final long CONVERSA_DE_B = 201;

	@BeforeEach
	void semearB() {
		var banco = PostgresDeTeste.compartilhado();
		banco.semearComoDono(2, "INSERT INTO cliente (id, nome) VALUES (2, 'B')");
		banco.semearComoDono(2,
				"INSERT INTO numero (id, instancia, apelido, principal, ativo, status, criado_em) VALUES (" + NUMERO_DE_B
						+ ", 'atend-cliente-b', 'B', false, true, 'conectado', now())",
				"INSERT INTO atendimento_config (numero_id, modo, ia_base, atualizado_em) VALUES (" + NUMERO_DE_B
						+ ", 'ia_primeiro', E'## Serviços e preços\nLimpeza de pele: R$ 150', now())",
				"INSERT INTO conversa (id, numero_id, jid, apelido, tipo_jid, destino_tipo, destino_modulo, autorizada, criada_em) VALUES (" + CONVERSA_DE_B
						+ ", " + NUMERO_DE_B + ", '" + CLI2 + "', 'B', 'individual', 'MODULO', 'atendimento', true, now())",
				"INSERT INTO atendimento_conversa (conversa_id, estado, responder_em, atualizado_em) VALUES (" + CONVERSA_DE_B
						+ ", 'ia', '2026-10-16T14:30:09', now())",
				"INSERT INTO mensagem (conversa_id, jid, papel, conteudo, criado_em) VALUES (" + CONVERSA_DE_B + ", '" + CLI2 + "', 'user', 'oi de B', "
						+ "'2026-10-16T14:30:00')");
		evo.instancia("atend-cliente-b", "open", "5500000000031@s.whatsapp.net");
	}

	private String doBanco(String sql) {
		try (Connection c = PostgresDeTeste.compartilhado().comoSuperusuario().getConnection(); var s = c.createStatement(); var rs = s.executeQuery(sql)) {
			return rs.next() ? rs.getString(1) : null;
		}
		catch (SQLException erro) {
			throw new IllegalStateException(erro);
		}
	}

	private void voltas() {
		for (int i = 0; i < 4; i++) {
			var futuros = ForaDoContexto.chamar(agendador::ciclo);
			if (futuros.isEmpty()) {
				break;
			}
			esperar(futuros);
		}
	}

	@Test
	void caf3_19_qa_a_resposta_do_agendador_de_b_sai_com_tres_enviadas_na_ultima_hora_e_teto_de_tres() {
		PonteDasFalsas.nuvemPadrao(Nuvem.responder("Resposta de B"));
		PostgresDeTeste.compartilhado().semearComoDono(2, "INSERT INTO limite_do_cliente (tenant_id, mensagens_por_hora) VALUES (2, 3)",
				"INSERT INTO mensagem_enviada (numero_id, wa_msg_id, enviada_em) VALUES (" + NUMERO_DE_B + ", 'q1', '2026-10-16T14:05:00')",
				"INSERT INTO mensagem_enviada (numero_id, wa_msg_id, enviada_em) VALUES (" + NUMERO_DE_B + ", 'q2', '2026-10-16T14:10:00')",
				"INSERT INTO mensagem_enviada (numero_id, wa_msg_id, enviada_em) VALUES (" + NUMERO_DE_B + ", 'q3', '2026-10-16T14:15:00')");
		vencer(20);
		voltas();
		assertThat(PonteDasFalsas.nuvemPedidos()).as("a IA respondeu a B").hasSize(1);
		assertThat(enviadasAo(CLI2)).as("a resposta saiu: só o proativo é bloqueado").contains("Resposta de B");
		assertThat(doBanco("SELECT count(*) FROM mensagem WHERE conversa_id = " + CONVERSA_DE_B + " AND papel = 'assistant'")).isEqualTo("1");
	}

	@Test
	void caf3_17_qa_b_estourado_no_mes_e_transferido_sem_ia_e_a_segue_respondendo_na_mesma_volta() {
		PonteDasFalsas.nuvemPadrao(Nuvem.responder("Resposta de A"));
		PostgresDeTeste.compartilhado().semearComoDono(2, "INSERT INTO limite_do_cliente (tenant_id, custo_ia_mes_usd) VALUES (2, 10)",
				"INSERT INTO uso (conversa_id, jid, modelo, tipo, custo_usd, criado_em) VALUES (" + CONVERSA_DE_B + ", '" + CLI2
						+ "', 'm', 'atendimento_resposta', 10, '2026-10-16T13:00:00')");
		// o consumo de A é enorme e não conta para B (nem bloqueia A, sem limite)
		clienteEm("atend-a", numA, CLI, "primeira");
		long conversaDeA = conversaId(numA, CLI);
		limiteDaConversa(conversaDeA, null);
		config(numA, "modo", "ia_primeiro");
		int antes = mensagensDe(numA, CLI).size();
		postar("atend-a", msg(CLI).texto("oi").push("Maria"));
		esperarMensagens(numA, CLI, antes + 1);
		semearUso(conversaDeA, CLI, 5000, "atendimento_resposta", "2026-10-16T13:00:00");
		vencer(20);
		voltas();
		assertThat(PonteDasFalsas.nuvemPedidos()).as("só A chamou a IA").hasSize(1);
		assertThat(enviadasAo(CLI)).contains("Resposta de A");
		assertThat(doBanco("SELECT motivo_transferencia FROM atendimento_conversa WHERE conversa_id = " + CONVERSA_DE_B)).isEqualTo("limite_custo");
		assertThat(doBanco("SELECT estado FROM atendimento_conversa WHERE conversa_id = " + CONVERSA_DE_B)).isEqualTo("humano");
		assertThat(enviadasAo(CLI2)).as("B recebe só a mensagem de transferência (a do número dele)")
				.containsExactly("Vou chamar um atendente para te ajudar, só um momento.");
		assertThat(doBanco("SELECT count(*) FROM aviso_de_limite WHERE tenant_id = 1")).isEqualTo("0");
		assertThat(doBanco("SELECT count(*) FROM aviso_de_limite WHERE tenant_id = 2 AND tipo = 'custo_ia_mes' AND limiar = 100")).isEqualTo("1");
	}
}
