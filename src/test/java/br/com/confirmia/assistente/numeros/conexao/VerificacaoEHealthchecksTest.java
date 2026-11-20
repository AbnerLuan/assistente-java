package br.com.confirmia.assistente.numeros.conexao;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Supplier;

import org.junit.jupiter.api.RepeatedTest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;

import br.com.confirmia.assistente.numeros.HealthchecksFalso;

/** CA07.16: a verificacao periodica e o ping do healthchecks (D10, numeros.py:727-818). */
@ExtendWith(OutputCaptureExtension.class)
class VerificacaoEHealthchecksTest extends BaseDeConexao {

	private static final String FAIL = "/" + HealthchecksFalso.SEGREDO + "/fail";
	private static final String OK = "/" + HealthchecksFalso.SEGREDO;

	private void pingsSao(String... metodoECaminho) {
		var lidos = hc.pings().stream().map(p -> p.metodo() + " " + p.caminho()).toList();
		assertThat(lidos).containsExactly(metodoECaminho);
	}

	// port: test_ca03_5_todos_conectados_ping_de_sucesso
	@Test
	void ca07_16_todos_conectados_da_get_no_hc() {
		var problemas = verificacao.verificarNumeros();
		assertThat(problemas).isEmpty();
		pingsSao("GET " + OK);
		assertThat(statusDe(idDoPrincipal)).isEqualTo("conectado");
	}

	// port: test_ca03_5_volta_a_conectar_ping_de_sucesso
	@Test
	void ca07_16_numero_que_volta_a_conectar_da_ping_de_sucesso() {
		long id = numero("joao", "open", "desconectado", ha(30));
		assertThat(verificacao.verificarNumeros()).isEmpty();
		pingsSao("GET " + OK);
		assertThat(statusDe(id)).isEqualTo("conectado");
	}

	// port: test_ca03_5_desconectado_ha_mais_de_5_min_post_fail
	@Test
	void ca07_16_fora_do_ar_ha_mais_de_5_min_da_post_fail_com_o_apelido_e_o_horario() {
		evo.zerar();
		evo.instancia(principal(), "close", null);
		jdbc.sql("UPDATE numero SET status = 'desconectado', status_em = ? WHERE id = ?").params(ha(10), idDoPrincipal).update();
		var problemas = verificacao.verificarNumeros();
		assertThat(problemas).containsExactly("Principal (desde 09:50)");
		pingsSao("POST " + FAIL);
		assertThat(hc.pings().getFirst().corpo()).isEqualTo("Desconectados: Principal (desde 09:50)");
		assertThat(hc.pings().getFirst().contentType()).isEqualTo("text/plain; charset=utf-8");
	}

	// port: test_ca03_5_desconectado_ha_menos_de_5_min_sem_ping, test_ca03_5_acabou_de_cair_so_alerta_depois_de_5_min
	@Test
	void ca07_16_fora_do_ar_ha_menos_de_5_min_nao_pinga_e_a_5_min_exatos_ainda_nao_alerta() {
		long id = numero("joao", "close", "conectado", ha(60));
		assertThat(verificacao.verificarNumeros()).isEmpty();
		assertThat(statusDe(id)).isEqualTo("desconectado");
		assertThat(hc.pings()).isEmpty();
		jdbc.sql("UPDATE numero SET status_em = ? WHERE id = ?").params(ha(5), id).update();
		assertThat(verificacao.verificarNumeros()).as("exatos 5 min: > 5 min e que alerta").isEmpty();
		jdbc.sql("UPDATE numero SET status_em = ? WHERE id = ?").params(ha(6), id).update();
		assertThat(verificacao.verificarNumeros()).hasSize(1);
		pingsSao("POST " + FAIL);
	}

	// port: test_ca03_5_oscilando_entre_connecting_e_close_alerta_mesmo_assim
	@Test
	void ca07_16_oscilando_entre_connecting_e_close_o_alerta_sai_mesmo_assim() {
		long id = numero("joao", "close", "conectando", ha(12));
		var problemas = verificacao.verificarNumeros();
		assertThat(problemas).as("o status_em nao renova na troca conectando -> desconectado: " + linha(id)).hasSize(1);
	}

	// port: test_borda4_instancia_apagada_no_manager_alerta_em_tres_ciclos, test_borda4_evolution_fora_tres_ciclos_alerta_so_no_terceiro
	@Test
	void ca07_16_evolution_sem_resposta_so_no_3o_ciclo_seguido_entra_no_alerta() {
		evo.zerar(); // o principal sumiu da Evolution: 404 em connectionState
		assertThat(verificacao.verificarNumeros()).isEmpty();
		assertThat(verificacao.verificarNumeros()).isEmpty();
		assertThat(hc.pings()).as("1o e 2o ciclo: nem ok nem fail").isEmpty();
		assertThat(verificacao.verificarNumeros()).containsExactly("Principal (Evolution sem resposta)");
		pingsSao("POST " + FAIL);
		assertThat(hc.pings().getFirst().corpo()).isEqualTo("Desconectados: Principal (Evolution sem resposta)");
	}

