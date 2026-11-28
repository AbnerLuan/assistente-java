package br.com.confirmia.assistente.atendimento.ensaio;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.time.Instant;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.springframework.test.context.TestPropertySource;

import br.com.confirmia.assistente.agentes.PonteDasFalsas.Nuvem;
import br.com.confirmia.assistente.base.teste.PostgresDeTeste;

import tools.jackson.databind.JsonNode;

/**
 * O Início do cliente com as retomadas (spec V, D8): {@code enviadas} conta conversas com tentativa enviada ou incerta no período, {@code responderam} conta, dessas, as que
 * têm resposta depois do envio (então {@code responderam <= enviadas}); cada clínica só vê as dela (RLS). Dado sintético, nada de rede.
 */
@TestPropertySource(properties = "assistente.modelo-de-nicho.local=classpath*:nichos-completos")
@Timeout(600)
class EnsaioInicioDasRetomadasTest extends BaseDoEnsaio {

	private Instant antes(Duration d) {
		return relogio.instant().minus(d);
	}

	private void envio(Clinica c, long conversa, int tentativa, String estado, Instant quando) {
		PostgresDeTeste.compartilhado().semearComoDono(c.clienteId,
				"INSERT INTO retomada_envio (conversa_id, inicio_da_sequencia, tentativa, estado, reservada_em, enviada_em) VALUES (" + conversa + ", '"
						+ antes(Duration.ofDays(30)) + "', " + tentativa + ", '" + estado + "', '" + quando + "', '" + quando + "')");
	}

	private void resposta(Clinica c, long conversa, Instant quando) {
		PostgresDeTeste.compartilhado().semearComoDono(c.clienteId,
				"INSERT INTO atendimento_evento (conversa_id, tipo, origem, dados_json, criado_em) VALUES (" + conversa
						+ ", 'retomada_respondida', 'sistema', '{}', '"
						+ quando + "')");
	}

	private long conversa(Clinica c, String jid, String id) {
		pacienteEResposta(c, jid, id, "oi, quanto custa?", "Maria", Nuvem.responder("Ola! A avaliacao e gratuita."));
		return conversaDaClinica(c, jid);
	}

	private JsonNode inicio(Clinica c) {
		var r = httpGet("/api/cliente/inicio?dias=7", c.token);
		assertThat(status(r)).as(texto(r)).isEqualTo(200);
		return corpo(r);
	}

	@Test
	void enviadas_e_responderam_contam_conversas_e_cada_clinica_ve_so_as_dela() {
		var a = ate4();
		long c1 = conversa(a, PACIENTE_1, "WAINI-1");
		long c2 = conversa(a, PACIENTE_2, "WAINI-2");
		long c3 = conversa(a, PACIENTE_3, "WAINI-3");
		// c1: duas tentativas na mesma conversa contam uma, e respondeu depois da segunda
		envio(a, c1, 1, "enviada", antes(Duration.ofHours(30)));
		envio(a, c1, 2, "enviada", antes(Duration.ofHours(3)));
		resposta(a, c1, antes(Duration.ofHours(1)));
		// c2: incerta conta como enviada; a resposta anterior ao envio não conta como resposta a ele
		resposta(a, c2, antes(Duration.ofHours(5)));
		envio(a, c2, 1, "incerta", antes(Duration.ofHours(4)));
		// c3: envio antes do período (e respondido): fora das duas contas; falhou também não conta
		envio(a, c3, 1, "enviada", antes(Duration.ofDays(20)));
		resposta(a, c3, antes(Duration.ofDays(19)));
		envio(a, c3, 2, "falhou", antes(Duration.ofHours(2)));

		var b = passo1("Clinica Beta Sintetica", "bia.souza@example.com");
		passo2(b);
		passo3(b);
		passo4(b);
		long cb = conversa(b, PACIENTE_1, "WAINI-4");
		envio(b, cb, 1, "enviada", antes(Duration.ofHours(2)));

		var retomadasA = inicio(a).get("retomadas");
		assertThat(retomadasA.get("enviadas").asLong()).isEqualTo(2L);
		assertThat(retomadasA.get("responderam").asLong()).isEqualTo(1L);
		var retomadasB = inicio(b).get("retomadas");
		assertThat(retomadasB.get("enviadas").asLong()).isEqualTo(1L);
		assertThat(retomadasB.get("responderam").asLong()).isZero();
		var proximos = inicio(a).get("proximos_passos");
		assertThat(proximos.get("pre_agendados").asLong()).isZero();
		assertThat(proximos.get("marcados").asLong()).isZero();
	}
}
