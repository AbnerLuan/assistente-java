package br.com.confirmia.assistente.atendimento.agenda;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import br.com.confirmia.assistente.agenda.infra.LacoDaExpiracao;
import br.com.confirmia.assistente.base.teste.ForaDoContexto;
import br.com.confirmia.assistente.base.teste.PostgresDeTeste;

/**
 * CAG8.1 (DG8.2), pelo lado das rotas e dos laços: com a agenda em uso (compromissos futuros, confirmação a enviar, pendente, entrada na espera), desligar a função pela rota da equipe
 * ({@code PUT /api/equipe/clientes/{id}/acessos/agenda}) faz o laço da confirmação não enviar nada, o da expiração não mexer em nada e as rotas da agenda responderem 404; nenhuma linha da
 * agenda é apagada; religar traz tudo de volta e o pendente vencido expira na primeira volta. O pedido à IA sem ferramentas é conferido em {@link DesligarAAgendaNaIaTest}; o grupo da AG7, na
 * integração da AG7.
 */
class DesligarAAgendaTest extends BaseDaAgendaNoPainel {

	private static final String[] TABELAS = {"agenda_compromisso", "agenda_evento", "agenda_ocupacao", "agenda_espera", "agenda_envio", "agenda_servico",
			"agenda_recurso", "agenda"};

	@Autowired
	LacoDaConfirmacao confirmacao;
	@Autowired
	LacoDaExpiracao expiracao;

	// O percurso liga cada cliente: tem de rodar numa thread sem o cliente que o teste liga em volta (como na produção)
	private int voltaDaConfirmacao() {
		return ForaDoContexto.chamar(confirmacao::voltarEmCadaCliente);
	}

	private int voltaDaExpiracao() {
		return ForaDoContexto.chamar(expiracao::voltarEmCadaCliente);
	}

	private long enviosAoWhatsApp() {
		return evo.pedidos().stream().filter(p -> p.caminho().contains("sendText")).count();
	}

	private long contar(String tabela) {
		return Long.parseLong(comoSuperusuario("SELECT count(*) FROM " + tabela + " WHERE tenant_id = " + CLIENTE));
	}

	private String situacao(long compromissoId) {
		return comoSuperusuario("SELECT situacao FROM agenda_compromisso WHERE id = " + compromissoId);
	}

	@Test
	void cag8_1_desligada_nada_sai_nada_e_apagado_as_rotas_dao_404_e_religar_traz_tudo_de_volta() {
		relogio.definir(java.time.LocalDateTime.of(2026, 12, 14, 17, 0));
		long outra = conversa("5542999990002@s.whatsapp.net");
		// terça 15/12 10:00 e 14:00: duas confirmações a enviar (a da véspera, às 17:00)
		compromisso(310, "painel", conversa, "marcado", "2026-12-15T10:00", "2026-12-15T11:00");
		compromisso(311, "painel", outra, "marcado", "2026-12-15T14:00", "2026-12-15T15:00");
		// criado_em pelo relógio do teste (cinco dias antes), não pelo now() do banco: a confirmação exige 24 h entre a marcação e o
		// horário, e com o now() real o teste reprovava a partir de 14/12/2026
		PostgresDeTeste.compartilhado().semearComoDono(CLIENTE,
				"UPDATE agenda_compromisso SET criado_em = " + l("2026-12-09T17:00") + " WHERE id IN (310, 311)");
		// um pendente da IA que vence às 17:30 e uma entrada na lista de espera
		PostgresDeTeste.compartilhado().semearComoDono(CLIENTE,
				"INSERT INTO agenda_compromisso (id, agenda_id, servico_id, conversa_id, contato_nome, inicio, fim, situacao, origem, pendente_ate, criado_em, atualizado_em) VALUES (312, "
						+ agendaId + ", " + limpeza + ", " + conversa + ", 'Contato 312', " + l("2026-12-16T10:00") + ", " + l("2026-12-16T11:00")
						+ ", 'pendente', 'ia', "
						+ l("2026-12-14T17:30") + ", now(), now())",
				"INSERT INTO agenda_evento (compromisso_id, tipo, origem, em) VALUES (312, 'criado', 'ia', " + l("2026-12-14T09:00") + ")",
				"INSERT INTO agenda_espera (agenda_id, conversa_id, servico_id, valido_ate, criado_em) VALUES (" + agendaId + ", " + conversa + ", " + limpeza
						+ ", '2026-12-30', now())");

		assertThat(voltaDaConfirmacao()).as("a primeira confirmação sai").isEqualTo(1);
		long enviadas = enviosAoWhatsApp();
		assertThat(enviadas).isEqualTo(1);

		long[] antes = new long[TABELAS.length];
		for (int i = 0; i < TABELAS.length; i++) {
			antes[i] = contar(TABELAS[i]);
		}

		mudarFuncao(false);
		relogio.avancar(Duration.ofMinutes(61));
		responsavel = tokenDoUsuario(290); // o token vence em uma hora, pelo relógio injetado

		assertThat(voltaDaConfirmacao()).as("desligada, o laço da confirmação não envia").isZero();
		assertThat(voltaDaExpiracao()).as("desligada, o laço da expiração não mexe em nada").isZero();
		assertThat(enviosAoWhatsApp()).as("nenhuma mensagem sai").isEqualTo(enviadas);
		assertThat(situacao(312)).as("o pendente fica congelado").isEqualTo("pendente");
		for (String rota : new String[]{"/api/cliente/agenda", "/api/cliente/agenda/configuracao", "/api/cliente/indicadores/agenda"}) {
			assertThat(status(get(responsavel, rota))).as(rota).isEqualTo(404);
		}
		for (int i = 0; i < TABELAS.length; i++) {
			assertThat(contar(TABELAS[i])).as("nenhuma linha de " + TABELAS[i] + " é apagada").isEqualTo(antes[i]);
		}

		mudarFuncao(true);

		assertThat(status(get(responsavel, "/api/cliente/agenda"))).as("religada, as rotas voltam").isEqualTo(200);
		assertThat(contar("agenda_compromisso")).isEqualTo(antes[0]);
		assertThat(voltaDaExpiracao()).as("o pendente vencido expira na primeira volta").isEqualTo(1);
		assertThat(situacao(312)).isEqualTo("cancelado");
		assertThat(comoSuperusuario("SELECT count(*) FROM agenda_evento WHERE compromisso_id = 312 AND tipo = 'expirado'")).isEqualTo("1");
		assertThat(contar("agenda_espera")).isEqualTo(antes[3]);
	}
}