	// port: test_borda4_evolution_fora_por_modo_nao_explode_nem_muda_status
	@ParameterizedTest
	@ValueSource(strings = { "500", "derrubar", "timeout", "recusada", "nao_json", "inesperado", "licenca", "404" })
	void ca07_16_evolution_fora_nao_explode_nem_muda_o_status(String modo) {
		evo.falhar("state", modo);
		assertThat(verificacao.verificarNumeros()).isEmpty();
		assertThat(statusDe(idDoPrincipal)).isEqualTo("conectado");
	}

	// port: test_borda4_desativar_zera_os_ciclos
	@Test
	void ca07_16_desativar_o_numero_zera_os_ciclos_sem_resposta() {
		evo.falhar("state", "derrubar");
		verificacao.verificarNumeros();
		verificacao.verificarNumeros();
		jdbc.sql("UPDATE numero SET ativo = 0").update();
		verificacao.verificarNumeros();
		jdbc.sql("UPDATE numero SET ativo = 1").update();
		assertThat(verificacao.verificarNumeros()).as("recomecou em 1").isEmpty();
		assertThat(estado.ciclosSemResposta(idDoPrincipal)).isEqualTo(1);
	}

	@Test
	void ca07_16_um_ciclo_com_resposta_zera_os_ciclos_seguidos() {
		evo.falhar("state", "derrubar");
		verificacao.verificarNumeros();
		verificacao.verificarNumeros();
		evo.zerar();
		evo.instancia(principal(), "open", JID_PRINCIPAL);
		verificacao.verificarNumeros();
		assertThat(estado.ciclosSemResposta(idDoPrincipal)).isZero();
	}

	// port: test_verificacao_status_em_ilegivel_alerta
	@Test
	void ca07_16_status_em_ilegivel_da_desde_horario_desconhecido() {
		evo.zerar();
		evo.instancia(principal(), "close", null);
		jdbc.sql("UPDATE numero SET status = 'desconectado', status_em = 'lixo' WHERE id = ?").param(idDoPrincipal).update();
		assertThat(verificacao.verificarNumeros()).containsExactly("Principal (desde horário desconhecido)");
	}

	// port: test_verificacao_com_zero_numeros
	@Test
	void ca07_16_zero_numeros_nao_consulta_nada_e_nao_da_post() {
		semPrincipal();
		assertThat(verificacao.verificarNumeros()).isEmpty();
		assertThat(evo.chamadas("state")).isEmpty();
		assertThat(hc.pings()).allSatisfy(p -> assertThat(p.metodo()).isEqualTo("GET"));
	}

	// port: test_verificacao_com_zero_ativos_nao_consulta
	@Test
	void ca07_16_zero_ativos_nao_consulta_e_nao_da_post() {
		jdbc.sql("UPDATE numero SET ativo = 0").update();
		semearNumero("inativo", "desconectado", ha(60));
		jdbc.sql("UPDATE numero SET ativo = 0").update();
		assertThat(verificacao.verificarNumeros()).isEmpty();
		assertThat(evo.chamadas("state")).isEmpty();
		assertThat(hc.pings()).allSatisfy(p -> assertThat(p.metodo()).isEqualTo("GET"));
	}

	// port: test_verificacao_com_um_numero
	@Test
	void ca07_16_um_numero_fora_do_ar_da_um_post_e_uma_consulta() {
		evo.zerar();
		evo.instancia(principal(), "close", null);
		jdbc.sql("UPDATE numero SET status = 'desconectado', status_em = ? WHERE id = ?").params(ha(10), idDoPrincipal).update();
		assertThat(verificacao.verificarNumeros()).hasSize(1);
		assertThat(evo.chamadas("state").stream().map(p -> p.caminho()).toList())
			.containsExactly("/instance/connectionState/" + principal());
		pingsSao("POST " + FAIL);
	}

	// port: test_verificacao_com_dez_numeros_todos_conectados
	@Test
	void ca07_16_dez_numeros_todos_conectados_da_um_ping_so() {
		for (int i = 0; i < 9; i++) {
			numero("n" + i, "open", "desconhecido", null);
		}
		assertThat(verificacao.verificarNumeros()).isEmpty();
		assertThat(evo.chamadas("state")).hasSize(10);
		pingsSao("GET " + OK);
		assertThat(jdbc.sql("SELECT count(*) FROM numero WHERE status = 'conectado'").query(Integer.class).single()).isEqualTo(10);
	}

