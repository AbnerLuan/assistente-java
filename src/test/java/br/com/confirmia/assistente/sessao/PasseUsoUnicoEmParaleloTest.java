package br.com.confirmia.assistente.sessao;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.function.Supplier;

import org.junit.jupiter.api.RepeatedTest;
import org.junit.jupiter.api.Test;

/**
 * CA09.4 (uso único com threads reais) e CA09.9 (30 falhas simultâneas do mesmo IP), por MockMvc em várias threads
 * (D6: a seção crítica do {@code BloqueioDeLogin.conferirEContar} impede mais de uma sessão e mais de 5 conferências).
 */
class PasseUsoUnicoEmParaleloTest extends PasseBase {

	private List<Integer> disparar(List<String> passes) throws Exception {
		var tarefas = new ArrayList<Supplier<Integer>>();
		for (String p : passes) {
			tarefas.add(() -> status(trocar(p)));
		}
		return emParalelo(tarefas);
	}

	private void replaySimultaneo(int n) throws Exception {
		String p = passe();
		var codigos = new ArrayList<>(disparar(Collections.nCopies(n, p)));
		Collections.sort(codigos);
		assertThat(codigos.stream().filter(c -> c == 200).count()).as(codigos.toString()).isEqualTo(1);
		assertThat(codigos.stream().filter(c -> c == 401).count()).as(codigos.toString()).isEqualTo(Math.min(n - 1, 5));
		assertThat(codigos).allMatch(c -> c == 200 || c == 401 || c == 429);
		assertThat(jtiUsados()).hasSize(1);
	}

	@RepeatedTest(20)
	void ca09_4_replay_simultaneo_de_2_so_um_passa() throws Exception {
		// port: test_spec09_passe.py::test_ca09_4_replay_em_paralelo_so_um_passa (n=2)
		replaySimultaneo(2);
	}

	@RepeatedTest(20)
	void ca09_4_replay_simultaneo_de_10_so_um_passa_e_os_outros_401_ou_429() throws Exception {
		// port: test_spec09_passe.py::test_ca09_4_replay_em_paralelo_so_um_passa (n=10)
		replaySimultaneo(10);
	}

	@RepeatedTest(5)
	void ca09_4_replay_simultaneo_de_40_so_um_passa() throws Exception {
		String p = passe();
		var codigos = disparar(Collections.nCopies(40, p));
		assertThat(codigos.stream().filter(c -> c == 200).count()).as(codigos.toString()).isEqualTo(1);
		assertThat(codigos.stream().filter(c -> c == 401).count()).isEqualTo(5);
		assertThat(codigos.stream().filter(c -> c == 429).count()).isEqualTo(34);
		assertThat(jtiUsados()).hasSize(1);
	}

	@RepeatedTest(5)
	void ca09_4_cinco_passes_diferentes_em_paralelo_passam_todos() throws Exception {
		// port: test_spec09_passe.py::test_ca09_4_passes_diferentes_em_paralelo_passam_todos
		var passes = new ArrayList<String>();
		for (int i = 0; i < 5; i++) {
			passes.add(passe());
		}
		assertThat(disparar(passes)).containsOnly(200);
		assertThat(jtiUsados()).hasSize(5);
	}

	@RepeatedTest(20)
	void ca09_9_trinta_invalidos_simultaneos_do_mesmo_ip_dao_no_maximo_5_401_e_o_valido_depois_da_429() throws Exception {
		// port: test_spec09_passe.py::test_ca09_6_falhas_em_paralelo_nao_furam_o_bloqueio
		var codigos = disparar(Collections.nCopies(30, "lixo"));
		assertThat(codigos).allMatch(c -> c == 401 || c == 429);
		assertThat(codigos.stream().filter(c -> c == 401).count()).as(codigos.toString()).isLessThanOrEqualTo(5);
		assertThat(status(trocar(passe()))).isEqualTo(429);
		assertThat(jtiUsados()).isEmpty();
	}

	@RepeatedTest(10)
	void ca09_9_login_e_trocar_do_mesmo_ip_simultaneos_somam_no_mesmo_limite() throws Exception {
		var tarefas = new ArrayList<Supplier<Integer>>();
		for (int i = 0; i < 15; i++) {
			tarefas.add(() -> status(trocar("lixo")));
			tarefas.add(() -> status(entrarComoDono("errada")));
		}
		var codigos = emParalelo(tarefas);
		assertThat(codigos.stream().filter(c -> c == 401).count()).as(codigos.toString()).isLessThanOrEqualTo(5);
		assertThat(codigos).allMatch(c -> c == 401 || c == 429);
	}

	@RepeatedTest(10)
	void ca09_9_sucessos_simultaneos_de_passes_diferentes_nao_contam_falha() throws Exception {
		var passes = new ArrayList<String>();
		for (int i = 0; i < 8; i++) {
			passes.add(passe());
		}
		assertThat(disparar(passes)).containsOnly(200);
		for (int i = 0; i < 5; i++) {
			recusado(trocar("lixo"));
		}
	}

	@Test
	void ca09_4_replay_simultaneo_entre_o_trocar_e_o_expurgo_nao_perde_o_jti() throws Exception {
		// um jti velho some no expurgo enquanto o recente é trocado ao mesmo tempo: o recente fica
		jdbc.sql("INSERT INTO painel_passe_usado (jti, usado_em) VALUES ('JtiVelhoVelhoVelho01', '2000-01-01T00:00:00')")
				.update();
		var passes = new ArrayList<String>();
		for (int i = 0; i < 6; i++) {
			passes.add(passe());
		}
		assertThat(disparar(passes)).containsOnly(200);
		assertThat(jtiUsados()).hasSize(6).doesNotContain("JtiVelhoVelhoVelho01");
	}
}
