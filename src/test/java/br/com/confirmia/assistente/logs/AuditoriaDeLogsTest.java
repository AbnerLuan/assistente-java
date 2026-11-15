package br.com.confirmia.assistente.logs;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import br.com.confirmia.assistente.nucleo.Auditoria;
import br.com.confirmia.assistente.nucleo.Sessao;
import br.com.confirmia.assistente.nucleo.TesteBase;

/** CA01.5: a auditoria da leitura (D6). Porta os casos de ca30_8 sobre a auditoria. */
class AuditoriaDeLogsTest extends TesteBase {

	private static final String AUTO = "{\"nivel\": \"INFO\", \"auto\": 1}";
	private static final String MANUAL = "{\"nivel\": \"INFO\"}";

	@Autowired
	private Auditoria auditoria;

	@Test
	void ca01_5_leitura_e_auditada_sem_o_conteudo_dos_logs() {
		semear(momento(0), "ERROR", "o", "CONTEUDO-DO-LOG");
		pegarComoDono();
		var linhas = auditorias();
		assertThat(linhas).hasSize(1);
		var a = linhas.getFirst();
		assertThat(a.get("usuario_id")).isNull();
		assertThat(a).containsEntry("login", "master").containsEntry("metodo", "GET")
			.containsEntry("rota", "/api/logs").containsEntry("status", 200L);
		assertThat(a.get("alvo")).isEqualTo(MANUAL);
		assertThat(a.get("criado_em")).isEqualTo("2026-10-12T10:00:00");
		assertThat(a.toString()).doesNotContain("CONTEUDO");
	}

	@Test
	void ca01_5_alvo_traz_so_o_nome_dos_filtros_nunca_busca_nem_origem() {
		semear(momento(0), "ERROR", "modulos.especifica", "SEGREDO-NA-BUSCA-123");
		semear("2026-09-30T00:00:00", "INFO", "so.origem", "so-busca");
		pegarComoDono("nivel", "ERROR", "busca", "SEGREDO-NA-BUSCA-123", "origem", "modulos.especifica", "desde", "2026-10-01");
		pegarComoDono("nivel", "WARNING", "busca", "so-busca");
		pegarComoDono("origem", "so.origem");
		pegarComoDono("ate", "2026-10-30");
		assertThat(alvos()).containsExactly(
				"{\"nivel\": \"ERROR\", \"filtros\": \"busca, origem, periodo\"}",
				"{\"nivel\": \"WARNING\", \"filtros\": \"busca\"}",
				"{\"nivel\": \"INFO\", \"filtros\": \"origem\"}",
				"{\"nivel\": \"INFO\", \"filtros\": \"periodo\"}");
		String tudo = auditorias().toString();
		for (String proibido : List.of("SEGREDO-NA-BUSCA-123", "modulos.especifica", "so-busca", "so.origem", "2026-10-01",
				"2026-10-30")) {
			assertThat(tudo).doesNotContain(proibido);
		}
	}

	@Test
	void ca01_5_leitura_de_usuario_grava_o_id_e_o_login() {
		long id = usuarioComLogs("ana");
		pegar(tokenDoUsuario(id));
		var a = auditorias().getFirst();
		assertThat(a).containsEntry("usuario_id", id).containsEntry("login", "ana");
	}

	@Test
	void ca01_5_leitura_com_periodo_sem_registros_tambem_e_auditada() {
		semear(momento(0), "INFO", "o", "m");
		for (String[] params : new String[][] { { "desde", "2030-01-01" }, { "ate", "2000-01-01" },
				{ "desde", "2030-01-01", "nivel", "ERROR" } }) {
			var r = pegarComoDono(params);
			assertThat(status(r)).isEqualTo(200);
			assertThat(ids(r)).isEmpty();
		}
		assertThat(auditorias()).hasSize(3);
	}

	@Test
	void ca01_5_origens_nao_e_auditada() {
		chamar(pedido("/api/logs/origens", tokenDoDono()));
		assertThat(jdbc.sql("SELECT count(*) FROM painel_auditoria").query(Long.class).single()).isZero();
	}

	@Test
	void ca01_5_falha_ao_auditar_nao_derruba_a_leitura() {
		semear(momento(0), "INFO", "o", "m");
		jdbc.sql("DROP TABLE painel_auditoria").update();
		var r = pegarComoDono();
		assertThat(status(r)).isEqualTo(200);
		assertThat(ids(r)).hasSize(1);
		// a janela do auto também não pode derrubar
		assertThat(status(pegarComoDono("auto", "1"))).isEqualTo(200);
	}