	// port: test_verificacao_com_dez_numeros_tres_fora_um_ping_so
	@Test
	void ca07_16_dez_numeros_com_tres_fora_dao_um_ping_so_sem_telefone_nem_inativo() {
		for (int i = 0; i < 9; i++) {
			numero("n" + i, "open", "desconhecido", null);
			jdbc.sql("UPDATE numero SET apelido = ?, telefone = ? WHERE instancia = ?")
				.params("Apelido " + i + " 😀", "55429999900" + i, "n" + i).update();
		}
		for (int i : new int[] { 1, 4, 7 }) {
			evo.instancias().get("n" + i).estado = "close";
			jdbc.sql("UPDATE numero SET status = 'desconectado', status_em = ? WHERE instancia = ?").params(ha(20), "n" + i).update();
		}
		semearNumero("inativo", "Inativo", 0, 0, "desconectado", ha(60), null);
		var problemas = verificacao.verificarNumeros();
		assertThat(problemas).hasSize(3);
		pingsSao("POST " + FAIL);
		String corpo = hc.pings().getFirst().corpo();
		for (int i : new int[] { 1, 4, 7 }) {
			assertThat(corpo).contains("Apelido " + i + " 😀");
		}
		assertThat(corpo).doesNotContain("Inativo").doesNotContain("5542");
		assertThat(evo.pedidos()).noneMatch(p -> p.caminho().endsWith("/inativo"));
	}

	// port: test_verificacao_hc_fora_do_ar_nao_explode
	@ParameterizedTest
	@ValueSource(strings = { "500", "derrubar" })
	void ca07_16_healthchecks_fora_do_ar_so_da_warning_e_o_ciclo_termina(String falha, CapturedOutput saida) {
		if (falha.equals("500")) {
			hc.status(500);
		}
		else {
			hc.modo("derrubar");
		}
		assertThat(verificacao.verificarNumeros()).isEmpty();
		assertThat(hc.pings()).hasSize(1);
		assertThat(saida.getAll()).contains("Ping do HC_NUMEROS_URL falhou");
		assertThat(saida.getAll()).doesNotContain(HealthchecksFalso.SEGREDO).doesNotContain(hc.url());
		assertThat(statusDe(idDoPrincipal)).isEqualTo("conectado");
	}

	// port: test_verificacao_concorrente_nao_duplica_alerta
	@RepeatedTest(3)
	void ca07_16_dois_ciclos_concorrentes_nao_duplicam_o_alerta() throws Exception {
		evo.zerar();
		evo.instancia(principal(), "close", null);
		jdbc.sql("UPDATE numero SET status = 'desconectado', status_em = ? WHERE id = ?").params(ha(10), idDoPrincipal).update();
		evo.atrasar("connect", 200);
		var r = emParalelo(List.<Supplier<List<String>>>of(() -> verificacao.verificarNumeros(),
				() -> verificacao.verificarNumeros()));
		assertThat(r).allSatisfy(p -> assertThat(p).hasSize(1));
		assertThat(connects()).isEqualTo(1);
		// cada ciclo manda o seu ping (o alerta e do ciclo), mas o connect nunca se duplica
		assertThat(hc.pings()).allSatisfy(p -> assertThat(p.caminho()).isEqualTo(FAIL));
	}

	@Test
	void ca07_16_a_url_do_healthchecks_nunca_aparece_no_log(CapturedOutput saida) {
		evo.falhar("state", "500");
		verificacao.verificarNumeros();
		verificacao.verificarNumeros();
		verificacao.verificarNumeros();
		hc.status(500);
		verificacao.verificarNumeros();
		assertThat(saida.getAll()).doesNotContain(HealthchecksFalso.SEGREDO).doesNotContain(hc.url());
	}

	// port: test_laco_espera_5_min_e_sobrevive_a_excecao
	@Test
	void ca07_16_o_laco_espera_5_min_antes_do_primeiro_ciclo_e_sobrevive_a_uma_excecao(CapturedOutput saida) {
		var esperas = new ArrayList<Duration>();
		VerificacaoDosNumeros.Esperador esperador = d -> {
			esperas.add(d);
			if (esperas.size() == 1) {
				jdbc.sql("ALTER TABLE numero RENAME TO numero_fora").update(); // o 1o ciclo falha ao listar
			}
			if (esperas.size() == 2) {
				jdbc.sql("ALTER TABLE numero_fora RENAME TO numero").update();
			}
			if (esperas.size() > 3) {
				throw new InterruptedException();
			}
		};
		assertThatThrownBy(() -> verificacao.laco(esperador)).isInstanceOf(InterruptedException.class);
		assertThat(esperas).hasSize(4).allMatch(d -> d.equals(Duration.ofMinutes(5)));
		assertThat(saida.getAll()).contains("Falha na verificação periódica dos números");
		// os ciclos 2 e 3 rodaram: o principal foi consultado duas vezes
		assertThat(evo.chamadas("state")).hasSize(2);
	}
}
