package br.com.confirmia.assistente.agentes;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.util.List;
import java.util.stream.Stream;

import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.api.Test;

/**
 * CA11b.12 (D4, central.py:1101-1137): o destino das rotinas e recalculado a cada volta; sem destino nada e enviado nem
 * consultado, com o WARNING do motivo no maximo uma vez por hora (Monotonico). Nunca vai para outra conversa, outro numero ou
 * grupo. {@code CENTRAL_NUMERO} esta definido neste contexto (5500000000001).
 */
@Timeout(300)
class DestinoDaRotinaTest extends BaseDaRotina {

	static final String CONVERSA = "Lembretes da Central não enviados: a conversa do dono da Central não existe ou não está autorizada";
	static final String PRINCIPAL = "Lembretes da Central esperando: o número principal não existe, está inativo ou desconectado";

	private void semDestino(Runnable preparo, String aviso) {
		preparo.run();
		falsa.lembretes.add(item());
		falsa.pendentes.add(rev());
		assertThat(volta()).isZero();
		assertThat(volta()).isZero();
		assertThat(voltaRev()).isZero();
		assertThat(central.pedidos()).as("nada e consultado").isEmpty();
		assertThat(tentativas()).isZero();
		assertThat(reservas()).isZero();
		assertThat(reservasRev()).isZero();
		assertThat(avisos(aviso)).as("uma vez por hora, por motivo: " + String.join("\n", log.linhas())).isEqualTo(1);
		// uma hora depois, avisa de novo
		relogio.avancar(Duration.ofSeconds(3601));
		volta();
		assertThat(avisos(aviso)).isEqualTo(2);
		assertThat(central.pedidos()).isEmpty();
	}

	// port: test_destino_indisponivel_nao_envia_nem_chama_a_central[nao_autorizada]
	@Test
	void ca11b_12_conversa_do_dono_nao_autorizada_nao_envia_nem_consulta() {
		semDestino(() -> jdbc.sql("UPDATE conversa SET autorizada = 0 WHERE id = ?").param(dono.id()).update(), CONVERSA);
	}

	// port: test_destino_indisponivel_nao_envia_nem_chama_a_central[sem_conversa]
	@Test
	void ca11b_12_sem_a_conversa_do_dono_nao_envia_nem_consulta() {
		semDestino(() -> jdbc.sql("DELETE FROM conversa WHERE id = ?").param(dono.id()).update(), CONVERSA);
	}

	// port: test_destino_indisponivel_nao_envia_nem_chama_a_central[principal_inativo]
	@Test
	void ca11b_12_numero_principal_inativo_nao_envia_nem_consulta() {
		semDestino(() -> jdbc.sql("UPDATE numero SET ativo = 0 WHERE principal = 1").update(), PRINCIPAL);
	}

	// port: test_destino_indisponivel_nao_envia_nem_chama_a_central[principal_desconectado], test_ca34_5_numero_principal_desconectado_nao_consulta
	@Test
	void ca11b_12_numero_principal_desconectado_nao_envia_nem_consulta() {
		semDestino(() -> jdbc.sql("UPDATE numero SET status = 'desconectado' WHERE principal = 1").update(), PRINCIPAL);
	}

	@Test
	void ca11b_12_sem_numero_principal_nao_envia_nem_consulta() {
		semDestino(() -> jdbc.sql("UPDATE numero SET principal = 0").update(), PRINCIPAL);
	}

	// port: test_destino_indisponivel_nao_envia_nem_chama_a_central[so_em_outro_numero], test_ca34_7_rotina_so_envia_para_a_conversa_do_dono_no_principal
	@Test
	void ca11b_12_conversa_do_dono_so_em_outro_numero_nao_serve() {
		long beta = numeroBeta();
		semDestino(() -> {
			jdbc.sql("DELETE FROM conversa WHERE id = ?").param(dono.id()).update();
			convNoNumero(beta, DONO);
			conv(OUTRO);
		}, CONVERSA);
		assertThat(envios()).isEmpty();
		assertThat(evo.chamadas("sendtext")).isEmpty();
	}

	static Stream<Arguments> estados() {
		return Stream.of(Arguments.of("conectado", true), Arguments.of("desconectado", false), Arguments.of("conectando", true));
	}

	// o destino e recalculado a cada volta: voltando a ficar valido, envia
	@ParameterizedTest
	@MethodSource("estados")
	void ca11b_12_o_destino_e_recalculado_a_cada_volta(String status, boolean envia) {
		jdbc.sql("UPDATE numero SET status = ? WHERE principal = 1").param(status).update();
		falsa.lembretes.add(item());
		assertThat(volta()).isEqualTo(envia ? 1 : 0);
		if (!envia) {
			jdbc.sql("UPDATE numero SET status = 'conectado' WHERE principal = 1").update();
			assertThat(volta()).isEqualTo(1);
		}
	}

	// port: test_isolamento_mensagem_enviada_so_na_conversa_do_dono, test_ca34_5_conversa_do_dono_nao_autorizada_nao_consulta
	// nenhum envio vai para outra conversa, outro numero ou grupo, mesmo com varias conversas e itens que tentam desviar
	@Test
	void ca11b_12_so_a_conversa_do_dono_no_principal_recebe_com_varias_conversas_e_numeros() {
		long beta = numeroBeta();
		conv(OUTRO);
		conv(GRUPO_CENTRAL);
		convNoNumero(beta, DONO);
		falsa.lembretes.add(item(1, "A", LEMB));
		falsa.lembretes.add(item(2, "B", "2026-10-18T12:00:00Z"));
		falsa.pendentes.add(rev());
		voltaCompleta();
		assertThat(todosOsEnvios()).hasSize(3);
		assertThat(todosOsEnvios()).allSatisfy(e -> {
			assertThat(e.number()).isEqualTo(DONO);
			assertThat(e.instancia()).isEqualTo(principal());
		});
		assertThat(jdbc.sql("SELECT DISTINCT conversa_id FROM mensagem_enviada").query(Long.class).list()).containsExactly(dono.id());
		assertThat(jdbc.sql("SELECT DISTINCT numero_id FROM mensagem_enviada").query(Long.class).list()).containsExactly(idPrincipal);
		assertThat(List.of(reserva(1, LEMB_RESERVA), reservaRev())).allSatisfy(r -> assertThat(num(r.get("conversa_id"))).isEqualTo(dono.id()));
	}
}