	@Test
	void ca01_5_auto_sem_leitura_recente_grava_com_auto_1() {
		pegarComoDono("auto", "1", "nivel", "ERROR");
		assertThat(alvos()).containsExactly("{\"nivel\": \"ERROR\", \"auto\": 1}");
	}

	@Test
	void ca01_5_auto_com_leitura_do_mesmo_usuario_nos_ultimos_15_min_nao_grava() {
		pegarComoDono(); // manual
		relogio.avancar(Duration.ofMinutes(14));
		for (int i = 0; i < 5; i++) {
			assertThat(status(pegarComoDono("auto", "1"))).isEqualTo(200);
		}
		assertThat(auditorias()).hasSize(1);
	}

	@Test
	void ca01_5_auto_gravado_dispensa_os_seguintes_por_15_min_e_depois_grava_de_novo() {
		pegarComoDono(); // manual em t0
		relogio.avancar(Duration.ofMinutes(16));
		pegarComoDono("auto", "1"); // a janela da manual venceu: o auto é gravado
		assertThat(alvos()).containsExactly(MANUAL, AUTO);
		relogio.avancar(Duration.ofMinutes(14));
		pegarComoDono("auto", "1"); // o auto gravado renova a janela: dispensado
		assertThat(auditorias()).hasSize(2);
		relogio.avancar(Duration.ofMinutes(2)); // 16 min desde o último registro
		pegarComoDono("auto", "1");
		assertThat(alvos()).containsExactly(MANUAL, AUTO, AUTO);
		pegarComoDono(); // a manual sempre grava
		assertThat(auditorias()).hasSize(4);
	}

	@Test
	void ca01_5_auto_a_cada_10s_durante_1h_deixa_poucas_linhas() {
		for (int i = 0; i < 360; i++) {
			pegarComoDono("auto", "1");
			relogio.avancar(Duration.ofSeconds(10));
		}
		assertThat(auditorias().size()).isBetween(3, 5); // uma a cada 15 min, não 360
		assertThat(alvos()).allMatch(AUTO::equals);
	}

	@Test
	void ca01_5_auto_de_um_usuario_nao_dispensa_o_de_outro() {
		long a = usuarioComLogs("ana2");
		long b = usuarioComLogs("beto2");
		pegar(tokenDoUsuario(a), "auto", "1");
		pegar(tokenDoUsuario(a), "auto", "1");
		pegar(tokenDoUsuario(b), "auto", "1");
		pegarComoDono("auto", "1");
		var ids = auditorias().stream().map(l -> l.get("usuario_id") == null ? 0L : (Long) l.get("usuario_id")).sorted().toList();
		assertThat(ids).containsExactly(0L, a, b);
	}

	@Test
	void ca01_5_cada_manual_renova_a_janela() {
		pegarComoDono();
		relogio.avancar(Duration.ofMinutes(14));
		pegarComoDono();
		relogio.avancar(Duration.ofMinutes(14)); // 28 min do primeiro, 14 do segundo
		int n = auditorias().size();
		pegarComoDono("auto", "1");
		assertThat(auditorias()).hasSize(n);
	}

	@Test
	void ca01_5_isolamento_entre_usuarios_e_entre_o_dono_e_o_usuario() {
		long a = usuarioComLogs("ana");
		long b = usuarioComLogs("beto");
		String ta = tokenDoUsuario(a);
		String tb = tokenDoUsuario(b);
		pegar(ta); // ana lê (manual)
		pegar(tb, "auto", "1"); // beto e o dono nunca leram: o auto deles grava
		pegarComoDono("auto", "1");
		var linhas = auditorias().stream()
			.map(l -> (l.get("usuario_id") == null ? "dono" : l.get("usuario_id").toString()) + ":" + l.get("alvo"))
			.toList();
		assertThat(linhas).contains(b + ":" + AUTO, "dono:" + AUTO);
		int n = auditorias().size();
		pegar(ta, "auto", "1"); // ana segue coberta pela leitura dela
		assertThat(auditorias()).hasSize(n);
		pegarComoDono(); // o dono lê manual: cobre o dono
		n = auditorias().size();
		pegarComoDono("auto", "1");
		pegar(tb, "auto", "1");
		assertThat(auditorias()).hasSize(n);
		long d = usuarioComLogs("caio");
		pegar(tokenDoUsuario(d), "auto", "1");
		assertThat(auditorias()).hasSize(n + 1);
	}

