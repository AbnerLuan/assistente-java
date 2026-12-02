package br.com.confirmia.assistente.atendimento.agenda;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.util.Map;

import org.junit.jupiter.api.Test;

import br.com.confirmia.assistente.agenda.Autor;

/**
 * CAG6.4 e CAG6.6 (DG6.5 e DG6.6): "sim" dentro do prazo vira o mesmo compromisso {@code marcado} (aprovado pela IA), sem novo compromisso, e a entrada fica {@code atendida}; em
 * {@code sugere} o pendente fica à espera da equipe; "não" cancela a oferta e a vaga vai à próxima; quem responde "sim" depois de a oferta expirar e outro tomar o horário recebe
 * {@code horario_ocupado} com alternativas, nunca "marcado".
 */
class RespostaDaOfertaTest extends BaseDaEspera {

	private static final String INICIO = "2026-10-22T15:00:00-03:00";

	private long ofertaDe(long esperaId) {
		return jdbc.sql("SELECT compromisso_id FROM agenda_espera WHERE id = ?").param(esperaId).query(Long.class).single();
	}

	private void ofertarA(long conversa) {
		entrar(conversa, dias(), periodos());
		liberar(ocupar(quintaProxima(15, 0)));
		assertThat(lacoDaEspera.voltarEmCadaCliente()).isEqualTo(1);
	}

	@Test
	void cag6_6_sim_dentro_do_prazo_aprova_a_propria_oferta_e_a_entrada_fica_atendida() {
		ligar("ia_primeiro");
		long ana = conversaDe(CLI, "Ana");
		ofertarA(ana);
		long oferta = jdbc.sql("SELECT id FROM agenda_compromisso WHERE wa_msg_id LIKE 'espera:%'").query(Long.class).single();

		roteiro(ferramenta("agenda_marcar", Map.of("servico_id", 1, "inicio", INICIO, "nome", "Ana")), responder("Marcado: quinta, 22/10, às 15:00. Até lá!"));
		cicloCom("sim");

		assertThat(chamadas().getFirst().usuario()).contains("oferta da lista de espera, vale até 17:30");
		assertThat(contarDaAgenda("agenda_compromisso")).as("o mesmo compromisso, sem outro novo").isEqualTo(2);
		var c = jdbc.sql("SELECT situacao FROM agenda_compromisso WHERE id = ?").param(oferta).query(String.class).single();
		assertThat(c).isEqualTo("marcado");
		assertThat(jdbc.sql("SELECT origem FROM agenda_evento WHERE compromisso_id = ? AND tipo = 'aprovado'").param(oferta).query(String.class).single())
				.isEqualTo("ia");
		assertThat(situacaoDaEntrada(jdbc.sql("SELECT id FROM agenda_espera").query(Long.class).single())).isEqualTo("atendida");
		assertThat(enviadasAo(CLI)).last().asString().startsWith("Marcado: quinta, 22/10");
		assertThat(contarDaAgenda("agenda_ocupacao")).isEqualTo(1);
	}

	@Test
	void cag6_6_em_sugere_o_pendente_fica_com_a_equipe_e_a_aprovacao_dela_atende_a_entrada() {
		semearAg("UPDATE agenda SET modo_ia = 'sugere' WHERE id = 1");
		ligar("ia_primeiro");
		long ana = conversaDe(CLI, "Ana");
		ofertarA(ana);
		long esperaId = jdbc.sql("SELECT id FROM agenda_espera").query(Long.class).single();
		long oferta = ofertaDe(esperaId);

		roteiro(ferramenta("agenda_marcar", Map.of("servico_id", 1, "inicio", INICIO, "nome", "Ana")), responder("Reservei, a equipe confirma."));
		cicloCom("sim");

		assertThat(jdbc.sql("SELECT situacao FROM agenda_compromisso WHERE id = ?").param(oferta).query(String.class).single()).isEqualTo("pendente");
		assertThat(jdbc.sql("SELECT (pendente_ate > ?::timestamptz + interval '2 hours') FROM agenda_compromisso WHERE id = ?")
				.params(java.time.OffsetDateTime.ofInstant(relogio.instant(), java.time.ZoneOffset.UTC), oferta).query(Boolean.class).single())
				.as("pendente_ate passa a agora + a validade da agenda, não mais a da oferta").isTrue();
		assertThat(situacaoDaEntrada(esperaId)).isEqualTo("ofertada");
		assertThat(chamadas().getLast().json().path("messages").get(2).path("content").get(0).path("content").asString()).contains("aguardando_equipe");

		operacoesDaAgenda.aprovar(oferta, Autor.painel(7));
		lacoDaEspera.voltarEmCadaCliente();
		assertThat(situacaoDaEntrada(esperaId)).isEqualTo("atendida");
	}

