package br.com.confirmia.assistente.atendimento.ensaio;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.DayOfWeek;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.springframework.test.context.TestPropertySource;

import br.com.confirmia.assistente.agentes.PonteDasFalsas;
import br.com.confirmia.assistente.agentes.PonteDasFalsas.Nuvem;

import tools.jackson.databind.JsonNode;

/**
 * Ensaio da primeira clinica, passo 7 (VR): a retomada de quem parou de responder, com a chave ligada e o modelo de estetica completo. Nada sai de verdade: o envio e
 * a Evolution falsa do loopback e o tempo anda so pelo relogio injetado. Confere o agendamento (nada antes do vencimento, so dentro da janela), o anti-ban (um envio por
 * vez, com o intervalo entre eles), a lista de supressao (quem pediu para parar), o escopo (conversa com a equipe nao e retomada) e a parada por resposta.
 */
@TestPropertySource(properties = "assistente.modelo-de-nicho.local=classpath*:nichos-completos")
@Timeout(600)
class EnsaioRetomadaTest extends BaseDoEnsaio {

	private static final LocalDateTime SEXTA_1430 = LocalDateTime.of(2026, 10, 16, 14, 30);
	private static final String PACIENTE_4 = "5542999990014@s.whatsapp.net";

	private JsonNode ligarARetomada(Clinica c) {
		String url = "/api/atendimento/numeros/" + c.numeroId + "/retomada";
		var atual = httpGet(url, c.tokenDeAcesso);
		assertThat(status(atual)).as(texto(atual)).isEqualTo(200);
		JsonNode tentativas = corpo(atual).get("tentativas");
		assertThat(tentativas).hasSize(3);
		var r = http("PUT", url, c.tokenDeAcesso, "{\"ligada\":true,\"tentativas\":" + tentativas + "}");
		assertThat(status(r)).as(texto(r)).isEqualTo(200);
		assertThat(corpo(r).get("ligada").asBoolean()).isTrue();
		return corpo(r);
	}

	/** Anda de {@code de} a {@code ate} (inclusive) em passos, uma volta da retomada em cada parada; devolve os instantes em que algo saiu (um por tentativa). */
	private List<LocalDateTime> andar(LocalDateTime de, LocalDateTime ate, Duration passo) {
		var saidas = new ArrayList<LocalDateTime>();
		for (LocalDateTime t = de; !t.isAfter(ate); t = t.plus(passo)) {
			relogio.definir(t);
			int n = voltaDaRetomada();
			for (int i = 0; i < n; i++) {
				saidas.add(t);
			}
		}
		return saidas;
	}

	private int quantasEntregas(Clinica c, String jid) {
		return enviosDe(c.instancia, jid).size();
	}