	@Test
	void ca01_5_leitura_do_dono_nao_cobre_usuario_e_a_do_usuario_nao_cobre_o_dono() {
		long u = usuarioComLogs("carla");
		pegarComoDono(); // dono, manual
		pegar(tokenDoUsuario(u), "auto", "1");
		assertThat(auditorias().stream().map(l -> l.get("usuario_id")).toList()).containsExactly(null, u);
		relogio.avancar(Duration.ofMinutes(20));
		pegar(tokenDoUsuario(u)); // usuário manual
		int n = auditorias().size();
		pegarComoDono("auto", "1"); // o dono não tem leitura recente
		assertThat(auditorias()).hasSize(n + 1);
		assertThat(auditorias().getLast().get("usuario_id")).isNull();
	}

	@Test
	void ca01_5_leitura_de_outra_rota_ou_de_outro_metodo_nao_abre_a_janela() {
		chamar(pedido("/api/logs/origens", tokenDoDono()));
		jdbc.sql("INSERT INTO painel_auditoria (usuario_id, login, metodo, rota, alvo, status, criado_em) VALUES "
				+ "(NULL, 'master', 'POST', '/api/logs', NULL, 200, '2026-10-12T10:00:00')").update();
		jdbc.sql("INSERT INTO painel_auditoria (usuario_id, login, metodo, rota, alvo, status, criado_em) VALUES "
				+ "(NULL, 'master', 'POST', '/api/usuarios', NULL, 200, '2026-10-12T10:00:00')").update();
		pegarComoDono("auto", "1");
		assertThat(alvos().getLast()).isEqualTo(AUTO);
		assertThat(auditorias().stream().filter(l -> "GET".equals(l.get("metodo"))).toList()).hasSize(1);
	}

	@Test
	void ca01_5_auto_zero_e_false_contam_como_leitura_manual() {
		pegarComoDono("auto", "0");
		pegarComoDono("auto", "false");
		assertThat(alvos()).containsExactly(MANUAL, MANUAL);
		pegarComoDono("auto", "1");
		assertThat(auditorias()).hasSize(2);
	}

	@Test
	void ca01_5_funcao_de_janela_unitaria() {
		var dono = new Sessao(null, "master", false);
		var um = new Sessao(1L, "x", false);
		var janela = Duration.ofMinutes(15);
		assertThat(auditoria.leituraRecente(dono, "GET", "/api/logs", janela)).isFalse();
		auditoria.registrar(dono, "GET", "/api/logs", MANUAL, 200);
		assertThat(auditoria.leituraRecente(dono, "GET", "/api/logs", janela)).isTrue();
		assertThat(auditoria.leituraRecente(um, "GET", "/api/logs", janela)).isFalse();
		auditoria.registrar(um, "GET", "/api/logs", AUTO, 200);
		assertThat(auditoria.leituraRecente(um, "GET", "/api/logs", janela)).isTrue(); // o auto também conta
		assertThat(auditoria.leituraRecente(new Sessao(2L, "y", false), "GET", "/api/logs", janela)).isFalse();
		relogio.avancar(Duration.ofMinutes(14));
		assertThat(auditoria.leituraRecente(um, "GET", "/api/logs", janela)).isTrue();
		relogio.avancar(Duration.ofMinutes(2));
		assertThat(auditoria.leituraRecente(um, "GET", "/api/logs", janela)).isFalse();
		relogio.avancar(Duration.ofMinutes(16));
		assertThat(auditoria.leituraRecente(dono, "GET", "/api/logs", janela)).isFalse();
	}

	@Test
	void ca01_5_a_linha_gravada_pelo_java_e_legivel_como_json_pelo_python() {
		pegarComoDono("nivel", "ERROR", "busca", "x", "auto", "1");
		var alvo = auditorias().getFirst().get("alvo");
		assertThat(alvo).isEqualTo("{\"nivel\": \"ERROR\", \"filtros\": \"busca\", \"auto\": 1}");
		assertThat(JSON.readTree((String) alvo).get("auto").asInt()).isEqualTo(1);
	}
}