	@Test
	void cag6_6_nao_cancela_a_oferta_e_a_vaga_vai_a_proxima() {
		ligar("ia_primeiro");
		long ana = conversaDe(CLI, "Ana");
		long bia = conversaDe(CLI2, "Bia");
		ofertarA(ana);
		var b = entrar(bia, dias(), periodos());
		long esperaDeAna = jdbc.sql("SELECT id FROM agenda_espera WHERE conversa_id = ?").param(ana).query(Long.class).single();
		long oferta = ofertaDe(esperaDeAna);

		roteiro(ferramenta("agenda_cancelar", Map.of("compromisso_id", oferta)), responder("Tudo bem, sem problemas."));
		cicloCom("não quero esse horário");
		assertThat(jdbc.sql("SELECT situacao FROM agenda_compromisso WHERE id = ?").param(oferta).query(String.class).single()).isEqualTo("cancelado");

		voltaDaEspera(200);
		assertThat(situacaoDaEntrada(esperaDeAna)).as("a que recusou volta a esperar").isEqualTo("ativa");
		assertThat(situacaoDaEntrada(b.id())).isEqualTo("ofertada");
		assertThat(ofertasRecebidas(CLI2)).hasSize(1);
		assertThat(ofertasRecebidas(CLI)).as("quem recusou não recebe o mesmo início de novo").hasSize(1);
	}

	@Test
	void cag6_6_nao_quero_mais_esperar_tira_a_entrada_e_a_oferta() {
		ligar("ia_primeiro");
		long ana = conversaDe(CLI, "Ana");
		ofertarA(ana);
		long esperaId = jdbc.sql("SELECT id FROM agenda_espera").query(Long.class).single();
		long oferta = ofertaDe(esperaId);

		roteiro(ferramenta("agenda_lista_de_espera", Map.of("servico_id", 1, "sair", true)), responder("Tirei você da lista."));
		cicloCom("não quero mais esperar");

		assertThat(situacaoDaEntrada(esperaId)).isEqualTo("saiu");
		assertThat(jdbc.sql("SELECT situacao FROM agenda_compromisso WHERE id = ?").param(oferta).query(String.class).single()).isEqualTo("cancelado");
		assertThat(contarDaAgenda("agenda_ocupacao")).isZero();
	}

	@Test
	void cag6_4_sim_depois_de_expirar_e_outro_ter_marcado_devolve_horario_ocupado_com_alternativas() {
		ligar("ia_primeiro");
		long ana = conversaDe(CLI, "Ana");
		ofertarA(ana);
		relogio.avancar(Duration.ofMinutes(31));
		operacoesDaAgenda.expirarVencidos();
		// outra pessoa marca o horário que reabriu
		ocupar(quintaProxima(15, 0));

		roteiro(ferramenta("agenda_marcar", Map.of("servico_id", 1, "inicio", INICIO, "nome", "Ana")), responder("Esse horário acabou de ser ocupado."));
		cicloCom("sim, quero");

		String resultado = chamadas().getLast().json().path("messages").get(2).path("content").get(0).path("content").asString();
		assertThat(resultado).contains("\"erro\":\"horario_ocupado\"").contains("alternativas");
		assertThat(enviadasAo(CLI).stream().filter(t -> t.startsWith("Marcado")).count()).as("nunca \"marcado\"").isZero();
		assertThat(jdbc.sql("SELECT count(*) FROM agenda_compromisso WHERE situacao = 'marcado' AND conversa_id = ?").param(ana).query(Long.class).single())
				.isZero();
	}
}