	@Test
	void passo7_a_retomada_agenda_dentro_da_janela_envia_uma_vez_respeita_o_intervalo_a_supressao_e_a_resposta_do_paciente() {
		var c = ate4();
		var config = ligarARetomada(c);
		var nomes = new java.util.ArrayList<String>();
		config.get("dias_da_semana").forEach(n -> nomes.add(n.asString()));
		var porNome = java.util.Map.of("seg", DayOfWeek.MONDAY, "ter", DayOfWeek.TUESDAY, "qua", DayOfWeek.WEDNESDAY, "qui", DayOfWeek.THURSDAY, "sex",
				DayOfWeek.FRIDAY, "sab", DayOfWeek.SATURDAY, "dom", DayOfWeek.SUNDAY);
		Set<DayOfWeek> dias = nomes.stream().map(porNome::get).collect(java.util.stream.Collectors.toSet());
		assertThat(dias).contains(DayOfWeek.SATURDAY);
		var tentativas = config.get("tentativas");
		String texto1 = tentativas.get(0).get("texto").asString();
		String texto2 = tentativas.get(1).get("texto").asString();

		// quatro pacientes: dois que a IA atendeu e pararam, um que a equipe assumiu e um que pediu para parar
		assertThat(pacienteEResposta(c, PACIENTE_1, "WAENSAIO-R1", "Oi, quanto custa uma limpeza de pele?", "Maria",
				Nuvem.responder("Ola! A avaliacao e gratuita."))).isEqualTo(1);
		assertThat(pacienteEResposta(c, PACIENTE_4, "WAENSAIO-R4", "Oi, tem horario?", "Carla", Nuvem.responder("Ola! Posso ver para voce."))).isEqualTo(1);
		assertThat(pacienteEResposta(c, PACIENTE_2, "WAENSAIO-R2", "Quero falar com uma pessoa", "Joana", Nuvem.transferir("pediu atendente", null)))
				.isEqualTo(1);
		assertThat(pacienteEResposta(c, PACIENTE_3, "WAENSAIO-R3", "Oi, tudo bem?", "Bia", Nuvem.responder("Ola! Em que posso ajudar?"))).isEqualTo(1);
		// "PARE": a IA confirma e encerra (a instrucao do modelo) e o contato entra na lista de supressao
		assertThat(pacienteEResposta(c, PACIENTE_3, "WAENSAIO-R3B", "PARE", "Bia", Nuvem.responder("Tudo bem! Nao vamos mais te enviar mensagens.")))
				.isEqualTo(1);
		int pedidosDaIa = PonteDasFalsas.nuvemPedidos().size();
		assertThat(escalar(c.clienteId, Long.class, "SELECT count(*) FROM contato_sem_retomada WHERE jid = ?", PACIENTE_3)).as("lista de supressao")
				.isEqualTo(1L);
		int antes = envios().size();

		// 1. antes do vencimento (1 dia depois da ultima mensagem da IA): nada, nem linha de reserva
		assertThat(andar(SEXTA_1430.plusMinutes(5), SEXTA_1430.plusDays(1).minusMinutes(5), Duration.ofMinutes(60))).as("antes do vencimento").isEmpty();
		assertThat(escalar(c.clienteId, Long.class, "SELECT count(*) FROM retomada_envio")).isZero();
		assertThat(envios()).hasSize(antes);

		// 2. no vencimento (sorteio de 0 a 30 min por conversa): sai uma por vez, com o intervalo do anti-ban, so dentro da janela
		var saidas = andar(SEXTA_1430.plusDays(1).minusMinutes(4), SEXTA_1430.plusDays(1).plusHours(2), Duration.ofMinutes(1));
		assertThat(saidas).as("a tentativa 1 de cada uma das duas conversas, uma por volta").hasSize(2);
		assertThat(Duration.between(saidas.get(0), saidas.get(1)).getSeconds()).as("intervalo minimo entre duas retomadas do mesmo numero (45 s)")
				.isGreaterThanOrEqualTo(45);
		for (LocalDateTime t : saidas) {
			assertThat(t.toLocalTime()).isBetween(java.time.LocalTime.of(9, 0), java.time.LocalTime.of(19, 0));
			assertThat(dias).contains(t.getDayOfWeek());
			assertThat(t).isAfterOrEqualTo(SEXTA_1430.plusDays(1));
		}
		assertThat(enviosDe(c.instancia, PACIENTE_1)).containsExactly("Ola! A avaliacao e gratuita.", texto1);
		assertThat(enviosDe(c.instancia, PACIENTE_4)).containsExactly("Ola! Posso ver para voce.", texto1);
		assertThat(enviosDe(c.instancia, PACIENTE_2)).as("conversa com a equipe nao e retomada").hasSize(1);
		assertThat(enviosDe(c.instancia, PACIENTE_3)).as("quem pediu para parar nao e retomado").hasSize(2);
		assertThat(texto1).doesNotContain("Maria").doesNotContain("Carla").doesNotContain("limpeza");

		// o registro: reserva fechada, a mensagem como da clinica, o estado intacto e a mensagem_enviada (garantia 8)
		var reservas = linhas(c.clienteId, "SELECT conversa_id, tentativa, estado, wa_msg_id FROM retomada_envio ORDER BY id");
		assertThat(reservas).hasSize(2);
		for (var r : reservas) {
			assertThat(r).containsEntry("estado", "enviada");
			assertThat(numero(r.get("tentativa"))).isEqualTo(1L);
			assertThat(r.get("wa_msg_id")).isNotNull();
			assertThat(escalar(c.clienteId, Long.class, "SELECT count(*) FROM mensagem_enviada WHERE wa_msg_id = ?", r.get("wa_msg_id"))).as("mensagem_enviada")
					.isEqualTo(1L);
		}
		long conversa1 = conversaDaClinica(c, PACIENTE_1);
		assertThat(escalar(c.clienteId, String.class, "SELECT papel FROM mensagem WHERE conversa_id = ? ORDER BY id DESC LIMIT 1", conversa1))
				.isEqualTo("atendente");
		assertThat(escalar(c.clienteId, String.class, "SELECT estado FROM atendimento_conversa WHERE conversa_id = ?", conversa1)).isEqualTo("ia");
		assertThat(escalar(c.clienteId, Long.class, "SELECT count(*) FROM atendimento_evento WHERE tipo = 'retomada_enviada'")).isEqualTo(2L);

		// 3. idempotencia: mais voltas no mesmo dia, nada de segunda via
		assertThat(andar(SEXTA_1430.plusDays(1).plusHours(2).plusMinutes(1), SEXTA_1430.plusDays(1).plusHours(8), Duration.ofMinutes(5))).isEmpty();
		assertThat(escalar(c.clienteId, Long.class, "SELECT count(*) FROM retomada_envio")).isEqualTo(2L);

		// 4. a Carla responde (e a IA decide nao responder): a sequencia dela para; a da Maria segue (tentativa 2, 3 dias depois da IA)
		relogio.definir(SEXTA_1430.plusDays(2).plusHours(12));
		PonteDasFalsas.nuvemRoteiro(Nuvem.naoResponder("agradecimento"));
		pacienteDiz(c, PACIENTE_4, "WAENSAIO-R4B", "Obrigada, vou ver!", "Carla");
		vencer();
		rodarAgendador();
		assertThat(escalar(c.clienteId, Long.class, "SELECT count(*) FROM atendimento_evento WHERE tipo = 'retomada_respondida'")).isEqualTo(1L);
		var segunda = andar(SEXTA_1430.plusDays(3).minusMinutes(4), SEXTA_1430.plusDays(3).plusHours(3), Duration.ofMinutes(1));
		assertThat(segunda).as("so a tentativa 2 da Maria").hasSize(1);
		assertThat(enviosDe(c.instancia, PACIENTE_1)).containsExactly("Ola! A avaliacao e gratuita.", texto1, texto2);
		assertThat(quantasEntregas(c, PACIENTE_4)).as("a Carla respondeu: nada mais dela").isEqualTo(2);
		assertThat(envios()).as("nada saiu por outra instancia").allMatch(e -> e.instancia().equals(c.instancia));
		assertThat(PonteDasFalsas.nuvemPedidos().size()).as("a retomada nao chama a IA").isEqualTo(pedidosDaIa + 1);
	}

