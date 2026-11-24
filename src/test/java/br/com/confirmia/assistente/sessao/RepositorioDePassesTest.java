package br.com.confirmia.assistente.sessao;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.function.Supplier;

import org.junit.jupiter.api.RepeatedTest;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import br.com.confirmia.assistente.sessao.infra.RepositorioDePasses;

/**
 * CA09.13 / D5: o anti-replay no banco. Interface de produção esperada: {@code sessao.RepositorioDePasses}
 * ({@code @Component}) com {@code boolean registrarUsado(String jti)} ({@code INSERT ... ON CONFLICT(jti) DO NOTHING},
 * verdadeiro se afetou uma linha; {@code usado_em} é a hora local do Clock em {@code yyyy-MM-dd'T'HH:mm:ss}) e
 * {@code int expurgar()} ({@code DELETE ... WHERE usado_em < agora_local - 1 dia}, devolve as linhas apagadas).
 */
class RepositorioDePassesTest extends PasseBase {

	@Autowired
	private RepositorioDePasses repositorio;

	@Test
	void ca09_13_registrar_passe_usado_uma_vez_so() {
		// port: test_spec09_passe.py::test_registrar_passe_usado_uma_vez_so
		assertThat(repositorio.registrarUsado("JtiDeTesteComVinte22")).isTrue();
		assertThat(repositorio.registrarUsado("JtiDeTesteComVinte22")).isFalse();
		assertThat(repositorio.registrarUsado("JtiDeTesteComVinte23")).isTrue();
		assertThat(jtiUsados()).containsExactly("JtiDeTesteComVinte22", "JtiDeTesteComVinte23");
	}

	@Test
	void ca09_13_usado_em_e_a_hora_local_do_clock_sem_fracao() {
		repositorio.registrarUsado("JtiDeTesteComVinte22");
		String usadoEm = jdbc.sql("SELECT usado_em FROM painel_passe_usado").query(String.class).single();
		assertThat(usadoEm).isEqualTo(LocalDateTime.now(relogio).format(DateTimeFormatter.ofPattern("uuuu-MM-dd'T'HH:mm:ss")));
		assertThat(usadoEm).matches("[0-9]{4}-[0-9]{2}-[0-9]{2}T[0-9]{2}:[0-9]{2}:[0-9]{2}");
	}

	@Test
	void ca09_13_expurgo_do_passe_usado_segue_o_relogio() {
		// port: banco/test_relogio.py::test_expurgo_do_passe_usado_segue_o_relogio
		assertThat(repositorio.registrarUsado("jti-velho")).isTrue();
		relogio.avancar(Duration.ofHours(23).plusMinutes(59));
		assertThat(repositorio.registrarUsado("jti-novo")).isTrue();
		assertThat(repositorio.expurgar()).isZero();
		relogio.avancar(Duration.ofMinutes(2));
		assertThat(repositorio.expurgar()).isOne();
		assertThat(jtiUsados()).containsExactly("jti-novo");
	}

	@Test
	void ca09_13_expurgar_sem_linhas_devolve_zero_e_e_idempotente() {
		assertThat(repositorio.expurgar()).isZero();
		repositorio.registrarUsado("jti-recente-1");
		assertThat(repositorio.expurgar()).isZero();
		assertThat(repositorio.expurgar()).isZero();
		assertThat(jtiUsados()).containsExactly("jti-recente-1");
	}

	@Test
	void ca09_13_jti_enorme_com_unicode_e_sql_e_gravado_como_dado_nunca_como_sql() {
		String sql = "a'); DROP TABLE painel_passe_usado; --";
		assertThat(repositorio.registrarUsado(sql)).isTrue();
		assertThat(repositorio.registrarUsado("ááá😀")).isTrue();
		assertThat(repositorio.registrarUsado("a".repeat(5000))).isTrue();
		assertThat(jtiUsados()).hasSize(3).contains(sql, "ááá😀");
	}

	@RepeatedTest(20)
	void ca09_13_vinte_threads_no_mesmo_jti_dao_exatamente_um_verdadeiro() throws Exception {
		var tarefas = new ArrayList<Supplier<Boolean>>();
		for (int i = 0; i < 20; i++) {
			tarefas.add(() -> repositorio.registrarUsado("JtiDisputadoPorVinte01"));
		}
		var resultados = emParalelo(tarefas);
		assertThat(resultados.stream().filter(b -> b).count()).isEqualTo(1);
		assertThat(jtiUsados()).containsExactly("JtiDisputadoPorVinte01");
	}
}
