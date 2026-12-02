package br.com.confirmia.assistente.logs;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.context.TestPropertySource;

import br.com.confirmia.assistente.base.teste.TesteDaEquipe;
import tools.jackson.databind.JsonNode;

/**
 * CAG8.6 (DG8.7): o código da agenda loga com a origem {@code agenda}; na ficha de um cliente (sessão de acesso da equipe) o filtro "agenda" traz só as linhas da agenda dele: nunca as de outro
 * cliente, nunca as do sistema e nenhuma com texto de contato.
 */
@TestPropertySource(properties = {"assistente.perfil=ATENDIMENTO", "assistente.evolution-instance=atend-teste", "assistente.painel-cliente.ativo=true"})
class LogsDaAgendaNaFichaTest extends TesteDaEquipe {

	private static final long B = 2;
	private static final long C = 3;

	@BeforeEach
	void semear() {
		criarCliente(B, "Cliente B", "ativo");
		criarCliente(C, "Cliente C", "ativo");
		comoSuperusuarioExecutar("DELETE FROM log_servidor",
				log("INFO", "agenda", "Agenda: confirmação enviada (compromisso 7)", String.valueOf(B)),
				log("WARNING", "agenda", "Agenda: envio pulado (agenda_desligada)", String.valueOf(B)),
				log("INFO", "assistente", "b: mensagem recebida", String.valueOf(B)),
				log("INFO", "agenda", "Agenda: confirmação enviada (compromisso 9)", String.valueOf(C)),
				log("INFO", "agenda", "Agenda: volta do laço", "NULL"));
	}

	private static String log(String nivel, String origem, String mensagem, String cliente) {
		return "INSERT INTO log_servidor (criado_em, nivel, origem, mensagem, cliente_id) VALUES (now(), '" + nivel + "', '" + origem + "', '" + mensagem
				+ "', " + cliente + ")";
	}

	private List<String> mensagens(String url, String token) {
		var r = obterFora(url, token);
		assertThat(status(r)).as(texto(r)).isEqualTo(200);
		var lista = new ArrayList<String>();
		for (JsonNode item : corpo(r).get("itens")) {
			lista.add(item.get("mensagem").asString());
		}
		return lista;
	}

	@Test
	void cag8_6_o_codigo_da_agenda_loga_com_a_origem_agenda_e_o_resto_da_aplicacao_continua_assistente() {
		assertThat(GravadorDeLogs.origemDoLogger("br.com.confirmia.assistente.agenda.application.OperacoesDaAgendaPadrao")).isEqualTo("agenda");
		assertThat(GravadorDeLogs.origemDoLogger("br.com.confirmia.assistente.agenda.infra.LacoDaExpiracao")).isEqualTo("agenda");
		assertThat(GravadorDeLogs.origemDoLogger("br.com.confirmia.assistente.atendimento.agenda.LacoDaConfirmacao")).isEqualTo("agenda");
		assertThat(GravadorDeLogs.origemDoLogger("br.com.confirmia.assistente.atendimento.Agendador")).isEqualTo("assistente");
		assertThat(GravadorDeLogs.origemDoLogger("br.com.confirmia.assistente.agendamentos.Outro")).isEqualTo("assistente");
		assertThat(GravadorDeLogs.origemDoLogger("org.springframework.web.Qualquer")).isEqualTo("org.springframework.web.Qualquer");
	}

	@Test
	void cag8_6_o_filtro_agenda_na_ficha_traz_so_os_logs_da_agenda_do_cliente_do_acesso() {
		String acessoB = tokenDaResposta(abrirAcesso(tokenDoDonoDaEquipe(), B, "ver", null));
		assertThat(mensagens("/api/logs?origem=agenda&limite=500", acessoB)).containsExactlyInAnyOrder("Agenda: confirmação enviada (compromisso 7)",
				"Agenda: envio pulado (agenda_desligada)");
		String acessoC = tokenDaResposta(abrirAcesso(tokenDoDonoDaEquipe(), C, "ver", null));
		assertThat(mensagens("/api/logs?origem=agenda&limite=500", acessoC)).containsExactly("Agenda: confirmação enviada (compromisso 9)");
		// sem o filtro a ficha traz as linhas do cliente de qualquer origem, e nunca a do sistema
		assertThat(mensagens("/api/logs?limite=500", acessoB)).hasSize(3).doesNotContain("Agenda: volta do laço");
	}
}