	@Test
	void passo7_com_a_chave_ligada_mas_a_retomada_desligada_no_numero_nada_e_enviado() {
		var c = ate4();
		assertThat(pacienteEResposta(c, PACIENTE_1, "WAENSAIO-R10", "Oi", "Maria", Nuvem.responder("Ola!"))).isEqualTo(1);
		var saidas = andar(SEXTA_1430.plusDays(1), SEXTA_1430.plusDays(8), Duration.ofMinutes(30));
		assertThat(saidas).isEmpty();
		assertThat(escalar(c.clienteId, Long.class, "SELECT count(*) FROM retomada_envio")).isZero();
		assertThat(enviosDe(c.instancia, PACIENTE_1)).containsExactly("Ola!");
	}

	@Test
	void passo7_com_o_cliente_suspenso_a_retomada_nao_envia() {
		var c = ate4();
		ligarARetomada(c);
		assertThat(pacienteEResposta(c, PACIENTE_1, "WAENSAIO-R20", "Oi", "Maria", Nuvem.responder("Ola!"))).isEqualTo(1);
		br.com.confirmia.assistente.base.teste.PostgresDeTeste.compartilhado().semearComoDono(c.clienteId,
				"UPDATE cliente SET situacao = 'suspenso' WHERE id = " + c.clienteId);
		var saidas = andar(SEXTA_1430.plusDays(1), SEXTA_1430.plusDays(3), Duration.ofMinutes(15));
		assertThat(saidas).as("cliente suspenso nao recebe retomada").isEmpty();
		assertThat(enviosDe(c.instancia, PACIENTE_1)).containsExactly("Ola!");
	}
}
